ALTER TABLE event_outbox ADD COLUMN sequence BIGSERIAL UNIQUE;
CREATE INDEX idx_outbox_aggregate_order ON event_outbox(topic,aggregate_id,sequence) WHERE published_at IS NULL;
