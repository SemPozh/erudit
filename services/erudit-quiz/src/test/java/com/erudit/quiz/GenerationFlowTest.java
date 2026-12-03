package com.erudit.quiz;

import com.erudit.quiz.application.port.GenerationOperations;
import com.erudit.integration.event.*;
import com.erudit.integration.adapter.out.kafka.KafkaEventTransport;
import com.erudit.aiplatform.adapter.in.kafka.GenerationWorker;
import com.erudit.aiplatform.service.*;
import java.time.Duration;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.apache.kafka.clients.consumer.*;
import org.apache.kafka.common.serialization.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.*;
import org.springframework.kafka.core.*;
import org.springframework.kafka.listener.*;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers @AutoConfigureMockMvc
@SpringBootTest(properties={"spring.config.name=isolated-test","spring.cloud.config.enabled=false","eureka.client.enabled=false",
        "spring.application.name=erudit-quiz","erudit.events.enabled=true","erudit.events.outbox-delay=PT1H",
        "erudit.generation.consumer.enabled=true","spring.kafka.consumer.auto-offset-reset=earliest",
        "spring.kafka.consumer.key-deserializer=org.apache.kafka.common.serialization.StringDeserializer",
        "spring.kafka.consumer.value-deserializer=org.apache.kafka.common.serialization.StringDeserializer"})
class GenerationFlowTest {
    @Container @ServiceConnection static final PostgreSQLContainer QUIZ=new PostgreSQLContainer("postgres:17-alpine");
    @Container static final PostgreSQLContainer AI=new PostgreSQLContainer("postgres:17-alpine");
    @Container static final KafkaContainer KAFKA=new KafkaContainer("apache/kafka-native:4.1.1");
    @DynamicPropertySource static void kafka(DynamicPropertyRegistry r) { r.add("spring.kafka.bootstrap-servers",KAFKA::getBootstrapServers); }
    @Autowired MockMvc mvc;
    @Autowired GenerationOperations operations;
    @Autowired JdbcTemplate jdbc;
    @Autowired OutboxPublisher publisher;
    @Autowired KafkaTemplate<String,String> kafka;
    @Autowired ObjectMapper mapper;

