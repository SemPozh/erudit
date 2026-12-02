package com.erudit.integration.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Map;
import java.util.Properties;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@Testcontainers
class KafkaRoundTripTestcontainersTest {
    @Container static final KafkaContainer KAFKA=new KafkaContainer(DockerImageName.parse("apache/kafka-native:4.1.1"));
    @Test void publishesAndConsumesByAggregateKey() throws Exception {
        var producer=new DefaultKafkaProducerFactory<String,String>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG,KAFKA.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG,StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG,StringSerializer.class,
                ProducerConfig.ACKS_CONFIG,"all",ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG,true));
        var template=new KafkaTemplate<>(producer);template.send("sdk.events","aggregate-1","payload").get();
        var properties=new Properties();properties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG,KAFKA.getBootstrapServers());
        properties.put(ConsumerConfig.GROUP_ID_CONFIG,"sdk-test");properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG,"earliest");
        properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG,StringDeserializer.class);properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG,StringDeserializer.class);
        try(var consumer=new KafkaConsumer<String,String>(properties)){
            consumer.subscribe(java.util.List.of("sdk.events"));var records=consumer.poll(Duration.ofSeconds(10));
            assertThat(records).anySatisfy(record->{assertThat(record.key()).isEqualTo("aggregate-1");assertThat(record.value()).isEqualTo("payload");});
        } finally {template.destroy();producer.destroy();}
    }
    @Test void pausedBrokerFailsBoundedlyAndDeliveryRecoversAfterResume() throws Exception {
        var config=new java.util.HashMap<String,Object>();
        config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG,KAFKA.getBootstrapServers());
        config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG,StringSerializer.class);
        config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG,StringSerializer.class);
        config.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG,1500);
        config.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG,500);
        config.put(ProducerConfig.MAX_BLOCK_MS_CONFIG,1500);
        var producer=new DefaultKafkaProducerFactory<String,String>(config);var template=new KafkaTemplate<>(producer);
        try {
            template.send("sdk.outage","owner","before").get();
            KAFKA.getDockerClient().pauseContainerCmd(KAFKA.getContainerId()).exec();
            try { assertThatThrownBy(()->template.send("sdk.outage","owner","during").get(5,java.util.concurrent.TimeUnit.SECONDS))
                    .isInstanceOf(Exception.class); }
            finally { KAFKA.getDockerClient().unpauseContainerCmd(KAFKA.getContainerId()).exec(); }
            assertThat(template.send("sdk.outage","owner","after").get(10,java.util.concurrent.TimeUnit.SECONDS).getRecordMetadata().topic()).isEqualTo("sdk.outage");
        } finally { template.destroy();producer.destroy(); }
    }
}
