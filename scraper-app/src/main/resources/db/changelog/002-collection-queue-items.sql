-- liquibase formatted sql

-- changeset opira:002-collection-queue-items
ALTER TABLE queued_urls RENAME TO collection_queue_items;
ALTER TABLE collection_queue_items ADD COLUMN item_type VARCHAR(50) DEFAULT 'SCRAPE_URL' NOT NULL;
ALTER TABLE collection_queue_items ADD COLUMN page INTEGER;
ALTER TABLE collection_queue_items ALTER COLUMN url DROP NOT NULL;

-- rollback ALTER TABLE collection_queue_items ALTER COLUMN url SET NOT NULL;
-- rollback ALTER TABLE collection_queue_items DROP COLUMN page;
-- rollback ALTER TABLE collection_queue_items DROP COLUMN item_type;
-- rollback ALTER TABLE collection_queue_items RENAME TO queued_urls;
