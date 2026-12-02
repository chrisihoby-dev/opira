-- Copied unchanged from the official Supabase self-hosting setup (Apache-2.0):
-- https://github.com/supabase/supabase/blob/master/docker/volumes/db/jwt.sql
\set jwt_exp `echo "$JWT_EXP"`

ALTER DATABASE postgres SET "app.settings.jwt_exp" TO :'jwt_exp';