    @Test void durableRequestResultDuplicateAndFailureCrossRealKafkaWithTwoOwnedDatabases() throws Exception {
        var source=new DriverManagerDataSource(AI.getJdbcUrl(),AI.getUsername(),AI.getPassword());
        org.flywaydb.core.Flyway.configure().dataSource(source).locations("filesystem:../erudit-ai-platform/src/main/resources/db/migration").load().migrate();
        var aiJdbc=JdbcClient.create(source);var tx=new TransactionTemplate(new DataSourceTransactionManager(source));
        var store=new JdbcOutboxStore(aiJdbc);var events=new JdbcDomainEventPublisher("erudit-ai-platform",store,new EventJson(mapper));
        var generator=mock(GenerationService.class);
        when(generator.quiz(any(),any())).thenReturn(new GenerationProvider.QuizResult("Generated question",List.of("A","B"),1));
        var worker=new GenerationWorker(generator,new Inbox(aiJdbc,tx),events,mapper,kafka);
        var consumerProperties=new HashMap<String,Object>();consumerProperties.put("bootstrap.servers",KAFKA.getBootstrapServers());
        consumerProperties.put("group.id","ai-quiz-worker-v1");consumerProperties.put("auto.offset.reset","earliest");
        consumerProperties.put("enable.auto.commit",false);consumerProperties.put("key.deserializer",StringDeserializer.class);consumerProperties.put("value.deserializer",StringDeserializer.class);
        var containerProperties=new ContainerProperties("ai.quiz.requested","ai-platform.retry");
        containerProperties.setMessageListener((MessageListener<String,String>)worker::receive);
        var container=new KafkaMessageListenerContainer<>(new DefaultKafkaConsumerFactory<String,String>(consumerProperties),containerProperties);
        container.start();
        try {
            UUID owner=UUID.randomUUID();
            String body=mvc.perform(post("/api/v1/ai/quiz-generations").header("X-User-Id",owner).header("X-Request-ID","flow-106")
                    .contentType("application/json").content("{\"seed\":\"Science\",\"sourceText\":\"Long source text for a generated quiz\"}"))
                    .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
            UUID id=UUID.fromString(mapper.readTree(body).get("id").asText());
            assertThat(operations.get(id,owner).status()).isEqualTo("PENDING");
            mvc.perform(get("/api/v1/ai/quiz-generations/{id}",id).header("X-User-Id",UUID.randomUUID())).andExpect(status().isForbidden());
            publisher.publish();
            await(()->aiJdbc.sql("select count(*) from event_outbox").query(Integer.class).single()==1);
            var aiDelivery=new OutboxPublisher(store,new KafkaEventTransport(kafka),50);
            tx.executeWithoutResult(ignored->aiDelivery.publish());
            await(()->operations.get(id,owner).status().equals("COMPLETED"));
            assertThat(operations.get(id,owner).result()).containsEntry("question","Generated question");
            String original=jdbc.queryForObject("select payload::text from event_outbox where aggregate_id=?",String.class,id.toString());
            kafka.send("ai.quiz.requested",id.toString(),original).get();
            await(()->container.metrics().values().stream().flatMap(metrics->metrics.entrySet().stream())
                    .filter(entry->entry.getKey().name().equals("records-consumed-total"))
                    .mapToDouble(entry->((Number)entry.getValue().metricValue()).doubleValue()).sum()>=2);
            verify(generator,times(1)).quiz(any(),any());
            // Same request arrives after completion: Inbox must suppress another provider call/result.
            await(()->aiJdbc.sql("select count(*) from event_inbox").query(Integer.class).single()==1);
            assertThat(aiJdbc.sql("select count(*) from event_outbox").query(Integer.class).single()).isOne();
            assertThat(aiJdbc.sql("select payload->>'correlationId' from event_outbox").query(String.class).single()).isEqualTo("flow-106");
            doThrow(new GenerationException("AI_TIMEOUT","Provider unavailable")).when(generator).quiz(any(),any());
            var failed=operations.create(owner,"Failure","Source text for failed generation");publisher.publish();
            await(()->aiJdbc.sql("select count(*) from event_outbox").query(Integer.class).single()==2);
            tx.executeWithoutResult(ignored->aiDelivery.publish());
            await(()->operations.get(failed.id(),owner).status().equals("FAILED"));
            try(var dlt=new KafkaConsumer<String,String>(consumerProperties)) {
                dlt.assign(List.of(new org.apache.kafka.common.TopicPartition("ai-platform.dlt",0)));
                dlt.seekToBeginning(dlt.assignment());boolean found=false;long deadline=System.nanoTime()+Duration.ofSeconds(15).toNanos();
                while(!found && System.nanoTime()<deadline)for(var record:dlt.poll(Duration.ofMillis(200))) {
                    if(record.key().equals(failed.id().toString())) { found=true;assertThat(record.headers().lastHeader("x-error-class")).isNotNull(); }
                }
                assertThat(found).isTrue();
            }
        } finally { container.stop(); }
    }
    @Test void outboxFailureRollsBackOperationAcceptance() {
        jdbc.execute("alter table event_outbox add constraint reject_generation check(payload->>'eventType'<>'QuizGenerationRequested') not valid");
        long before=jdbc.queryForObject("select count(*) from quiz_generations",Long.class);
        try { assertThatThrownBy(()->operations.create(UUID.randomUUID(),"Seed","Source text for rollback")).isInstanceOf(RuntimeException.class); }
        finally { jdbc.execute("alter table event_outbox drop constraint reject_generation"); }
        assertThat(jdbc.queryForObject("select count(*) from quiz_generations",Long.class)).isEqualTo(before);
    }
    static void await(BooleanSupplier condition) throws Exception {
        long deadline=System.nanoTime()+Duration.ofSeconds(30).toNanos();
        while(!condition.getAsBoolean() && System.nanoTime()<deadline)Thread.sleep(100);
        assertThat(condition.getAsBoolean()).isTrue();
    }
}
