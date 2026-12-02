package com.erudit.file;

import com.erudit.file.application.FileService;
import com.erudit.file.application.port.ObjectStorage;
import com.erudit.integration.event.OutboxPublisher;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.assertj.core.api.Assertions.*;

@Testcontainers
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={
        "spring.application.name=erudit-file",
        "spring.config.name=isolated-test", "spring.cloud.config.enabled=false", "eureka.client.enabled=false",
        "spring.main.web-application-type=servlet", "spring.cloud.gateway.server.webflux.enabled=false",
        "spring.autoconfigure.exclude=org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration,org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration,org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration,org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration,org.springframework.boot.security.autoconfigure.actuate.web.servlet.ManagementWebSecurityAutoConfiguration",
        "erudit.events.enabled=true", "erudit.events.outbox-delay=PT1H", "erudit.files.recovery-interval=PT1H",
        "spring.servlet.multipart.max-file-size=20MB", "spring.servlet.multipart.max-request-size=21MB",
        "spring.servlet.multipart.file-size-threshold=0", "erudit.files.bucket=integration-files"})
class FileIntegrationTest {
    static final String SECRET="local-erudit-jwt-secret-at-least-32-bytes";
    @Container static final PostgreSQLContainer PG=new PostgreSQLContainer("postgres:17-alpine");
    @Container static final PostgreSQLContainer CONTENT_PG=new PostgreSQLContainer("postgres:17-alpine");
    @Container static final GenericContainer<?> MINIO=new GenericContainer<>(new org.testcontainers.images.builder.ImageFromDockerfile()
            .withFileFromPath("Dockerfile",java.nio.file.Path.of("../../docker/minio/Dockerfile")))
            .withEnv("MINIO_ROOT_USER","integration-user").withEnv("MINIO_ROOT_PASSWORD","integration-secret")
            .withCommand("server", "/data").withExposedPorts(9000)
            .waitingFor(Wait.forHttp("/minio/health/live").forPort(9000));
    @Container static final KafkaContainer KAFKA=new KafkaContainer("apache/kafka-native:4.1.1");
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url",PG::getJdbcUrl); r.add("spring.datasource.username",PG::getUsername);
        r.add("spring.datasource.password",PG::getPassword); r.add("spring.kafka.bootstrap-servers",KAFKA::getBootstrapServers);
        r.add("erudit.files.endpoint",()->"http://"+MINIO.getHost()+":"+MINIO.getMappedPort(9000));
        r.add("erudit.files.access-key",()->"integration-user"); r.add("erudit.files.secret-key",()->"integration-secret");
    }
    @Value("${local.server.port}") int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired FileService files;
    @Autowired ObjectStorage storage;
    @Autowired OutboxPublisher publisher;
    final HttpClient http=HttpClient.newHttpClient();

    @Test void streamsThroughAuthenticatedGatewayAndPublishesCommittedEvents() throws Exception {
        try(ConfigurableApplicationContext gateway=new SpringApplicationBuilder(com.erudit.gateway.ServiceApplication.class)
                .web(WebApplicationType.REACTIVE).run("--server.port=0", "--spring.config.name=isolated-test",
                        "--spring.cloud.config.enabled=false", "--eureka.client.enabled=false",
                        "--spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration",
                        "--spring.cloud.gateway.server.webflux.enabled=true", "--spring.main.web-application-type=reactive",
                        "--spring.cloud.discovery.client.simple.instances.erudit-file[0].uri=http://localhost:"+port,
                        "--erudit.jwt.secret="+SECRET, "--erudit.jwt.issuer=erudit-user")) {
            String base="http://localhost:"+gateway.getEnvironment().getProperty("local.server.port")+"/api/v1/files";
            UUID owner=UUID.randomUUID(); String token=token(owner);
            assertThat(send(HttpRequest.newBuilder(URI.create(base+"/"+UUID.randomUUID())).GET()).statusCode()).isEqualTo(401);
            byte[] data="streamed file content".getBytes(StandardCharsets.UTF_8);
            var uploaded=upload(base,token,"text/plain",data);
            assertThat(uploaded.statusCode()).as(new String(uploaded.body(),StandardCharsets.UTF_8)).isEqualTo(201);
            String location=uploaded.headers().firstValue("location").orElseThrow();
            String id=location.substring(location.lastIndexOf('/')+1);
            assertThat(new String(uploaded.body(),StandardCharsets.UTF_8)).contains(owner.toString(),"sha256","downloadUrl");
            var downloaded=send(auth(base+"/"+id,token).GET());
            assertThat(downloaded.statusCode()).isEqualTo(200); assertThat(downloaded.body()).isEqualTo(data);
            assertThat(downloaded.headers().firstValue("x-content-type-options")).hasValue("nosniff");
            assertThat(send(auth(base+"/"+id+"/metadata",token).GET()).statusCode()).isEqualTo(200);
            String stranger=token(UUID.randomUUID());
            assertThat(send(auth(base+"/"+id,stranger).DELETE()).statusCode()).isEqualTo(403);
            assertThat(send(auth(base+"/"+id,stranger).GET()).statusCode()).isEqualTo(403);
            assertThat(upload(base,token,"application/x-executable",data).statusCode()).isEqualTo(400);
            assertThat(upload(base,token,"text/plain",new byte[0]).statusCode()).isEqualTo(400);
            assertThat(upload(base,token,"text/plain",new byte[20*1024*1024+1]).statusCode()).isEqualTo(413);
            assertThat(send(auth(base+"/"+id,token).DELETE()).statusCode()).isEqualTo(204);
            assertThat(send(auth(base+"/"+id,token).DELETE()).statusCode()).isEqualTo(204);
            assertThat(send(auth(base+"/"+id,token).GET()).statusCode()).isEqualTo(404);
            assertThat(jdbc.queryForObject("select state from files where id=?",String.class,UUID.fromString(id))).isEqualTo("DELETED");
            assertThat(jdbc.queryForObject("select count(*) from event_outbox where aggregate_id=?",Integer.class,id)).isEqualTo(2);
            publisher.publish(); publisher.publish(); publisher.publish();
            var config=new HashMap<String,Object>(); config.put("bootstrap.servers",KAFKA.getBootstrapServers());
            config.put("group.id",UUID.randomUUID().toString()); config.put("auto.offset.reset","earliest");
            config.put("key.deserializer",StringDeserializer.class); config.put("value.deserializer",StringDeserializer.class);
            try(var consumer=new KafkaConsumer<String,String>(config)) {
                consumer.subscribe(List.of("file.events")); var events=new ArrayList<String>();
                long deadline=System.nanoTime()+Duration.ofSeconds(30).toNanos();
                while(events.size()<2 && System.nanoTime()<deadline) consumer.poll(Duration.ofMillis(500)).forEach(record->{
                    if(record.key().equals(id))events.add(record.value());
                });
                assertThat(events).hasSize(2); assertThat(String.join("",events)).contains("FileStored","FileDeleted");
                assertThat(jdbc.queryForObject("select count(*) from event_outbox where published_at is not null and aggregate_id=?",Integer.class,id)).isEqualTo(2);
            }
        }
    }

    @Test void contentAttachmentFollowsFileDeletionThroughKafkaAndGateway() throws Exception {
        String servletExclusions="org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration,org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration,org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration,org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration,org.springframework.boot.security.autoconfigure.actuate.web.servlet.ManagementWebSecurityAutoConfiguration";
        try(var content=new SpringApplicationBuilder(com.erudit.content.ServiceApplication.class).web(WebApplicationType.SERVLET).run(
                "--server.port=0","--spring.config.name=isolated-test","--spring.cloud.config.enabled=false","--eureka.client.enabled=false",
                "--spring.autoconfigure.exclude="+servletExclusions,"--spring.main.web-application-type=servlet",
                "--spring.cloud.gateway.server.webflux.enabled=false","--spring.datasource.url="+CONTENT_PG.getJdbcUrl(),
                "--spring.datasource.username="+CONTENT_PG.getUsername(),"--spring.datasource.password="+CONTENT_PG.getPassword(),
                "--spring.flyway.locations=filesystem:../erudit-content/src/main/resources/db/migration",
                "--erudit.events.enabled=true","--erudit.files.consumer.enabled=true","--erudit.events.outbox-delay=PT1H",
                "--spring.kafka.bootstrap-servers="+KAFKA.getBootstrapServers(),"--spring.kafka.consumer.auto-offset-reset=earliest",
                "--spring.kafka.consumer.key-deserializer=org.apache.kafka.common.serialization.StringDeserializer",
                "--spring.kafka.consumer.value-deserializer=org.apache.kafka.common.serialization.StringDeserializer",
                "--spring.cloud.openfeign.client.config.contentFiles.url=http://localhost:"+port);
            var gateway=new SpringApplicationBuilder(com.erudit.gateway.ServiceApplication.class).web(WebApplicationType.REACTIVE).run(
                "--server.port=0","--spring.config.name=isolated-test","--spring.cloud.config.enabled=false","--eureka.client.enabled=false",
                "--spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration",
                "--spring.cloud.gateway.server.webflux.enabled=true","--spring.main.web-application-type=reactive",
                "--spring.cloud.discovery.client.simple.instances.erudit-file[0].uri=http://localhost:"+port,
                "--spring.cloud.discovery.client.simple.instances.erudit-content[0].uri=http://localhost:"+content.getEnvironment().getProperty("local.server.port"),
                "--erudit.jwt.secret="+SECRET,"--erudit.jwt.issuer=erudit-user")) {
            String base="http://localhost:"+gateway.getEnvironment().getProperty("local.server.port");
            UUID owner=UUID.randomUUID(); String token=token(owner,"AUTHOR");
            byte[] data="Content attachment".getBytes(StandardCharsets.UTF_8);
            var upload=upload(base+"/api/v1/files",token,"text/plain",data); assertThat(upload.statusCode()).isEqualTo(201);
            String location=upload.headers().firstValue("location").orElseThrow(),id=location.substring(location.lastIndexOf('/')+1);
            String draft="{\"categoryId\":\"10000000-0000-0000-0000-000000000001\",\"type\":\"ARTICLE\",\"title\":\"Attachment\",\"description\":\"Description\",\"body\":\"Source fact.\",\"difficulty\":\"BEGINNER\",\"estimatedMinutes\":1,\"premiumLocked\":false,\"tags\":[],\"fileId\":\""+id+"\"}";
            var created=send(auth(base+"/api/v1/content",token).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(draft)));
            assertThat(created.statusCode()).as(new String(created.body(),StandardCharsets.UTF_8)).isEqualTo(201);
            var mapper=new tools.jackson.databind.ObjectMapper(); var doc=mapper.readTree(created.body()).get("data");
            UUID contentId=UUID.fromString(doc.get("id").asText());
            assertThat(send(auth(base+doc.get("downloadUrl").asText(),token).GET()).body()).isEqualTo(data);
            assertThat(send(auth(base+"/api/v1/content",token(UUID.randomUUID(),"AUTHOR")).header("Content-Type","application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(draft))).statusCode()).isEqualTo(403);
            content.getBean(com.erudit.content.service.ContentWorkflowService.class).moderate(contentId,"PUBLISHED",owner,null);
            assertThat(send(auth(base+"/api/v1/content/"+contentId,token).GET()).statusCode()).isEqualTo(200);
            assertThat(send(auth(base+location,token).DELETE()).statusCode()).isEqualTo(204); publisher.publish(); publisher.publish(); publisher.publish();
            long deadline=System.nanoTime()+Duration.ofSeconds(30).toNanos();
            var items=content.getBean(com.erudit.content.service.ContentItemService.class);
            while(items.get(contentId).fileId()!=null && System.nanoTime()<deadline) Thread.sleep(100);
            assertThat(items.get(contentId).fileId()).isNull();
            var finalDoc=mapper.readTree(send(auth(base+"/api/v1/content/"+contentId,token).GET()).body()).get("data");
            assertThat(finalDoc.get("downloadUrl").isNull()).isTrue();
            assertThat(send(auth(base+"/api/v1/content",token).header("Content-Type","application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(draft))).statusCode()).isEqualTo(400);
        }
    }

    @Test void recoversAbandonedUploadsUsingRealDatabaseAndObjectStore() throws Exception {
        UUID id=UUID.randomUUID(), owner=UUID.randomUUID();
        jdbc.update("insert into files values(?,?,?, ?,1,null,'PENDING',now()-interval '1 hour',now()-interval '1 hour')",
                id,owner,"abandoned.txt","text/plain");
        storage.put(id,new java.io.ByteArrayInputStream(new byte[]{1}),1,"text/plain");
        files.recover();
        assertThat(jdbc.queryForObject("select state from files where id=?",String.class,id)).isEqualTo("DELETED");
        assertThatThrownBy(()->storage.open(id)).isInstanceOf(com.erudit.file.application.FileFailure.class);
    }
    @Test void rollsBackReadyMetadataWhenOutboxInsertFails() {
        UUID owner=UUID.randomUUID();
        jdbc.execute("alter table event_outbox add constraint reject_test_event check(payload->>'eventType'<>'FileStored') not valid");
        try {
            assertThatThrownBy(()->files.upload(owner,"rollback.txt","text/plain",1,
                    new java.io.ByteArrayInputStream(new byte[]{1}))).isInstanceOf(com.erudit.file.application.FileFailure.class);
            UUID id=jdbc.queryForObject("select id from files where owner_id=?",UUID.class,owner);
            assertThat(jdbc.queryForObject("select state from files where id=?",String.class,id)).isEqualTo("DELETED");
            assertThat(jdbc.queryForObject("select count(*) from event_outbox where aggregate_id=?",Integer.class,id.toString())).isZero();
            assertThatThrownBy(()->storage.open(id)).isInstanceOf(com.erudit.file.application.FileFailure.class);
        } finally { jdbc.execute("alter table event_outbox drop constraint reject_test_event"); }
    }
    HttpResponse<byte[]> upload(String base,String token,String type,byte[] data) throws Exception {
        byte[] prefix=("--boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"sample.txt\"\r\nContent-Type: "+type+"\r\n\r\n").getBytes(StandardCharsets.UTF_8);
        return send(auth(base,token).header("Content-Type","multipart/form-data; boundary=boundary")
                .POST(HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofByteArray(prefix),
                        HttpRequest.BodyPublishers.ofByteArray(data),HttpRequest.BodyPublishers.ofString("\r\n--boundary--\r\n"))));
    }
    HttpRequest.Builder auth(String url,String token) { return HttpRequest.newBuilder(URI.create(url)).header("Authorization","Bearer "+token)
            .header("X-User-Id",UUID.randomUUID().toString()); }
    HttpResponse<byte[]> send(HttpRequest.Builder request) throws Exception { return http.send(request.timeout(Duration.ofSeconds(30)).build(),HttpResponse.BodyHandlers.ofByteArray()); }
    String token(UUID owner) throws Exception {
        return token(owner,"LEARNER");
    }
    String token(UUID owner,String role) throws Exception {
        var encoder=Base64.getUrlEncoder().withoutPadding();
        String header=encoder.encodeToString("{\"alg\":\"HS256\"}".getBytes(StandardCharsets.UTF_8));
        String claims=encoder.encodeToString(("{\"sub\":\""+owner+"\",\"iss\":\"erudit-user\",\"roles\":[\""+role+"\"],\"exp\":"+(Instant.now().getEpochSecond()+3600)+"}").getBytes(StandardCharsets.UTF_8));
        Mac mac=Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
        return header+"."+claims+"."+encoder.encodeToString(mac.doFinal((header+"."+claims).getBytes(StandardCharsets.UTF_8)));
    }
}
