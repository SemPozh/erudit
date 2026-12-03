package com.erudit.content.adapter.out.persistence;

import com.erudit.content.application.ContentFiles;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public final class JdbcFileLinks implements ContentFiles.Links {
    private final JdbcClient jdbc;
    public JdbcFileLinks(JdbcClient jdbc) { this.jdbc=jdbc; }
    public boolean lock(UUID id) {
        jdbc.sql("INSERT INTO content_file_links(file_id,deleted) VALUES(:id,false) ON CONFLICT DO NOTHING").param("id",id).update();
        return !jdbc.sql("SELECT deleted FROM content_file_links WHERE file_id=:id FOR UPDATE").param("id",id).query(Boolean.class).single();
    }
    public void deleted(UUID id) {
        lock(id);
        jdbc.sql("UPDATE content_file_links SET deleted=true WHERE file_id=:id").param("id",id).update();
        jdbc.sql("UPDATE content SET file_id=null,updated_at=now() WHERE file_id=:id").param("id",id).update();
    }
}
