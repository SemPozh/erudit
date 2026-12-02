package com.erudit.integration.event;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

public final class JdbcOutboxStore implements OutboxStore {
    private final JdbcClient jdbc;
    public JdbcOutboxStore(JdbcClient jdbc) { this.jdbc = jdbc; }
    public void append(UUID id,String topic,String key,String body) {
        jdbc.sql("INSERT INTO event_outbox(id,topic,aggregate_id,payload) VALUES(:id,:topic,:key,CAST(:body AS jsonb))")
                .param("id",id).param("topic",topic).param("key",key).param("body",body).update();
    }
    public List<OutboxEvent> pending(int limit) {
        return jdbc.sql("SELECT id,topic,aggregate_id,payload::text,attempts,available_at FROM event_outbox WHERE published_at IS NULL AND available_at<=now() ORDER BY created_at LIMIT :limit FOR UPDATE SKIP LOCKED")
                .param("limit",limit).query((rs,row)->new OutboxEvent(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),rs.getString(4),rs.getInt(5),rs.getTimestamp(6).toInstant())).list();
    }
    public void published(UUID id) { jdbc.sql("UPDATE event_outbox SET published_at=now(),last_error=NULL WHERE id=:id").param("id",id).update(); }
    public void retry(UUID id,Duration delay,String error) {
        jdbc.sql("UPDATE event_outbox SET attempts=attempts+1,available_at=now()+CAST(:delay AS interval),last_error=:error WHERE id=:id")
                .param("id",id).param("delay",delay.toSeconds()+" seconds").param("error",truncate(error)).update();
    }
    private static String truncate(String value){return value==null?null:value.substring(0,Math.min(1000,value.length()));}
}
