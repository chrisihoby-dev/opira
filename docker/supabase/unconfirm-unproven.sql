-- Applied by supabase-init when Google sign-in is on (docker/supabase/auth-start.sh says why it matters).
--
-- Accounts made while STACK_EMAIL_AUTOCONFIRM was true count as confirmed, though nobody proved the address is theirs.
-- This takes the confirmation back and signs them out: the auth server then removes their password when the owner of the
-- address signs in with Google, but it would leave a session opened earlier working. Their users confirm by mail at the
-- next login. An account is left alone when it was sent a confirmation mail, has a provider's identity, or is an admin
-- (the bootstrap admin and the scraper, confirmed by the operator).
WITH unproven AS (
  SELECT u.id
  FROM auth.users u
  WHERE u.email_confirmed_at IS NOT NULL
    AND u.confirmation_sent_at IS NULL
    AND NOT coalesce(u.raw_app_meta_data -> 'roles' ? 'admin', false)
    AND NOT EXISTS (SELECT 1 FROM auth.identities i WHERE i.user_id = u.id AND i.provider <> 'email')
), signed_out AS (
  DELETE FROM auth.sessions s USING unproven WHERE s.user_id = unproven.id
)
UPDATE auth.users SET email_confirmed_at = NULL FROM unproven WHERE users.id = unproven.id;
