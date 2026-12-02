package com.erudit.integration.adapter.config;

import com.erudit.integration.adapter.out.kafka.KafkaEventTransport;
import com.erudit.integration.event.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@AutoConfiguration @EnableScheduling
@ConditionalOnProperty(prefix="erudit.events",name="enabled",havingValue="true")
public class EventAutoConfiguration {
    @Bean OutboxStore outboxStore(JdbcClient jdbc){return new JdbcOutboxStore(jdbc);}
    @Bean DomainEventPublisher domainEventPublisher(OutboxStore outbox,ObjectMapper mapper,
            @Value("${spring.application.name:erudit-service}")String producer){return new JdbcDomainEventPublisher(producer,outbox,new EventJson(mapper));}
    @Bean EventTransport eventTransport(KafkaTemplate<String,String> kafka){return new KafkaEventTransport(kafka);}
    @Bean OutboxPublisher outboxPublisher(OutboxStore outbox,EventTransport transport,
            @Value("${erudit.events.batch-size:50}")int batch){return new OutboxPublisher(outbox,transport,batch);}
    @Bean Inbox inbox(JdbcClient jdbc,PlatformTransactionManager manager){return new Inbox(jdbc,new TransactionTemplate(manager));}
}
