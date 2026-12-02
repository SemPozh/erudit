package com.erudit.file.config;

import com.erudit.file.application.FileService;
import com.erudit.file.application.port.*;
import com.erudit.file.adapter.out.persistence.JdbcFileMetadata;
import com.erudit.file.adapter.out.storage.MinioObjectStorage;
import com.erudit.file.adapter.out.event.OutboxFileEvents;
import com.erudit.integration.event.DomainEventPublisher;
import io.minio.MinioClient;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration(proxyBeanMethods = false)
public class FileConfiguration {
    @Bean FileMetadataRepository fileMetadataRepository(JdbcClient jdbc) { return new JdbcFileMetadata(jdbc); }
    @Bean(initMethod = "initialize") MinioObjectStorage objectStorage(
            @Value("${erudit.files.endpoint}") String endpoint,
            @Value("${erudit.files.access-key}") String access,
            @Value("${erudit.files.secret-key}") String secret,
            @Value("${erudit.files.bucket:erudit-files}") String bucket) {
        var http = new okhttp3.OkHttpClient.Builder().callTimeout(java.time.Duration.ofMinutes(2))
                .readTimeout(java.time.Duration.ofSeconds(60)).writeTimeout(java.time.Duration.ofMinutes(2)).build();
        return new MinioObjectStorage(MinioClient.builder().endpoint(endpoint).credentials(access, secret).httpClient(http).build(), bucket);
    }
    @Bean FileEvents fileEvents(DomainEventPublisher publisher) { return new OutboxFileEvents(publisher); }
    @Bean UnitOfWork unitOfWork(PlatformTransactionManager manager) {
        var template = new TransactionTemplate(manager);
        return new UnitOfWork() {
            public <T> T execute(Supplier<T> action) { return template.execute(status -> action.get()); }
        };
    }
    @Bean FileService fileService(FileMetadataRepository repository, ObjectStorage storage, FileEvents events,
                                 UnitOfWork transactions, @Value("${erudit.files.max-size:52428800}") long maxSize) {
        return new FileService(repository, storage, events, transactions, maxSize);
    }
}
