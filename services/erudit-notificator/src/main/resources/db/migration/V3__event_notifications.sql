CREATE TABLE event_inbox(event_id UUID NOT NULL,consumer VARCHAR(150) NOT NULL,processed_at TIMESTAMPTZ NOT NULL DEFAULT now(),PRIMARY KEY(event_id,consumer));
CREATE TABLE event_outbox(id UUID PRIMARY KEY,topic VARCHAR(200) NOT NULL,event_key VARCHAR(200) NOT NULL,payload TEXT NOT NULL,created_at TIMESTAMPTZ NOT NULL DEFAULT now(),published_at TIMESTAMPTZ,attempts INTEGER NOT NULL DEFAULT 0,next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now());
CREATE INDEX idx_notification_outbox_pending ON event_outbox(published_at,next_attempt_at,created_at);
ALTER TABLE notifications ADD COLUMN event_id UUID UNIQUE;
ALTER TABLE notifications ADD COLUMN channel VARCHAR(20) NOT NULL DEFAULT 'IN_APP';
ALTER TABLE notifications ADD COLUMN delivery_status VARCHAR(20) NOT NULL DEFAULT 'PENDING';
CREATE TABLE notification_dlt(event_id UUID PRIMARY KEY,notification_id UUID NOT NULL REFERENCES notifications(id),payload TEXT NOT NULL,reason VARCHAR(500) NOT NULL,attempts INTEGER NOT NULL,created_at TIMESTAMPTZ NOT NULL DEFAULT now(),replayed_at TIMESTAMPTZ,replayed_by UUID);
INSERT INTO notification_templates(id,code,title_template,body_template) VALUES
('40000000-0000-0000-0000-000000000002','QUIZ_COMPLETED','Quiz completed','Your quiz result is ready'),
('40000000-0000-0000-0000-000000000003','PAYMENT_SUCCEEDED','Payment received','Your payment was completed'),
('40000000-0000-0000-0000-000000000004','CONTENT_PUBLISHED','Content published','Your content is now available')
ON CONFLICT(code) DO NOTHING;
