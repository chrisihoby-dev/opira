-- liquibase formatted sql

-- changeset opira:1
CREATE TABLE IF NOT EXISTS collection_sessions (
    id VARCHAR(50) PRIMARY KEY,
    type VARCHAR(50) NOT NULL,
    root_url TEXT NULL,
    search_text VARCHAR(255) NULL,
    search_label VARCHAR(100) NULL,
    search_value VARCHAR(255) NULL,
    status VARCHAR(50) NOT NULL,
    started_at BIGINT NOT NULL,
    ended_at BIGINT NULL,
    total_harvested INT NOT NULL,
    total_scraped INT NOT NULL,
    total_success INT DEFAULT 0 NOT NULL,
    total_failure INT DEFAULT 0 NOT NULL,
    external_errors INT DEFAULT 0 NOT NULL,
    is_harvesting_complete BOOLEAN DEFAULT FALSE NOT NULL,
    concurrency INT DEFAULT 5 NOT NULL,
    delay_ms BIGINT DEFAULT 1000 NOT NULL,
    pause_reason TEXT NULL
);

CREATE TABLE IF NOT EXISTS queued_urls (
    id VARCHAR(150) PRIMARY KEY,
    session_id VARCHAR(50) NOT NULL,
    url TEXT NOT NULL,
    ean VARCHAR(50) NULL,
    status VARCHAR(50) NOT NULL,
    error_message TEXT NULL
);
