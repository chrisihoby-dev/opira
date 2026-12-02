-- liquibase formatted sql

-- changeset opira:4
ALTER TABLE collection_sessions ADD COLUMN initiated_by VARCHAR(255);
