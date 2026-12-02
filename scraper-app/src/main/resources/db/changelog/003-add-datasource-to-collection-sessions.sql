-- liquibase formatted sql

-- changeset opira:003-add-datasource-to-collection-sessions
ALTER TABLE collection_sessions ADD COLUMN data_source VARCHAR(50);

-- Update existing data mapping old types to new type and data_source enums
UPDATE collection_sessions SET data_source = 'BOOKSHOP', type = 'SCRAPE' WHERE type = 'bookshop';
UPDATE collection_sessions SET data_source = 'GUTENBERG', type = 'SCRAPE' WHERE type = 'gutenberg';
UPDATE collection_sessions SET data_source = 'GOOGLE_BOOKS', type = 'API' WHERE type = 'google-books';
-- Also map if any existing data were already saved as 'scrape'/'api' but with no data_source (from our intermediate state)
UPDATE collection_sessions SET data_source = 'BOOKSHOP' WHERE type = 'scrape' AND data_source IS NULL;
UPDATE collection_sessions SET data_source = 'GOOGLE_BOOKS' WHERE type = 'api' AND data_source IS NULL;
UPDATE collection_sessions SET data_source = 'BOOKSHOP' WHERE type = 'SCRAPE' AND data_source IS NULL;
UPDATE collection_sessions SET data_source = 'GOOGLE_BOOKS' WHERE type = 'API' AND data_source IS NULL;

-- Finally make it NOT NULL
ALTER TABLE collection_sessions ALTER COLUMN data_source SET NOT NULL;

-- rollback ALTER TABLE collection_sessions DROP COLUMN data_source;
