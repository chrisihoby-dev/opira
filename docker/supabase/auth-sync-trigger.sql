-- Optional: tells the book API about users who sign in through an OAuth provider (Google, GitHub...).
--
-- Applied by supabase-init only when ENABLE_AUTH_SYNC_WEBHOOK=true. In the default stack OAuth is off and e-mail users
-- are created by the book API's own sign-up route, so the book API ignores every event this would send: that is why it
-- is off by default.
--
-- psql variables: :webhook_url, :webhook_secret
DROP TRIGGER IF EXISTS "auth-sync" ON auth.users;

SELECT format(
  $$CREATE TRIGGER "auth-sync"
      AFTER INSERT OR UPDATE OR DELETE ON auth.users
      FOR EACH ROW EXECUTE FUNCTION supabase_functions.http_request(%L, 'POST', %L, '{}', '2000')$$,
  :'webhook_url',
  json_build_object('Content-Type', 'application/json', 'X-Webhook-Secret', :'webhook_secret')::text
) AS statement \gset

:statement
