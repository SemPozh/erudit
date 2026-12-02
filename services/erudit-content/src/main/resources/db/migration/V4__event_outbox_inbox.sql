CREATE TABLE event_outbox(
 id UUID PRIMARY KEY, topic VARCHAR(120) NOT NULL, aggregate_id VARCHAR(120) NOT NULL,
 payload JSONB NOT NULL, attempts INTEGER NOT NULL DEFAULT 0,
 available_at TIMESTAMPTZ NOT NULL DEFAULT now(), created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 published_at TIMESTAMPTZ, last_error VARCHAR(1000));
CREATE INDEX idx_content_outbox_pending ON event_outbox(available_at,created_at) WHERE published_at IS NULL;
CREATE TABLE event_inbox(event_id UUID NOT NULL,consumer VARCHAR(120) NOT NULL,
 processed_at TIMESTAMPTZ NOT NULL DEFAULT now(),PRIMARY KEY(event_id,consumer));
