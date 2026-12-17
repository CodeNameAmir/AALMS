-- =============================================================================
-- Enable Public User Registration (`lb_register`) for Supabase Cloud Mode
-- =============================================================================
-- Run this in: Supabase Dashboard -> SQL Editor -> New Query
--
-- Creates `public.lb_register(p_username text, p_password text)` matching the
-- existing `lb_*` RPC layer used by the Logbook Android app & embedded web UI.
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS pgcrypto WITH SCHEMA extensions;

CREATE OR REPLACE FUNCTION public.lb_register(
  p_username text,
  p_password text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, extensions
AS $$
DECLARE
  v_clean text;
  v_new_id uuid;
BEGIN
  v_clean := trim(COALESCE(p_username, ''));
  IF length(v_clean) < 2 OR length(v_clean) > 64 THEN
    RAISE EXCEPTION 'Username must be between 2 and 64 characters.' USING ERRCODE = '22023';
  END IF;

  IF p_password IS NULL OR length(p_password) < 4 OR length(p_password) > 128 THEN
    RAISE EXCEPTION 'Password must be between 4 and 128 characters.' USING ERRCODE = '22023';
  END IF;

  IF EXISTS (SELECT 1 FROM public.users u WHERE lower(u.username) = lower(v_clean)) THEN
    RAISE EXCEPTION 'Username "%" already exists.', v_clean USING ERRCODE = '23505';
  END IF;

  INSERT INTO public.users (username, password_hash, must_change_password)
  VALUES (
    v_clean,
    extensions.crypt(p_password, extensions.gen_salt('bf', 10)),
    false
  )
  RETURNING id INTO v_new_id;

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

GRANT USAGE ON SCHEMA public TO anon, authenticated;
GRANT EXECUTE ON FUNCTION public.lb_register(text, text) TO anon, authenticated;
