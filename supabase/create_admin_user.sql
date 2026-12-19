-- =============================================================================
-- Create an Initial Verified User Account (Self-Hosting Helper)
-- =============================================================================
-- Run this in: Supabase Dashboard -> SQL Editor -> New Query
--
-- Use this script if you want to create an initial verified account without
-- configuring Cloudflare Turnstile or an outbound email provider first.
--
-- IMPORTANT:
-- 1. Replace the placeholder username, email, and strong password below before running.
-- 2. Set `must_change_password = true` if you want the user to rotate the
--    initial password right after signing in (or `false` for personal setups).
-- 3. Never commit a copy of this file containing a real password.
-- =============================================================================

DO $$
DECLARE
  v_username text := 'admin';
  v_email text := 'admin@yourdomain.com';
  v_password text := 'REPLACE_WITH_A_STRONG_PASSWORD';
  v_must_change_password boolean := false;
  v_user_id uuid;
BEGIN
  IF v_password = 'REPLACE_WITH_A_STRONG_PASSWORD' OR length(v_password) < 8 THEN
    RAISE EXCEPTION 'Please replace the placeholder password with a strong password (8+ characters).';
  END IF;

  INSERT INTO public.users (
    username,
    email,
    password_hash,
    email_verified,
    email_verified_at,
    must_change_password
  )
  VALUES (
    trim(v_username),
    lower(trim(v_email)),
    extensions.crypt(v_password, extensions.gen_salt('bf', 10)),
    true,
    now(),
    v_must_change_password
  )
  RETURNING id INTO v_user_id;

  -- Seed starter categories for the new user
  INSERT INTO public.categories (user_id, name, color) VALUES
    (v_user_id, 'General', '#3b82f6'),
    (v_user_id, 'System', '#10b981'),
    (v_user_id, 'API', '#8b5cf6')
  ON CONFLICT (user_id, lower(name)) DO NOTHING;

  RAISE NOTICE 'Created verified user "%" (%) with id %', v_username, v_email, v_user_id;
END;
$$;
