package com.erudit.integration.event;

import java.time.Duration;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;

public class OutboxPublisher {
    private final OutboxStore outbox; private final EventTransport transport; private final int batchSize;
    public OutboxPublisher(OutboxStore outbox,EventTransport transport,int batchSize){this.outbox=outbox;this.transport=transport;this.batchSize=batchSize;}
    @Scheduled(fixedDelayString="${erudit.events.outbox-delay:500ms}")
    @Transactional
    public void publish() {
        for(var event:outbox.pending(batchSize)) try {
            transport.send(event.topic(),event.aggregateId(),event.body()); outbox.published(event.id());
        } catch(Exception error) { outbox.retry(event.id(),backoff(event.attempts()),error.getMessage()); }
    }
    static Duration backoff(int attempts){return Duration.ofSeconds(Math.min(300,1L<<Math.min(attempts,9)));}
}
