package com.erudit.file.adapter.out.persistence;

import com.erudit.file.application.port.FileMetadataRepository;
import com.erudit.file.domain.FileMetadata;
import com.erudit.file.domain.FileMetadata.State;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;

public class JdbcFileMetadata implements FileMetadataRepository {
    private final JdbcClient jdbc;
    private static final RowMapper<FileMetadata> ROW = (rs, row) -> new FileMetadata(
            rs.getObject("id", UUID.class), rs.getObject("owner_id", UUID.class), rs.getString("name"),
            rs.getString("content_type"), rs.getLong("size"), rs.getString("sha256"),
            State.valueOf(rs.getString("state")), rs.getTimestamp("updated_at").toInstant());
    public JdbcFileMetadata(JdbcClient jdbc) { this.jdbc = jdbc; }
    public Optional<FileMetadata> find(UUID id) {
        return jdbc.sql("SELECT * FROM files WHERE id=:id").param("id", id).query(ROW).optional();
    }
    public boolean reserve(FileMetadata file) {
        return jdbc.sql("""
                INSERT INTO files(id,owner_id,name,content_type,size,sha256,state,updated_at)
                VALUES(:id,:owner,:name,:mime,:size,:sha,'STAGING',:at) ON CONFLICT DO NOTHING
                """).param("id", file.id()).param("owner", file.ownerId()).param("name", file.name())
                .param("mime", file.contentType()).param("size", file.size()).param("sha", file.sha256())
                .param("at", java.sql.Timestamp.from(file.updatedAt())).update() == 1;
    }
    public boolean transition(FileMetadata before, FileMetadata after) {
        return jdbc.sql("UPDATE files SET state=:next,updated_at=:at WHERE id=:id AND state=:previous")
                .param("next", after.state().name()).param("at", java.sql.Timestamp.from(after.updatedAt()))
                .param("id", before.id()).param("previous", before.state().name()).update() == 1;
    }
    public List<FileMetadata> interrupted(Instant before, int limit) {
        return jdbc.sql("SELECT * FROM files WHERE state IN ('STAGING','DELETING') AND updated_at<:before ORDER BY updated_at,id LIMIT :limit")
                .param("before", java.sql.Timestamp.from(before)).param("limit", Math.min(50, Math.max(1, limit))).query(ROW).list();
    }
}
