-- =============================================================================
-- Enable Public User Registration (`lb_register`) for Supabase Cloud Mode
-- =============================================================================
-- Run this in: Supabase Dashboard -> SQL Editor -> New Query
--
-- Hardened safeguards included:
-- 1. Password hashing compatibility with existing `lb_login` / `public.users`
--    (supports existing hash helper, pgcrypto BCrypt, PBKDF2-SHA256, or SHA-256
--    when `lb_login` requires it; defaults to salted BCrypt `$2a$10$`).
-- 2. Minimum 6-character password requirement (6..128 characters).
-- 3. PostgreSQL-backed registration rate limiting per client IP + global burst
--    bucket (`lb_register_rate_limits`), raising `RATE_LIMITED` (`P0001`).
--    Note on CAPTCHA: For edge CAPTCHA verification (Cloudflare Turnstile /
--    hCaptcha), place a Supabase Edge Function in front of `lb_register`, verify
--    the CAPTCHA token server-side, and restrict `lb_register` to `service_role`.
-- 4. Strict `SECURITY DEFINER` privilege hygiene: explicit `REVOKE ALL FROM PUBLIC`,
--    locked-down `search_path = pg_catalog, public, extensions`, zero table access
--    for `anon`/`authenticated`, and minimal `GRANT EXECUTE` on `lb_register` only.
-- 5. Atomic duplicate-username protection via case-insensitive `UNIQUE INDEX` on
--    `lower(username)`, per-username transaction advisory lock, and `unique_violation`
--    (`23505`) handling.
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS pgcrypto WITH SCHEMA extensions;

-- -----------------------------------------------------------------------------
-- 1. Case-insensitive unique username index (prevents concurrent duplicates)
-- -----------------------------------------------------------------------------
DO $$
DECLARE
  v_dup_count integer;
BEGIN
  SELECT count(*) INTO v_dup_count
  FROM (
    SELECT lower(u.username)
    FROM public.users u
    GROUP BY lower(u.username)
    HAVING count(*) > 1
  ) dupes;

  IF v_dup_count = 0 THEN
    EXECUTE 'CREATE UNIQUE INDEX IF NOT EXISTS idx_users_username_lower ON public.users (lower(username))';
  ELSE
    RAISE WARNING 'Found % duplicate case-insensitive username group(s) in public.users; clean duplicates then run: CREATE UNIQUE INDEX idx_users_username_lower ON public.users (lower(username));', v_dup_count;
  END IF;
END;
$$;

-- -----------------------------------------------------------------------------
-- 2. Locked-down rate-limit state table (no direct access for anon/authenticated)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.lb_register_rate_limits (
  bucket_key text PRIMARY KEY,
  attempt_count integer NOT NULL DEFAULT 1,
  window_started_at timestamp with time zone NOT NULL DEFAULT now(),
  blocked_until timestamp with time zone
);

REVOKE ALL ON TABLE public.lb_register_rate_limits FROM PUBLIC, anon, authenticated;
ALTER TABLE public.lb_register_rate_limits ENABLE ROW LEVEL SECURITY;

-- -----------------------------------------------------------------------------
-- 3. Internal helper: PBKDF2-HMAC-SHA256 (only used if DB uses PBKDF2 hashes)
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public._lb_pbkdf2_sha256(
  p_password text,
  p_salt bytea,
  p_iterations integer DEFAULT 100000,
  p_dk_len integer DEFAULT 32
)
RETURNS bytea
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, extensions
AS $$
DECLARE
  v_pass_bytes bytea := convert_to(p_password, 'UTF8');
  v_blocks integer := ceil(p_dk_len::numeric / 32.0)::integer;
  v_dk bytea := ''::bytea;
  v_block integer;
  v_i integer;
  v_j integer;
  v_u bytea;
  v_t bytea;
