-- liquibase formatted sql

-- changeset opira:5
ALTER TABLE collection_sessions ADD COLUMN harvest_error TEXT;
