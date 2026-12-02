package com.erudit.integration.adapter.out.kafka;

import com.erudit.integration.event.EventTransport;
import org.springframework.kafka.core.KafkaTemplate;

public final class KafkaEventTransport implements EventTransport {
    private final KafkaTemplate<String,String> kafka;
    public KafkaEventTransport(KafkaTemplate<String,String> kafka){this.kafka=kafka;}
    public void send(String topic,String key,String body)throws Exception{kafka.send(topic,key,body).get();}
}
