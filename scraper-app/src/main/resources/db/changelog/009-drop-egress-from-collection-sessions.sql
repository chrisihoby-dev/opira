-- liquibase formatted sql

-- changeset opira:009-drop-egress-from-collection-sessions
-- Nothing records the worker's network address any more; the build identity stays.
ALTER TABLE collection_sessions DROP COLUMN IF EXISTS egress;
-- rollback ALTER TABLE collection_sessions ADD COLUMN egress TEXT;
