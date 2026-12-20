-- Incremental migration: add in-app account deletion RPC for Google Play compliance.
-- Run this once in your Supabase SQL Editor if your database was already created with schema.sql.

CREATE OR REPLACE FUNCTION public.lb_delete_account(
  p_token text,
  p_current_password text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, extensions
AS $$
DECLARE
  v_user public.users%ROWTYPE;
BEGIN
  v_user := public._lb_require_session(p_token, false);

  IF p_current_password IS NULL OR length(p_current_password) = 0 THEN
    RETURN jsonb_build_object(
      'ok', false,
      'code', 'INVALID_PASSWORD',
      'message', 'Current password is required.'
    );
  END IF;

  IF NOT public._lb_verify_password(p_current_password, v_user.password_hash) THEN
    RETURN jsonb_build_object(
      'ok', false,
      'code', 'INVALID_PASSWORD',
      'message', 'Current password is incorrect.'
    );
  END IF;

  DELETE FROM public.users WHERE id = v_user.id;

  RETURN jsonb_build_object(
    'ok', true,
    'message', 'Account permanently deleted.'
  );
END;
$$;

REVOKE ALL ON FUNCTION public.lb_delete_account(text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.lb_delete_account(text, text) TO anon, authenticated;

NOTIFY pgrst, 'reload schema';
