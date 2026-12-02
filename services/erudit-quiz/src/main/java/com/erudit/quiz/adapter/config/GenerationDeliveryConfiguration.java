package com.erudit.quiz.adapter.config;
import org.springframework.context.annotation.*;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.*;
import org.springframework.util.backoff.FixedBackOff;

@Configuration(proxyBeanMethods=false)
public class GenerationDeliveryConfiguration {
    @Bean DefaultErrorHandler generationResultErrors(KafkaTemplate<String,String> kafka) {
        return new DefaultErrorHandler(new DeadLetterPublishingRecoverer(kafka,
                (record,error)->new org.apache.kafka.common.TopicPartition("quiz.dlt",record.partition())),new FixedBackOff(1000,3));
    }
}
