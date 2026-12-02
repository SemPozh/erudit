CREATE TABLE files (
 id UUID PRIMARY KEY, owner_id UUID NOT NULL, name VARCHAR(120) NOT NULL,
 content_type VARCHAR(100) NOT NULL, size BIGINT NOT NULL CHECK(size>0), sha256 VARCHAR(64),
 state VARCHAR(16) NOT NULL CHECK(state IN ('PENDING','READY','DELETING','DELETED')),
 created_at TIMESTAMPTZ NOT NULL, updated_at TIMESTAMPTZ NOT NULL,
 CHECK(state NOT IN ('READY') OR sha256 IS NOT NULL)
);
CREATE INDEX idx_files_recovery ON files(updated_at,id) WHERE state IN ('PENDING','DELETING');
CREATE TABLE event_outbox(
 id UUID PRIMARY KEY, topic VARCHAR(120) NOT NULL, aggregate_id VARCHAR(120) NOT NULL,
 payload JSONB NOT NULL, attempts INTEGER NOT NULL DEFAULT 0,
 available_at TIMESTAMPTZ NOT NULL DEFAULT now(), created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 published_at TIMESTAMPTZ, last_error VARCHAR(1000));
CREATE INDEX idx_file_outbox_pending ON event_outbox(available_at,created_at) WHERE published_at IS NULL;
CREATE TABLE event_inbox(event_id UUID NOT NULL,consumer VARCHAR(120) NOT NULL,
 processed_at TIMESTAMPTZ NOT NULL DEFAULT now(),PRIMARY KEY(event_id,consumer));