BEGIN
  FOR v_block IN 1..v_blocks LOOP
    v_u := extensions.hmac(p_salt || int4send(v_block), v_pass_bytes, 'sha256');
    v_t := v_u;
    FOR v_i IN 2..GREATEST(p_iterations, 1) LOOP
      v_u := extensions.hmac(v_u, v_pass_bytes, 'sha256');
      FOR v_j IN 0..31 LOOP
        v_t := set_byte(v_t, v_j, get_byte(v_t, v_j) # get_byte(v_u, v_j));
      END LOOP;
    END LOOP;
    v_dk := v_dk || v_t;
  END LOOP;
  RETURN substring(v_dk FROM 1 FOR p_dk_len);
END;
$$;

-- -----------------------------------------------------------------------------
-- 4. Internal helper: match password hashing algorithm with live `lb_login`
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public._lb_hash_password_for_register(p_password text)
RETURNS text
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, extensions
AS $$
DECLARE
  v_helper_name text;
  v_custom_hash text;
  v_login_src text;
  v_sample_hash text;
  v_salt_text text;
  v_dk bytea;
BEGIN
  -- 4a. Reuse an existing CMS password-hash helper function if one is installed
  SELECT p.proname INTO v_helper_name
  FROM pg_catalog.pg_proc p
  JOIN pg_catalog.pg_namespace n ON n.oid = p.pronamespace
  WHERE n.nspname = 'public'
    AND p.proname IN ('lb_hash_password', '_lb_hash_password', 'hash_password', '_hash_password')
    AND p.pronargs = 1
  ORDER BY array_position(ARRAY['lb_hash_password', '_lb_hash_password', 'hash_password', '_hash_password'], p.proname)
  LIMIT 1;

  IF v_helper_name IS NOT NULL THEN
    EXECUTE format('SELECT public.%I($1)::text', v_helper_name) INTO v_custom_hash USING p_password;
    IF v_custom_hash IS NOT NULL AND length(trim(v_custom_hash)) > 0 THEN
      RETURN v_custom_hash;
    END IF;
  END IF;

  -- 4b. Inspect `lb_login` (or `app_login`) and existing `public.users` hash format
  SELECT string_agg(p.prosrc, E'\n') INTO v_login_src
  FROM pg_catalog.pg_proc p
  JOIN pg_catalog.pg_namespace n ON n.oid = p.pronamespace
  WHERE n.nspname = 'public'
    AND p.proname IN ('lb_login', 'app_login', '_verify_password_hash');

  SELECT u.password_hash INTO v_sample_hash
  FROM public.users u
  WHERE u.password_hash IS NOT NULL AND length(trim(u.password_hash)) > 0
  LIMIT 1;

  v_sample_hash := trim(COALESCE(v_sample_hash, ''));

  -- If `lb_login` supports pgcrypto crypt() / _verify_password_hash(), always use salted BCrypt ($2a$10$)
  IF v_login_src IS NOT NULL AND v_login_src ~* '(_verify_password_hash|extensions\.crypt|\mcrypt\()' THEN
    RETURN extensions.crypt(p_password, extensions.gen_salt('bf', 10));
  END IF;

  -- If `lb_login` (or existing hashes when `lb_login` lacks crypt) uses PBKDF2-SHA256
  IF (v_login_src IS NOT NULL AND v_login_src ~* 'pbkdf2')
     OR (v_login_src IS NULL AND v_sample_hash ~ '^(\$?pbkdf2[-:_]sha256)') THEN
    v_salt_text := encode(extensions.gen_random_bytes(12), 'hex');
    v_dk := public._lb_pbkdf2_sha256(p_password, convert_to(v_salt_text, 'UTF8'), 100000, 32);
    IF v_sample_hash LIKE 'pbkdf2:sha256:%' THEN
      RETURN format('pbkdf2:sha256:100000$%s$%s', v_salt_text, encode(v_dk, 'hex'));
    ELSIF v_sample_hash LIKE '$pbkdf2-sha256$%' THEN
      RETURN format('$pbkdf2-sha256$100000$%s$%s', replace(encode(convert_to(v_salt_text, 'UTF8'), 'base64'), E'\n', ''), replace(encode(v_dk, 'base64'), E'\n', ''));
    ELSE
      RETURN format('pbkdf2_sha256$100000$%s$%s', v_salt_text, replace(encode(v_dk, 'base64'), E'\n', ''));
    END IF;
  END IF;

  -- Compatibility fallback ONLY if `lb_login` strictly verifies plain SHA-256 hex without crypt()
  IF (v_login_src IS NOT NULL AND v_login_src ~* 'sha256' AND v_login_src !~* 'crypt\(')
     OR (v_login_src IS NULL AND length(v_sample_hash) = 64 AND v_sample_hash ~ '^[0-9a-fA-F]+$') THEN
    RETURN encode(extensions.digest(convert_to(p_password, 'UTF8'), 'sha256'), 'hex');
  END IF;

  -- Secure default: salted BCrypt ($2a$10$)
  RETURN extensions.crypt(p_password, extensions.gen_salt('bf', 10));
END;
$$;

-- -----------------------------------------------------------------------------
-- 5. Internal helper: enforce per-IP and global signup rate limits
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public._lb_check_register_rate_limit()
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, extensions
AS $$
DECLARE
  v_headers jsonb := '{}'::jsonb;
  v_forwarded text;
  v_client_ip text;
  v_now timestamp with time zone := now();
  v_bucket text;
  v_limit integer;
  v_window interval;
  v_row record;
BEGIN
  BEGIN
    v_headers := COALESCE(NULLIF(current_setting('request.headers', true), '')::jsonb, '{}'::jsonb);
  EXCEPTION WHEN OTHERS THEN
    v_headers := '{}'::jsonb;
  END;

  v_forwarded := NULLIF(trim(split_part(COALESCE(v_headers->>'x-forwarded-for', ''), ',', 1)), '');
  v_client_ip := NULLIF(lower(trim(COALESCE(
    NULLIF(v_headers->>'cf-connecting-ip', ''),
    v_forwarded,
    NULLIF(v_headers->>'x-real-ip', ''),
    ''
  ))), '');

  -- Opportunistic cleanup of expired buckets (> 24h)
  DELETE FROM public.lb_register_rate_limits
  WHERE window_started_at < v_now - interval '24 hours'
    AND (blocked_until IS NULL OR blocked_until < v_now);

  -- Check both per-IP bucket (when available) and a global anti-flood bucket
  FOR v_bucket, v_limit, v_window IN
    SELECT bucket_id, max_attempts, win_len
    FROM (VALUES
      (CASE WHEN v_client_ip IS NOT NULL THEN 'ip:' || v_client_ip ELSE NULL END, 5, interval '15 minutes'),
      ('global:signup', 30, interval '10 minutes')
    ) AS cfg(bucket_id, max_attempts, win_len)
    WHERE cfg.bucket_id IS NOT NULL
  LOOP
    PERFORM pg_advisory_xact_lock(hashtext('lb_reg_rl:' || v_bucket));

    SELECT rl.attempt_count, rl.window_started_at, rl.blocked_until
    INTO v_row
    FROM public.lb_register_rate_limits rl
    WHERE rl.bucket_key = v_bucket;

    IF FOUND AND v_row.blocked_until IS NOT NULL AND v_row.blocked_until > v_now THEN
      RAISE EXCEPTION 'RATE_LIMITED: Too many registration attempts. Please try again later.'
        USING ERRCODE = 'P0001';
    END IF;

    IF NOT FOUND OR v_row.window_started_at + v_window <= v_now THEN
      INSERT INTO public.lb_register_rate_limits (bucket_key, attempt_count, window_started_at, blocked_until)
      VALUES (v_bucket, 1, v_now, NULL)
      ON CONFLICT (bucket_key) DO UPDATE
      SET attempt_count = 1,
          window_started_at = v_now,
          blocked_until = NULL;
    ELSIF v_row.attempt_count >= v_limit THEN
      UPDATE public.lb_register_rate_limits
      SET attempt_count = v_row.attempt_count + 1,
          blocked_until = v_now + v_window
      WHERE bucket_key = v_bucket;

      RAISE EXCEPTION 'RATE_LIMITED: Too many registration attempts. Please try again later.'
        USING ERRCODE = 'P0001';
    ELSE
      UPDATE public.lb_register_rate_limits
      SET attempt_count = v_row.attempt_count + 1
      WHERE bucket_key = v_bucket;
    END IF;
  END LOOP;
END;
$$;

-- Never allow direct execution of internal helpers by PUBLIC, anon, or authenticated
REVOKE ALL ON FUNCTION public._lb_pbkdf2_sha256(text, bytea, integer, integer) FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public._lb_hash_password_for_register(text) FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public._lb_check_register_rate_limit() FROM PUBLIC, anon, authenticated;

-- -----------------------------------------------------------------------------
-- 6. Public Registration RPC (`lb_register`)
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.lb_register(
  p_username text,
  p_password text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, extensions
AS $$
DECLARE
  v_clean text;
  v_hash text;
  v_new_id uuid;
BEGIN
  -- 1. Enforce rate limit before username lookup or expensive hashing
  PERFORM public._lb_check_register_rate_limit();

  -- 2. Validate inputs
  v_clean := trim(COALESCE(p_username, ''));
  IF length(v_clean) < 2 OR length(v_clean) > 64 THEN
    RAISE EXCEPTION 'Username must be between 2 and 64 characters.' USING ERRCODE = '22023';
  END IF;

  IF p_password IS NULL OR length(p_password) < 6 OR length(p_password) > 128 OR length(trim(p_password)) = 0 THEN
    RAISE EXCEPTION 'Password must be between 6 and 128 characters.' USING ERRCODE = '22023';
  END IF;

  -- 3. Serialize concurrent signups for the same case-insensitive username
  PERFORM pg_advisory_xact_lock(hashtext('lb_register:user:' || lower(v_clean)));

  IF EXISTS (SELECT 1 FROM public.users u WHERE lower(u.username) = lower(v_clean)) THEN
    RAISE EXCEPTION 'Username "%" already exists.', v_clean USING ERRCODE = '23505';
  END IF;

  -- 4. Hash password using algorithm compatible with `lb_login`
  v_hash := public._lb_hash_password_for_register(p_password);

  -- 5. Atomic insert protected by `idx_users_username_lower` + unique_violation trap
  BEGIN
    INSERT INTO public.users (username, password_hash, must_change_password)
    VALUES (
      v_clean,
      v_hash,
      false
    )
    RETURNING id INTO v_new_id;
  EXCEPTION
    WHEN unique_violation THEN
      RAISE EXCEPTION 'Username "%" already exists.', v_clean USING ERRCODE = '23505';
  END;

  RETURN jsonb_build_object(
    'ok', true,
    'user', jsonb_build_object(
      'id', v_new_id,
      'username', v_clean,
      'must_change_password', false
    )
  );
END;
$$;

-- Explicitly revoke default PUBLIC privileges, then grant EXECUTE only to required API roles
REVOKE ALL ON FUNCTION public.lb_register(text, text) FROM PUBLIC;
REVOKE ALL ON FUNCTION public.lb_register(text, text) FROM anon, authenticated;
GRANT USAGE ON SCHEMA public TO anon, authenticated;
GRANT EXECUTE ON FUNCTION public.lb_register(text, text) TO anon, authenticated;

-- -----------------------------------------------------------------------------
-- 7. Install-time compatibility notice
-- -----------------------------------------------------------------------------
DO $$
DECLARE
  v_login_src text;
  v_sample text;
BEGIN
  SELECT p.prosrc INTO v_login_src
  FROM pg_catalog.pg_proc p
  JOIN pg_catalog.pg_namespace n ON n.oid = p.pronamespace
  WHERE n.nspname = 'public' AND p.proname = 'lb_login'
  LIMIT 1;

  SELECT u.password_hash INTO v_sample
  FROM public.users u
  WHERE u.password_hash IS NOT NULL AND length(trim(u.password_hash)) > 0
  LIMIT 1;

  IF v_login_src IS NOT NULL AND v_login_src ~* 'sha256' AND v_login_src !~* '(crypt\(|_verify_password_hash)' THEN
    RAISE WARNING 'Detected plain SHA-256 in public.lb_login. lb_register will match it for login compatibility, but migrating lb_login to BCrypt (extensions.crypt) is strongly recommended.';
  ELSIF v_sample LIKE '$scrypt$%' OR v_sample LIKE 'scrypt:%' THEN
    RAISE WARNING 'Detected scrypt hashes in public.users; PostgreSQL pgcrypto does not natively generate scrypt hashes. Update lb_login to verify BCrypt alongside scrypt or move signup to a Supabase Edge Function.';
  ELSE
    RAISE NOTICE 'lb_register installed cleanly (6+ char password, IP + global rate limits, atomic username lock, explicit SECURITY DEFINER permissions).';
  END IF;
END;
$$;
