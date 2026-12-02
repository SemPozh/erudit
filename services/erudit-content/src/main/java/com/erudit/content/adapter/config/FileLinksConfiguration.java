package com.erudit.content.adapter.config;

import com.erudit.content.application.ContentFiles;
import org.springframework.context.annotation.*;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.*;
import org.springframework.util.backoff.FixedBackOff;

@Configuration(proxyBeanMethods=false)
public class FileLinksConfiguration {
    @Bean ContentFiles contentFiles(ContentFiles.MetadataQuery query,ContentFiles.Links links) { return new ContentFiles(query,links); }
    @Bean DefaultErrorHandler fileEventErrors(KafkaTemplate<String,String> kafka) {
        return new DefaultErrorHandler(new DeadLetterPublishingRecoverer(kafka,
                (record,error)->new org.apache.kafka.common.TopicPartition("content.dlt",record.partition())),new FixedBackOff(1000,3));
    }
}
