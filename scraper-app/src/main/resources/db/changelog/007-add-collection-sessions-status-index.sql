-- liquibase formatted sql

-- changeset opira:007-add-collection-sessions-status-started-at-index
-- Serves the expired-lease watchdog / startup reconciliation (status IN (...) / status = 'PENDING' AND started_at < ?)
-- and status-filtered session listings ordered by started_at DESC.
CREATE INDEX IF NOT EXISTS idx_collection_sessions_status_started_at
    ON collection_sessions (status, started_at DESC);

-- rollback DROP INDEX IF EXISTS idx_collection_sessions_status_started_at;
