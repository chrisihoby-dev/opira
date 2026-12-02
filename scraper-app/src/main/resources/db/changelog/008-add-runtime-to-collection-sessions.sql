-- liquibase formatted sql

-- changeset opira:008-add-runtime-to-collection-sessions
-- Where the worker that last ran the session reached the network from (`ip (ASN org)`) and its build identity.
ALTER TABLE collection_sessions ADD COLUMN egress TEXT;
ALTER TABLE collection_sessions ADD COLUMN build TEXT;
