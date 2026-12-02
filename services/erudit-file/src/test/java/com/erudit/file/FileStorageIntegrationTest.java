package com.erudit.file;

import com.erudit.file.application.*;
import com.erudit.file.application.port.FileEvents;
import com.erudit.file.application.port.FileMetadataRepository;
import com.erudit.file.domain.FileMetadata.State;
import com.erudit.integration.event.*;
import java.time.*;
import java.util.*;
import org.apache.kafka.clients.consumer.*;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.images.builder.ImageFromDockerfile;
import tools.jackson.databind.ObjectMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers @AutoConfigureMockMvc
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={"spring.config.name=isolated-test", "spring.cloud.config.enabled=false",
        "eureka.client.enabled=false", "erudit.events.enabled=true", "erudit.events.outbox-delay=1h"})
class FileStorageIntegrationTest {
    @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");
    @Container static final GenericContainer<?> MINIO = new GenericContainer<>(
            new ImageFromDockerfile("erudit-minio-source:2025-10-15", false)
                    .withFileFromPath("Dockerfile", java.nio.file.Path.of("../../docker/minio/Dockerfile")))
            .withEnv("MINIO_ROOT_USER","test-access").withEnv("MINIO_ROOT_PASSWORD","test-secret-password")
            .withCommand("server", "/data").withExposedPorts(9000).waitingFor(Wait.forHttp("/minio/health/ready").forPort(9000));
    @Container static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse("apache/kafka-native:4.1.1"));
    @DynamicPropertySource static void configure(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
        properties.add("erudit.files.endpoint", () -> "http://" + MINIO.getHost() + ":" + MINIO.getMappedPort(9000));
        properties.add("erudit.files.access-key", () -> "test-access");
        properties.add("erudit.files.secret-key", () -> "test-secret-password");
        properties.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        properties.add("spring.kafka.producer.key-serializer", () -> "org.apache.kafka.common.serialization.StringSerializer");
        properties.add("spring.kafka.producer.value-serializer", () -> "org.apache.kafka.common.serialization.StringSerializer");
    }
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired FileService files;
    @Autowired FileMetadataRepository repository;
    @Autowired ObjectMapper mapper;
    @Autowired OutboxPublisher publisher;
    @org.springframework.beans.factory.annotation.Value("${local.server.port}") int servicePort;
    @MockitoSpyBean FileEvents events;
    final UUID owner = UUID.randomUUID();
    static final byte[] PDF = "%PDF-1.7\nreal storage".getBytes(java.nio.charset.StandardCharsets.UTF_8);
    @BeforeEach void clean() { jdbc.execute("TRUNCATE files,event_outbox,event_inbox"); }
    MockMultipartFile pdf() { return new MockMultipartFile("file","../../file.pdf","application/pdf",PDF); }
    UUID upload() throws Exception {
        String body = mvc.perform(multipart("/api/v1/files").file(pdf()).header("X-User-Id",owner))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.name").value("file.pdf"))
                .andExpect(jsonPath("$.sha256").isNotEmpty()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(mapper.readTree(body).path("id").asString());
    }
    @Test void httpUploadReplayStreamingDownloadOwnershipAndIdempotentDelete() throws Exception {
        UUID id = UUID.randomUUID();
        for (int i = 0; i < 2; i++) mvc.perform(multipart("/api/v1/files").file(pdf())
                .header("X-User-Id",owner).header("Idempotency-Key",id)).andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM files",Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM event_outbox",Integer.class)).isEqualTo(1);
        mvc.perform(get("/api/v1/files/{id}",id).header("X-User-Id",owner))
                .andExpect(status().isOk()).andExpect(content().bytes(PDF)).andExpect(header().string("X-Content-Type-Options","nosniff"));
        mvc.perform(get("/api/v1/files/{id}/metadata",id).header("X-User-Id",owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.downloadUrl").value("/api/v1/files/"+id));
        mvc.perform(delete("/api/v1/files/{id}",id).header("X-User-Id",UUID.randomUUID())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/files/{id}",id).header("X-User-Id",UUID.randomUUID())).andExpect(status().isForbidden());
        for (int i = 0; i < 2; i++) mvc.perform(delete("/api/v1/files/{id}",id).header("X-User-Id",owner)).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/files/{id}",id).header("X-User-Id",owner)).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM event_outbox",Integer.class)).isEqualTo(2);
    }
    @Test void validationErrorsDoNotCreateObjectsAndUnknownFilesReturn404() throws Exception {
        mvc.perform(multipart("/api/v1/files").file(new MockMultipartFile("file","bad.png","image/png",PDF))
                .header("X-User-Id",owner)).andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/v1/files").file(pdf())).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/files/{id}/metadata",UUID.randomUUID()).header("X-User-Id",owner)).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM files",Integer.class)).isZero();
    }
    @Test void eventFailureRollsBackMetadataTransitionAndReconciliationRemovesOrphan() throws Exception {
        doThrow(new IllegalStateException("outbox unavailable")).when(events).stored(any());
        UUID id = UUID.randomUUID();
        assertThatThrownBy(() -> files.upload(owner,id,"file.pdf","application/pdf",new java.io.ByteArrayInputStream(PDF)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(repository.find(id).orElseThrow().state()).isEqualTo(State.STAGING);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM event_outbox",Integer.class)).isZero();
        files.reconcile(Instant.now().plusSeconds(1));
        assertThat(repository.find(id).orElseThrow().state()).isEqualTo(State.DELETED);
    }
    @Test void committedLifecycleEventsTravelThroughKafkaWithStableAggregateKey() throws Exception {
        UUID id = upload(); files.delete(id,owner); publisher.publish();
        var config = new Properties();
        config.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG,KAFKA.getBootstrapServers());
        config.put(ConsumerConfig.GROUP_ID_CONFIG,"file-test-"+UUID.randomUUID());
        config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG,"earliest");
        config.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG,StringDeserializer.class);
        config.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG,StringDeserializer.class);
        var types = new ArrayList<String>();
        try (var consumer = new KafkaConsumer<String,String>(config)) {
            consumer.subscribe(List.of("file.events"));
            Instant deadline = Instant.now().plusSeconds(30);
            while (types.size() < 2 && Instant.now().isBefore(deadline)) {
                for (var record : consumer.poll(Duration.ofSeconds(1))) if (record.key().equals(id.toString())) {
                    var envelope = mapper.readTree(record.value());
                    types.add(envelope.path("eventType").asString());
                    assertThat(envelope.path("actorId").asString()).isEqualTo(owner.toString());
                    assertThat(record.value()).doesNotContain("%PDF", "file.pdf");
                }
            }
        }
        assertThat(types).containsExactly("FileStored","FileDeleted");
    }

    @Test void gatewayAuthenticatesAndStreamsAgainstRealPostgresMinioAndKafka() throws Exception {
        int port;
        try (var socket = new java.net.ServerSocket(0)) { port = socket.getLocalPort(); }
        var gateway = new ProcessBuilder(java.nio.file.Path.of(System.getProperty("java.home"),"bin","java").toString(),
                "-Xmx192m", "-jar", "../../infrastructure/erudit-gateway/build/libs/erudit-gateway.jar",
                "--server.port="+port, "--spring.config.name=isolated-test", "--spring.cloud.config.enabled=false",
                "--eureka.client.enabled=false", "--spring.cloud.loadbalancer.cache.enabled=false",
                "--spring.cloud.discovery.client.simple.instances.erudit-file[0].uri=http://127.0.0.1:"+servicePort,
                "--erudit.jwt.secret=local-erudit-jwt-secret-at-least-32-bytes", "--erudit.jwt.issuer=erudit-user")
                .redirectErrorStream(true).redirectOutput(java.nio.file.Path.of("build/gateway-e2e.log").toFile()).start();
        var client = java.net.http.HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        String base = "http://127.0.0.1:"+port;
        try {
            boolean ready = false;
            Instant deadline = Instant.now().plusSeconds(90);
            while (gateway.isAlive() && Instant.now().isBefore(deadline)) {
                try {
                    ready = client.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(base+"/actuator/health"))
                            .timeout(Duration.ofSeconds(2)).build(),java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode() == 200;
                    if (ready) break;
                } catch (java.io.IOException ignored) { /* Waiting for the isolated Gateway startup. */ }
                Thread.sleep(200);
            }
            assertThat(ready).as("Gateway startup; see build/gateway-e2e.log").isTrue();
            var boundary = "erudit-test-boundary";
            byte[] multipart = ("--"+boundary+"\r\nContent-Disposition: form-data; name=\"file\"; filename=\"test.pdf\"\r\n"
                    +"Content-Type: application/pdf\r\n\r\n"+new String(PDF,java.nio.charset.StandardCharsets.UTF_8)+"\r\n--"+boundary+"--\r\n")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
            var upload = client.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(base+"/api/v1/files"))
                    .header("Authorization","Bearer "+token(owner)).header("X-User-Id",UUID.randomUUID().toString())
                    .header("Content-Type","multipart/form-data; boundary="+boundary)
                    .POST(java.net.http.HttpRequest.BodyPublishers.ofByteArray(multipart)).build(),java.net.http.HttpResponse.BodyHandlers.ofString());
            assertThat(upload.statusCode()).as(upload.body()).isEqualTo(201);
            var document = mapper.readTree(upload.body());
            assertThat(document.path("ownerId").asString()).isEqualTo(owner.toString());
            String path = document.path("downloadUrl").asString();
            var download = client.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(base+path))
                    .header("Authorization","Bearer "+token(owner)).build(),java.net.http.HttpResponse.BodyHandlers.ofByteArray());
            assertThat(download.statusCode()).isEqualTo(200); assertThat(download.body()).isEqualTo(PDF);
            for (UUID actor : List.of(UUID.randomUUID(),owner)) {
                var deleted = client.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(base+path))
                        .header("Authorization","Bearer "+token(actor)).DELETE().build(),java.net.http.HttpResponse.BodyHandlers.ofString());
                assertThat(deleted.statusCode()).isEqualTo(actor.equals(owner)?204:403);
            }
            var denied = client.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(base+path)).build(),java.net.http.HttpResponse.BodyHandlers.discarding());
            assertThat(denied.statusCode()).isEqualTo(401);
        } finally {
            gateway.destroy(); if (!gateway.waitFor(10,java.util.concurrent.TimeUnit.SECONDS)) gateway.destroyForcibly();
        }
    }
    private static String token(UUID actor) throws Exception {
        var encoder = Base64.getUrlEncoder().withoutPadding();
        var utf8 = java.nio.charset.StandardCharsets.UTF_8;
        String header = encoder.encodeToString("{\"alg\":\"HS256\"}".getBytes(utf8));
        String claims = encoder.encodeToString(("{\"sub\":\""+actor+"\",\"iss\":\"erudit-user\",\"roles\":[\"AUTHOR\"],\"exp\":"
                +Instant.now().plusSeconds(300).getEpochSecond()+"}").getBytes(utf8));
        var mac = javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec("local-erudit-jwt-secret-at-least-32-bytes".getBytes(utf8),"HmacSHA256"));
        String body = header+"."+claims;
        return body+"."+encoder.encodeToString(mac.doFinal(body.getBytes(utf8)));
    }
}
