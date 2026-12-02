package com.erudit.file.adapter.out.persistence;

import com.erudit.file.application.port.FileMetadataRepository;
import com.erudit.file.domain.FileMetadata;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;

public final class JdbcFiles implements FileMetadataRepository {
    private final JdbcClient jdbc;
    public JdbcFiles(JdbcClient jdbc) { this.jdbc=jdbc; }
    public void insert(FileMetadata f) {
        jdbc.sql("INSERT INTO files(id,owner_id,name,content_type,size,state,created_at,updated_at) VALUES(:id,:owner,:name,:type,:size,'PENDING',:created,:created)")
                .param("id",f.id()).param("owner",f.ownerId()).param("name",f.name()).param("type",f.contentType())
                .param("size",f.size()).param("created",OffsetDateTime.ofInstant(f.createdAt(),ZoneOffset.UTC)).update();
    }
    public Optional<FileMetadata> get(UUID id) { return select(id, ""); }
    public Optional<FileMetadata> lock(UUID id) { return select(id, " FOR UPDATE"); }
    private Optional<FileMetadata> select(UUID id,String suffix) {
        return jdbc.sql("SELECT * FROM files WHERE id=:id"+suffix).param("id",id).query(this::map).optional();
    }
    public void update(FileMetadata f) {
        jdbc.sql("UPDATE files SET state=:state,sha256=:sha,updated_at=now() WHERE id=:id")
                .param("state",f.state().name()).param("sha",f.sha256()).param("id",f.id()).update();
    }
    public List<FileMetadata> stale(Instant cutoff,int limit) {
        return jdbc.sql("SELECT * FROM files WHERE state IN ('PENDING','DELETING') AND updated_at<:cutoff ORDER BY updated_at,id LIMIT :limit")
                .param("cutoff",OffsetDateTime.ofInstant(cutoff,ZoneOffset.UTC)).param("limit",Math.min(50,limit)).query(this::map).list();
    }
    private FileMetadata map(ResultSet r,int row) throws SQLException {
        return new FileMetadata(r.getObject("id",UUID.class),r.getObject("owner_id",UUID.class),r.getString("name"),r.getString("content_type"),
                r.getLong("size"),r.getString("sha256"),FileMetadata.State.valueOf(r.getString("state")),r.getObject("created_at",OffsetDateTime.class).toInstant());
    }
}
