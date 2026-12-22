-- Row-level security of the bucket `images`, applied by supabase-init (safe to run again).
--
--   * anyone may read the public bucket (covers and avatars are shown to everybody);
--   * a signed-in user may create and replace only their own profile picture, `profiles/<their user id>.<extension>`,
--     which is the path the web and the mobile app upload to (with `upsert`, hence INSERT and UPDATE);
--   * what a file may be (raster images, 5 MB) is a setting of the bucket, not a policy: see init.sh;
--   * book covers (`books-cover/...`) are written by the backend with the service-role key, which bypasses these rules.
DROP POLICY IF EXISTS "images are public" ON storage.objects;
DROP POLICY IF EXISTS "own profile picture insert" ON storage.objects;
DROP POLICY IF EXISTS "own profile picture update" ON storage.objects;

CREATE POLICY "images are public" ON storage.objects
  FOR SELECT TO public
  USING (bucket_id = 'images');

CREATE POLICY "own profile picture insert" ON storage.objects
  FOR INSERT TO authenticated
  WITH CHECK (bucket_id = 'images' AND name LIKE 'profiles/' || auth.uid()::text || '.%');

CREATE POLICY "own profile picture update" ON storage.objects
  FOR UPDATE TO authenticated
  USING (bucket_id = 'images' AND name LIKE 'profiles/' || auth.uid()::text || '.%')
  WITH CHECK (bucket_id = 'images' AND name LIKE 'profiles/' || auth.uid()::text || '.%');
