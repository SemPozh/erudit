package com.erudit.integration.event;

import com.erudit.integration.RequestContext;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public final class JdbcDomainEventPublisher implements DomainEventPublisher {
    private final String producer; private final OutboxStore outbox; private final EventJson json;
    public JdbcDomainEventPublisher(String producer,OutboxStore outbox,EventJson json){this.producer=producer;this.outbox=outbox;this.json=json;}
    public UUID publish(String topic,String aggregateId,String type,int version,UUID actor,Map<String,Object> payload){
        UUID id=UUID.randomUUID();
        String correlation=RequestContext.requestId();
        if(correlation==null)correlation=org.slf4j.MDC.get("requestId");
        var envelope=new EventEnvelope(id,type,version,Instant.now(),producer,correlation,actor,payload);
        outbox.append(id,topic,aggregateId,json.write(envelope)); return id;
    }
}
