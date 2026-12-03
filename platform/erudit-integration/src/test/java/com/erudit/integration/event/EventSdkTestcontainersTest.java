package com.erudit.integration.event;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

@Testcontainers
class EventSdkTestcontainersTest {
    @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17-alpine");
    static JdbcClient jdbc; static JdbcOutboxStore outbox; static Inbox inbox;
    @BeforeAll static void setup(){
        var source=new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());jdbc=JdbcClient.create(source);
        jdbc.sql("CREATE TABLE event_outbox(sequence BIGSERIAL UNIQUE,id UUID PRIMARY KEY,topic VARCHAR(120),aggregate_id VARCHAR(120),payload JSONB,attempts INT DEFAULT 0,available_at TIMESTAMPTZ DEFAULT now(),created_at TIMESTAMPTZ DEFAULT now(),published_at TIMESTAMPTZ,last_error VARCHAR(1000))").update();
        jdbc.sql("CREATE TABLE event_inbox(event_id UUID,consumer VARCHAR(120),processed_at TIMESTAMPTZ DEFAULT now(),PRIMARY KEY(event_id,consumer))").update();
        outbox=new JdbcOutboxStore(jdbc);inbox=new Inbox(jdbc,new TransactionTemplate(new DataSourceTransactionManager(source)));
    }
    @Test void persistsRetriesPublishesAndDeduplicates(){
        var publisher=new JdbcDomainEventPublisher("test",outbox,new EventJson(JsonMapper.builder().findAndAddModules().build()));
        UUID id=publisher.publish("user.events","user-1","UserCreated",1,null,Map.of("userId","user-1"));
        var row=outbox.pending(10).getFirst();assertThat(row.id()).isEqualTo(id);assertThat(row.body()).contains("UserCreated");
        outbox.retry(id,Duration.ZERO,"temporary");assertThat(outbox.pending(10).getFirst().attempts()).isOne();outbox.published(id);assertThat(outbox.pending(10)).isEmpty();
        var event=new EventEnvelope(id,"UserCreated",1,java.time.Instant.now(),"test",null,null,Map.of());
        var calls=new java.util.concurrent.atomic.AtomicInteger();assertThat(inbox.consume(id,"consumer",ignored->calls.incrementAndGet(),event)).isTrue();
        assertThat(inbox.consume(id,"consumer",ignored->calls.incrementAndGet(),event)).isFalse();assertThat(calls).hasValue(1);
    }
    @Test void failedPredecessorBlocksLaterEventsButNotOtherAggregates() {
        var json=new EventJson(JsonMapper.builder().findAndAddModules().build());
        var publisher=new JdbcDomainEventPublisher("test",outbox,json);
        UUID first=publisher.publish("quiz.events","ordered","First",1,null,Map.of());
        publisher.publish("quiz.events","ordered","Second",1,null,Map.of());
        publisher.publish("quiz.events","independent","Other",1,null,Map.of());
        var down=new java.util.concurrent.atomic.AtomicBoolean(true);var delivered=new java.util.ArrayList<String>();
        var delivery=new OutboxPublisher(outbox,(topic,key,body)->{
            if(key.equals("ordered")&&down.get())throw new IllegalStateException("broker unavailable");
            delivered.add(json.read(body).eventType());
        },50);
        delivery.publish(); assertThat(delivered).containsExactly("Other");
        assertThat(outbox.pending(50)).noneMatch(row->json.read(row.body()).eventType().equals("Second"));
        down.set(false);outbox.retry(first,Duration.ZERO,"retry now");delivery.publish();delivery.publish();
        assertThat(delivered).containsExactly("Other","First","Second");
    }
}
