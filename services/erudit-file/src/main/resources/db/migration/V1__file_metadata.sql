CREATE TABLE files (
    id UUID PRIMARY KEY,
    owner_id UUID NOT NULL,
    name VARCHAR(200) NOT NULL,
    content_type VARCHAR(100) NOT NULL,
    size BIGINT NOT NULL CHECK (size > 0 AND size <= 52428800),
    sha256 CHAR(64) NOT NULL,
    state VARCHAR(16) NOT NULL CHECK (state IN ('STAGING','STORED','DELETING','DELETED')),
    updated_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_file_interrupted ON files(updated_at,id) WHERE state IN ('STAGING','DELETING');
