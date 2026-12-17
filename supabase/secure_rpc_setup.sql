-- =============================================================================
-- Secure Supabase RPC Setup for Log Manager (Zero Table Privileges for `anon`)
-- =============================================================================
-- Run this entire script in: Supabase Dashboard -> SQL Editor -> New Query
--
-- Security model:
-- 1. `anon` and `authenticated` have ZERO direct SELECT/INSERT/UPDATE/DELETE
--    privileges on any table (`users`, `categories`, `tags`, `logs`, `log_tags`,
--    and `app_sessions`), and RLS is enabled with no open policies.
-- 2. Password verification & BCrypt hashing happen exclusively inside PostgreSQL
--    (`pgcrypto`) via SECURITY DEFINER functions; `password_hash` never leaves
--    the database.
-- 3. `app_login` issues a 256-bit CSPRNG session token stored in `app_sessions`.
--    All subsequent RPCs verify `p_token`, enforce `user_id` ownership, and
--    restrict user management to the `admin` account.
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS pgcrypto WITH SCHEMA extensions;

ALTER TABLE public.users
  ADD COLUMN IF NOT EXISTS must_change_password boolean NOT NULL DEFAULT false;

CREATE TABLE IF NOT EXISTS public.app_sessions (
  token text PRIMARY KEY,
  user_id uuid NOT NULL REFERENCES public.users(id) ON DELETE CASCADE,
  expires_at timestamp with time zone NOT NULL DEFAULT (now() + interval '7 days'),
  created_at timestamp with time zone NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_app_sessions_user_id ON public.app_sessions(user_id);
CREATE INDEX IF NOT EXISTS idx_app_sessions_expires_at ON public.app_sessions(expires_at);

-- Lock down all tables completely so the public `sb_publishable_` key cannot
-- access any table via PostgREST `/rest/v1/<table>`.
REVOKE ALL ON TABLE
  public.users,
  public.categories,
  public.tags,
  public.logs,
  public.log_tags,
  public.app_sessions
FROM PUBLIC, anon, authenticated;

ALTER TABLE public.users ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.categories ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.tags ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.logs ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.log_tags ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.app_sessions ENABLE ROW LEVEL SECURITY;

-- Internal helper: verify session token -> returns authenticated user_id
CREATE OR REPLACE FUNCTION public._verify_app_session(p_token text)
RETURNS uuid
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
  v_user_id uuid;
BEGIN
  IF p_token IS NULL OR length(trim(p_token)) = 0 THEN
    RAISE EXCEPTION 'Unauthorized: missing session token' USING ERRCODE = '42501';
  END IF;

  DELETE FROM public.app_sessions s WHERE s.expires_at <= now();

  SELECT s.user_id INTO v_user_id
  FROM public.app_sessions s
  WHERE s.token = p_token AND s.expires_at > now()
  LIMIT 1;

  IF v_user_id IS NULL THEN
    RAISE EXCEPTION 'Unauthorized: invalid or expired session' USING ERRCODE = '42501';
  END IF;

  RETURN v_user_id;
END;
$$;

-- Internal helper: verify plaintext password against stored BCrypt ($2a/$2b/$2y) or SHA-256 hex hash
CREATE OR REPLACE FUNCTION public._verify_password_hash(p_plain text, p_hash text)
RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
  v_trimmed text;
  v_norm text;
BEGIN
  IF p_plain IS NULL OR p_hash IS NULL OR length(trim(p_hash)) = 0 THEN
    RETURN false;
  END IF;

  v_trimmed := trim(p_hash);

  IF v_trimmed ~ '^\$2[aby]\$' THEN
    v_norm := regexp_replace(v_trimmed, '^\$2[by]\$', '$2a$');
    RETURN extensions.crypt(p_plain, v_norm) = v_norm;
  END IF;

  IF length(v_trimmed) = 64 AND v_trimmed ~ '^[0-9a-fA-F]+$' THEN
    RETURN encode(extensions.digest(convert_to(p_plain, 'UTF8'), 'sha256'), 'hex') = lower(v_trimmed);
  END IF;

  RETURN false;
END;
$$;

REVOKE ALL ON FUNCTION public._verify_app_session(text) FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public._verify_password_hash(text, text) FROM PUBLIC, anon, authenticated;

-- 1. Login: returns session token & safe user fields (never password_hash)
CREATE OR REPLACE FUNCTION public.app_login(p_username text, p_password text)
RETURNS TABLE (
  token text,
  user_id uuid,
  username text,
  must_change_password boolean,
  created_at timestamp with time zone
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
#variable_conflict use_column
DECLARE
  v_clean text;
  v_user record;
  v_token text;
BEGIN
  v_clean := trim(COALESCE(p_username, ''));
  IF v_clean = '' OR p_password IS NULL OR p_password = '' THEN
    RETURN;
  END IF;

  SELECT u.id, u.username, u.password_hash, u.must_change_password, u.created_at
  INTO v_user
  FROM public.users u
  WHERE u.username = v_clean OR lower(u.username) = lower(v_clean)
  ORDER BY (u.username = v_clean) DESC
  LIMIT 1;

  IF NOT FOUND THEN
    RETURN;
  END IF;

  IF NOT public._verify_password_hash(p_password, v_user.password_hash) THEN
    RETURN;
  END IF;

  DELETE FROM public.app_sessions s WHERE s.expires_at <= now();

  v_token := encode(extensions.gen_random_bytes(32), 'hex');
  INSERT INTO public.app_sessions(token, user_id, expires_at)
  VALUES (v_token, v_user.id, now() + interval '7 days');

  RETURN QUERY
  SELECT v_token, v_user.id, v_user.username, v_user.must_change_password, v_user.created_at;
END;
$$;

-- 2. Logout
CREATE OR REPLACE FUNCTION public.app_logout(p_token text)
RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
BEGIN
  IF p_token IS NOT NULL AND length(trim(p_token)) > 0 THEN
    DELETE FROM public.app_sessions s WHERE s.token = p_token;
  END IF;
  RETURN true;
END;
$$;

-- 3. Current user profile
CREATE OR REPLACE FUNCTION public.app_me(p_token text)
RETURNS TABLE (
  user_id uuid,
  username text,
  must_change_password boolean,
  created_at timestamp with time zone
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
#variable_conflict use_column
DECLARE
  v_user_id uuid;
BEGIN
  v_user_id := public._verify_app_session(p_token);
  RETURN QUERY
  SELECT u.id, u.username, u.must_change_password, u.created_at
  FROM public.users u
  WHERE u.id = v_user_id;
END;
$$;

-- 4. Change own password (clears must_change_password)
CREATE OR REPLACE FUNCTION public.app_change_password(
  p_token text,
  p_current_password text,
  p_new_password text
)
RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
  v_user_id uuid;
  v_hash text;
BEGIN
  v_user_id := public._verify_app_session(p_token);

  IF p_new_password IS NULL OR length(p_new_password) < 6 OR length(p_new_password) > 128 THEN
    RETURN false;
  END IF;

  SELECT u.password_hash INTO v_hash
  FROM public.users u
  WHERE u.id = v_user_id;

  IF NOT FOUND OR NOT public._verify_password_hash(p_current_password, v_hash) THEN
    RETURN false;
  END IF;

  UPDATE public.users u
  SET password_hash = extensions.crypt(p_new_password, extensions.gen_salt('bf', 10)),
      must_change_password = false
  WHERE u.id = v_user_id;

  RETURN true;
END;
$$;

-- 5. Admin: list users (safe projection without password_hash)
CREATE OR REPLACE FUNCTION public.app_admin_list_users(p_token text)
RETURNS TABLE (
  id uuid,
  username text,
  must_change_password boolean,
  created_at timestamp with time zone
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
#variable_conflict use_column
DECLARE
  v_user_id uuid;
  v_caller_username text;
BEGIN
  v_user_id := public._verify_app_session(p_token);
  SELECT u.username INTO v_caller_username FROM public.users u WHERE u.id = v_user_id;
  IF lower(COALESCE(v_caller_username, '')) <> 'admin' THEN
    RAISE EXCEPTION 'Forbidden: administrator privileges required' USING ERRCODE = '42501';
  END IF;

  RETURN QUERY
  SELECT u.id, u.username, u.must_change_password, u.created_at
  FROM public.users u
  ORDER BY lower(u.username);
END;
$$;

-- 6. Admin: create user (public registration stays closed)
CREATE OR REPLACE FUNCTION public.app_admin_create_user(
  p_token text,
  p_username text,
  p_password text,
  p_must_change_password boolean DEFAULT true
)
RETURNS TABLE (
  id uuid,
  username text,
  must_change_password boolean,
  created_at timestamp with time zone
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
#variable_conflict use_column
DECLARE
  v_caller_id uuid;
  v_caller_username text;
  v_clean text;
  v_new_id uuid;
  v_created_at timestamp with time zone;
BEGIN
  v_caller_id := public._verify_app_session(p_token);
  SELECT u.username INTO v_caller_username FROM public.users u WHERE u.id = v_caller_id;
  IF lower(COALESCE(v_caller_username, '')) <> 'admin' THEN
    RAISE EXCEPTION 'Forbidden: administrator privileges required' USING ERRCODE = '42501';
  END IF;

  v_clean := trim(COALESCE(p_username, ''));
  IF v_clean = '' OR p_password IS NULL OR length(p_password) < 6 OR length(p_password) > 128 THEN
    RAISE EXCEPTION 'Username and password (min 6 characters) are required' USING ERRCODE = '22023';
  END IF;

  IF EXISTS (SELECT 1 FROM public.users u WHERE lower(u.username) = lower(v_clean)) THEN
    RAISE EXCEPTION 'Username "%" already exists', v_clean USING ERRCODE = '23505';
  END IF;

  INSERT INTO public.users(username, password_hash, must_change_password)
  VALUES (
    v_clean,
    extensions.crypt(p_password, extensions.gen_salt('bf', 10)),
    COALESCE(p_must_change_password, true)
  )
  RETURNING users.id, users.created_at INTO v_new_id, v_created_at;

  INSERT INTO public.categories(user_id, name, color) VALUES
    (v_new_id, 'General', '#3b82f6'),
    (v_new_id, 'System', '#10b981'),
    (v_new_id, 'Download', '#f59e0b'),
    (v_new_id, 'API', '#8b5cf6'),
    (v_new_id, 'Temp', '#ef4444');

  INSERT INTO public.tags(user_id, name, color) VALUES
    (v_new_id, 'important', '#ef4444'),
    (v_new_id, 'network', '#3b82f6'),
    (v_new_id, 'review', '#f59e0b'),
    (v_new_id, 'resolved', '#10b981');

  RETURN QUERY
  SELECT v_new_id, v_clean, COALESCE(p_must_change_password, true), v_created_at;
END;
$$;

-- 7. Seed default categories and tags if user has none
CREATE OR REPLACE FUNCTION public.app_seed_defaults(p_token text)
RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
  v_user_id uuid;
BEGIN
  v_user_id := public._verify_app_session(p_token);

  IF NOT EXISTS (SELECT 1 FROM public.categories c WHERE c.user_id = v_user_id) THEN
    INSERT INTO public.categories(user_id, name, color) VALUES
      (v_user_id, 'General', '#3b82f6'),
      (v_user_id, 'System', '#10b981'),
      (v_user_id, 'Download', '#f59e0b'),
      (v_user_id, 'API', '#8b5cf6'),
      (v_user_id, 'Temp', '#ef4444');
  END IF;

  IF NOT EXISTS (SELECT 1 FROM public.tags t WHERE t.user_id = v_user_id) THEN
    INSERT INTO public.tags(user_id, name, color) VALUES
      (v_user_id, 'important', '#ef4444'),
      (v_user_id, 'network', '#3b82f6'),
      (v_user_id, 'review', '#f59e0b'),
      (v_user_id, 'resolved', '#10b981');
  END IF;

  RETURN true;
END;
$$;

-- 8. Categories CRUD
CREATE OR REPLACE FUNCTION public.app_get_categories(p_token text)
RETURNS TABLE (
  id uuid,
  user_id uuid,
  name text,
  color text,
  created_at timestamp with time zone
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
#variable_conflict use_column
DECLARE
  v_user_id uuid;
BEGIN
  v_user_id := public._verify_app_session(p_token);
  RETURN QUERY
  SELECT c.id, c.user_id, c.name, c.color, c.created_at
  FROM public.categories c
  WHERE c.user_id = v_user_id
  ORDER BY lower(c.name);
END;
$$;

CREATE OR REPLACE FUNCTION public.app_upsert_category(
  p_token text,
  p_id uuid,
  p_name text,
  p_color text DEFAULT '#3b82f6'
)
RETURNS uuid
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
  v_user_id uuid;
  v_id uuid;
  v_owner uuid;
BEGIN
  v_user_id := public._verify_app_session(p_token);
  v_id := COALESCE(p_id, gen_random_uuid());

  SELECT c.user_id INTO v_owner FROM public.categories c WHERE c.id = v_id;
  IF v_owner IS NOT NULL AND v_owner <> v_user_id THEN
    RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
  END IF;

  INSERT INTO public.categories(id, user_id, name, color)
  VALUES (v_id, v_user_id, trim(p_name), COALESCE(NULLIF(trim(p_color), ''), '#3b82f6'))
  ON CONFLICT (id) DO UPDATE
  SET name = EXCLUDED.name,
      color = EXCLUDED.color
  WHERE public.categories.user_id = v_user_id;

  RETURN v_id;
END;
$$;

CREATE OR REPLACE FUNCTION public.app_delete_category(p_token text, p_id uuid)
RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
  v_user_id uuid;
BEGIN
  v_user_id := public._verify_app_session(p_token);
  UPDATE public.logs l SET category_id = NULL WHERE l.category_id = p_id AND l.user_id = v_user_id;
  DELETE FROM public.categories c WHERE c.id = p_id AND c.user_id = v_user_id;
  RETURN true;
END;
$$;

-- 9. Tags CRUD
CREATE OR REPLACE FUNCTION public.app_get_tags(p_token text)
RETURNS TABLE (
  id uuid,
  user_id uuid,
  name text,
  color text,
  created_at timestamp with time zone
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
#variable_conflict use_column
DECLARE
  v_user_id uuid;
BEGIN
  v_user_id := public._verify_app_session(p_token);
  RETURN QUERY
  SELECT t.id, t.user_id, t.name, t.color, t.created_at
  FROM public.tags t
  WHERE t.user_id = v_user_id
  ORDER BY lower(t.name);
END;
$$;

CREATE OR REPLACE FUNCTION public.app_upsert_tag(
  p_token text,
  p_id uuid,
  p_name text,
  p_color text DEFAULT '#64748b'
)
RETURNS uuid
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
  v_user_id uuid;
  v_id uuid;
  v_owner uuid;
BEGIN
  v_user_id := public._verify_app_session(p_token);
  v_id := COALESCE(p_id, gen_random_uuid());

  SELECT t.user_id INTO v_owner FROM public.tags t WHERE t.id = v_id;
  IF v_owner IS NOT NULL AND v_owner <> v_user_id THEN
    RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
  END IF;

  INSERT INTO public.tags(id, user_id, name, color)
  VALUES (v_id, v_user_id, trim(p_name), COALESCE(NULLIF(trim(p_color), ''), '#64748b'))
  ON CONFLICT (id) DO UPDATE
  SET name = EXCLUDED.name,
      color = EXCLUDED.color
  WHERE public.tags.user_id = v_user_id;

  RETURN v_id;
END;
$$;

CREATE OR REPLACE FUNCTION public.app_delete_tag(p_token text, p_id uuid)
RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
  v_user_id uuid;
BEGIN
  v_user_id := public._verify_app_session(p_token);
  DELETE FROM public.log_tags lt WHERE lt.tag_id = p_id AND lt.user_id = v_user_id;
  DELETE FROM public.tags t WHERE t.id = p_id AND t.user_id = v_user_id;
  RETURN true;
END;
$$;

-- 10. Logs & Log-Tags CRUD
CREATE OR REPLACE FUNCTION public.app_get_logs(p_token text)
RETURNS TABLE (
  id uuid,
  user_id uuid,
  message text,
  category_id uuid,
  pinned boolean,
  attachment_name text,
  attachment_path text,
  attachment_size bigint,
  created_at timestamp with time zone,
  updated_at timestamp with time zone
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
#variable_conflict use_column
DECLARE
  v_user_id uuid;
BEGIN
  v_user_id := public._verify_app_session(p_token);
  RETURN QUERY
  SELECT
    l.id, l.user_id, l.message, l.category_id, l.pinned,
    l.attachment_name, l.attachment_path, l.attachment_size,
    l.created_at, l.updated_at
  FROM public.logs l
  WHERE l.user_id = v_user_id;
END;
$$;

CREATE OR REPLACE FUNCTION public.app_get_log_tags(p_token text)
RETURNS TABLE (
  log_id uuid,
  tag_id uuid,
  user_id uuid
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
#variable_conflict use_column
DECLARE
  v_user_id uuid;
BEGIN
  v_user_id := public._verify_app_session(p_token);
  RETURN QUERY
  SELECT lt.log_id, lt.tag_id, lt.user_id
  FROM public.log_tags lt
  WHERE lt.user_id = v_user_id;
END;
$$;

CREATE OR REPLACE FUNCTION public.app_upsert_log(
  p_token text,
  p_id uuid,
  p_message text,
  p_category_id uuid DEFAULT NULL,
  p_pinned boolean DEFAULT false,
  p_tag_ids uuid[] DEFAULT NULL,
  p_replace_tags boolean DEFAULT false,
  p_attachment_name text DEFAULT NULL,
  p_attachment_path text DEFAULT NULL,
  p_attachment_size bigint DEFAULT NULL,
  p_created_at timestamp with time zone DEFAULT NULL,
  p_updated_at timestamp with time zone DEFAULT NULL
)
RETURNS uuid
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
  v_user_id uuid;
  v_id uuid;
  v_owner uuid;
  v_safe_cat_id uuid;
BEGIN
  v_user_id := public._verify_app_session(p_token);
  v_id := COALESCE(p_id, gen_random_uuid());

  SELECT l.user_id INTO v_owner FROM public.logs l WHERE l.id = v_id;
  IF v_owner IS NOT NULL AND v_owner <> v_user_id THEN
    RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
  END IF;

  IF p_category_id IS NOT NULL THEN
    SELECT c.id INTO v_safe_cat_id
    FROM public.categories c
    WHERE c.id = p_category_id AND c.user_id = v_user_id;
  ELSE
    v_safe_cat_id := NULL;
  END IF;

  INSERT INTO public.logs(
    id, user_id, message, category_id, pinned,
    attachment_name, attachment_path, attachment_size,
    created_at, updated_at
  )
  VALUES (
    v_id, v_user_id, p_message, v_safe_cat_id, COALESCE(p_pinned, false),
    p_attachment_name, p_attachment_path, p_attachment_size,
    COALESCE(p_created_at, now()), COALESCE(p_updated_at, now())
  )
  ON CONFLICT (id) DO UPDATE
  SET message = EXCLUDED.message,
      category_id = EXCLUDED.category_id,
      pinned = EXCLUDED.pinned,
      attachment_name = EXCLUDED.attachment_name,
      attachment_path = EXCLUDED.attachment_path,
      attachment_size = EXCLUDED.attachment_size,
      updated_at = EXCLUDED.updated_at
  WHERE public.logs.user_id = v_user_id;

  IF COALESCE(p_replace_tags, false) THEN
    DELETE FROM public.log_tags lt WHERE lt.log_id = v_id AND lt.user_id = v_user_id;
    IF p_tag_ids IS NOT NULL AND array_length(p_tag_ids, 1) > 0 THEN
      INSERT INTO public.log_tags(log_id, tag_id, user_id)
      SELECT v_id, t.id, v_user_id
      FROM public.tags t
      WHERE t.user_id = v_user_id AND t.id = ANY(p_tag_ids)
      ON CONFLICT (log_id, tag_id) DO NOTHING;
    END IF;
  END IF;

  RETURN v_id;
END;
$$;

CREATE OR REPLACE FUNCTION public.app_toggle_pin(p_token text, p_id uuid)
RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
  v_user_id uuid;
BEGIN
  v_user_id := public._verify_app_session(p_token);
  UPDATE public.logs l
  SET pinned = NOT l.pinned,
      updated_at = now()
  WHERE l.id = p_id AND l.user_id = v_user_id;
  RETURN true;
END;
$$;

CREATE OR REPLACE FUNCTION public.app_delete_log(p_token text, p_id uuid)
RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
  v_user_id uuid;
BEGIN
  v_user_id := public._verify_app_session(p_token);
  DELETE FROM public.log_tags lt WHERE lt.log_id = p_id AND lt.user_id = v_user_id;
  DELETE FROM public.logs l WHERE l.id = p_id AND l.user_id = v_user_id;
  RETURN true;
END;
$$;

-- Allow the client role (`anon` / `authenticated`) ONLY to execute these RPCs.
GRANT USAGE ON SCHEMA public TO anon, authenticated;

REVOKE ALL ON FUNCTION
  public.app_login(text, text),
  public.app_logout(text),
  public.app_me(text),
  public.app_change_password(text, text, text),
  public.app_admin_list_users(text),
  public.app_admin_create_user(text, text, text, boolean),
  public.app_seed_defaults(text),
  public.app_get_categories(text),
  public.app_upsert_category(text, uuid, text, text),
  public.app_delete_category(text, uuid),
  public.app_get_tags(text),
  public.app_upsert_tag(text, uuid, text, text),
  public.app_delete_tag(text, uuid),
  public.app_get_logs(text),
  public.app_get_log_tags(text),
  public.app_upsert_log(text, uuid, text, uuid, boolean, uuid[], boolean, text, text, bigint, timestamp with time zone, timestamp with time zone),
  public.app_toggle_pin(text, uuid),
  public.app_delete_log(text, uuid)
FROM PUBLIC;

GRANT EXECUTE ON FUNCTION
  public.app_login(text, text),
  public.app_logout(text),
  public.app_me(text),
  public.app_change_password(text, text, text),
  public.app_admin_list_users(text),
  public.app_admin_create_user(text, text, text, boolean),
  public.app_seed_defaults(text),
  public.app_get_categories(text),
  public.app_upsert_category(text, uuid, text, text),
  public.app_delete_category(text, uuid),
  public.app_get_tags(text),
  public.app_upsert_tag(text, uuid, text, text),
  public.app_delete_tag(text, uuid),
  public.app_get_logs(text),
  public.app_get_log_tags(text),
  public.app_upsert_log(text, uuid, text, uuid, boolean, uuid[], boolean, text, text, bigint, timestamp with time zone, timestamp with time zone),
  public.app_toggle_pin(text, uuid),
  public.app_delete_log(text, uuid)
TO anon, authenticated;
