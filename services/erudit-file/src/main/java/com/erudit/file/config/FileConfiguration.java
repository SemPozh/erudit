package com.erudit.file.config;

import com.erudit.file.application.FileService;
import com.erudit.file.application.port.*;
import com.erudit.file.adapter.out.persistence.JdbcFiles;
import com.erudit.file.adapter.out.storage.MinioStorage;
import com.erudit.file.adapter.out.event.FileEvents;
import com.erudit.integration.event.DomainEventPublisher;
import io.minio.MinioClient;
import java.time.Clock;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration(proxyBeanMethods=false)
public class FileConfiguration {
    @Bean FileMetadataRepository fileMetadataRepository(JdbcClient jdbc) { return new JdbcFiles(jdbc); }
    @Bean(initMethod="initialize") MinioStorage objectStorage(@Value("${erudit.files.endpoint}")String endpoint,
            @Value("${erudit.files.access-key}")String key,@Value("${erudit.files.secret-key}")String secret,
            @Value("${erudit.files.bucket:erudit-files}")String bucket) {
        return new MinioStorage(MinioClient.builder().endpoint(endpoint).credentials(key,secret).build(),bucket);
    }
    @Bean EventPublisher fileEvents(DomainEventPublisher publisher) { return new FileEvents(publisher); }
    @Bean FileService fileService(FileMetadataRepository files,ObjectStorage storage,EventPublisher events,
            PlatformTransactionManager manager,@Value("${erudit.files.max-bytes:20971520}")long limit) {
        var template=new TransactionTemplate(manager);
        UnitOfWork transactions=new UnitOfWork() {
            public <T> T execute(Supplier<T> operation) { return template.execute(status -> operation.get()); }
        };
        return new FileService(files,storage,events,transactions,Clock.systemUTC(),limit);
    }
}
