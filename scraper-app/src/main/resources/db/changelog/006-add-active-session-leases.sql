-- liquibase formatted sql
-- changeset antigravity:6
CREATE TABLE active_session_leases (
    session_id VARCHAR(50) PRIMARY KEY,
    worker_id VARCHAR(50) NOT NULL,
    expires_at BIGINT NOT NULL
);
