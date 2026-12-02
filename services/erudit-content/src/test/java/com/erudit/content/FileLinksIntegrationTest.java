package com.erudit.content;

import com.erudit.content.application.ContentFiles;
import com.erudit.content.adapter.in.kafka.FileLifecycle;
import com.erudit.content.service.ContentItemService;
import com.erudit.integration.event.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Testcontainers
@SpringBootTest(properties={"spring.config.name=isolated-test","spring.cloud.config.enabled=false","eureka.client.enabled=false"})
class FileLinksIntegrationTest {
    @Container @ServiceConnection static final PostgreSQLContainer PG=new PostgreSQLContainer("postgres:17-alpine");
    @MockitoBean DomainEventPublisher publisher;
    @MockitoBean ContentFiles.MetadataQuery query;
    @Autowired ContentItemService service;
    @Autowired ContentFiles files;
    @Autowired JdbcTemplate jdbc;
    @Autowired JdbcClient client;
    @Autowired PlatformTransactionManager manager;
    ContentItemService.Draft draft(UUID id) {
        return new ContentItemService.Draft(UUID.fromString("10000000-0000-0000-0000-000000000001"),"ARTICLE",
                "Linked file","Description","Fact text",id,"BEGINNER",1,false,List.of());
    }
    @Test void duplicateDeleteClearsOnlyMatchingReferencesAndPreventsReattachment() {
        UUID id=UUID.randomUUID(),owner=UUID.randomUUID();
        when(query.get(id,owner)).thenReturn(new ContentFiles.Metadata(id,owner,"text/plain"));
        var content=service.create(draft(id),owner); var unrelated=service.create(draft(null));
        var mapper=JsonMapper.builder().findAndAddModules().build();
        var listener=new FileLifecycle(files,new Inbox(client,new TransactionTemplate(manager)),mapper);
        var event=new EventEnvelope(UUID.randomUUID(),"FileDeleted",1,Instant.now(),"erudit-file",null,owner,Map.of("fileId",id.toString()));
        String body=new EventJson(mapper).write(event); listener.receive(body); listener.receive(body);
        assertThat(service.get(content.id()).fileId()).isNull(); assertThat(service.get(unrelated.id()).fileId()).isNull();
        assertThat(jdbc.queryForObject("select count(*) from event_inbox where event_id=?",Integer.class,event.eventId())).isOne();
        assertThatThrownBy(()->service.create(draft(id),owner)).hasMessageContaining("deleted");
    }
    @Test void deletionWaitsForConcurrentAttachmentAndClearsTheCommittedRow() throws Exception {
        UUID id=UUID.randomUUID(),owner=UUID.randomUUID(); var checked=new CountDownLatch(1); var release=new CountDownLatch(1);
        when(query.get(id,owner)).thenAnswer(call->{ checked.countDown(); assertThat(release.await(10,TimeUnit.SECONDS)).isTrue();
            return new ContentFiles.Metadata(id,owner,"text/plain"); });
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            var attach=executor.submit(()->service.create(draft(id),owner)); assertThat(checked.await(10,TimeUnit.SECONDS)).isTrue();
            var deleting=executor.submit(()->new TransactionTemplate(manager).execute(status->{files.deleted(id);return null;}));
            release.countDown(); var content=attach.get(15,TimeUnit.SECONDS); deleting.get(15,TimeUnit.SECONDS);
            assertThat(service.get(content.id()).fileId()).isNull();
        }
    }
    @Test void failedMetadataQueryRollsBackTheReferenceAndContent() {
        UUID id=UUID.randomUUID(),owner=UUID.randomUUID(); when(query.get(id,owner)).thenThrow(new IllegalStateException("offline"));
        assertThatThrownBy(()->service.create(draft(id),owner)).hasMessage("offline");
        assertThat(jdbc.queryForObject("select count(*) from content_file_links where file_id=?",Integer.class,id)).isZero();
    }
    @Test void upgradePreservesLegacyLocatorsBeforeRetiringTheColumn() throws Exception {
        String schema="legacy_upgrade";
        String location="filesystem:"+java.nio.file.Path.of("src/main/resources/db/migration").toAbsolutePath();
        var old=org.flywaydb.core.Flyway.configure().dataSource(PG.getJdbcUrl(),PG.getUsername(),PG.getPassword())
                .schemas(schema).defaultSchema(schema).locations(location).target("4").load();
        old.migrate(); UUID id=UUID.randomUUID(),media=UUID.randomUUID();
        try(var connection=java.sql.DriverManager.getConnection(PG.getJdbcUrl(),PG.getUsername(),PG.getPassword());var sql=connection.createStatement()) {
            sql.execute("set search_path to "+schema);
            sql.execute("insert into media_files values('"+media+"','old-key','old.png','image/png',8,now())");
            sql.execute("insert into content values('"+id+"','10000000-0000-0000-0000-000000000001','ARTICLE','Old','Description','Body','/api/v1/media/"+media+"','BEGINNER',1,false,'PUBLISHED',now(),now())");
            var upgrade=org.flywaydb.core.Flyway.configure().dataSource(PG.getJdbcUrl(),PG.getUsername(),PG.getPassword())
                    .schemas(schema).defaultSchema(schema).locations(location).load();
            assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(2); assertThat(upgrade.migrate().migrationsExecuted).isZero();
            try(var row=sql.executeQuery("select legacy_url,storage_key,original_name from legacy_content_media where content_id='"+id+"'")) {
                assertThat(row.next()).isTrue(); assertThat(row.getString(1)).isEqualTo("/api/v1/media/"+media);
                assertThat(row.getString(2)).isEqualTo("old-key"); assertThat(row.getString(3)).isEqualTo("old.png");
            }
            try(var row=sql.executeQuery("select file_id from content where id='"+id+"'")) { assertThat(row.next()).isTrue(); assertThat(row.getObject(1)).isNull(); }
            assertThatThrownBy(()->sql.executeQuery("select media_url from content")).isInstanceOf(java.sql.SQLException.class);
        }
    }
}
