ALTER TABLE content ADD COLUMN file_id UUID;
CREATE TABLE legacy_content_media (
 content_id UUID PRIMARY KEY REFERENCES content(id), legacy_url VARCHAR(1000) NOT NULL,
 media_id UUID, storage_key VARCHAR(100), original_name VARCHAR(255), content_type VARCHAR(100),
 migrated_file_id UUID, recorded_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
-- Preserve every old reference and object locator before retiring local reads/writes.
INSERT INTO legacy_content_media(content_id,legacy_url,media_id,storage_key,original_name,content_type)
SELECT c.id,c.media_url,m.id,m.storage_key,m.original_name,m.content_type FROM content c
LEFT JOIN media_files m ON c.media_url='/api/v1/media/'||m.id::text WHERE c.media_url IS NOT NULL;
ALTER TABLE content DROP COLUMN media_url;
CREATE TABLE content_file_links(file_id UUID PRIMARY KEY,deleted BOOLEAN NOT NULL DEFAULT false);
CREATE INDEX idx_content_file_id ON content(file_id) WHERE file_id IS NOT NULL;
