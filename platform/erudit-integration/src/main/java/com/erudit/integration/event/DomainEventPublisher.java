package com.erudit.integration.event;

import java.util.Map;
import java.util.UUID;

public interface DomainEventPublisher {
    UUID publish(String topic, String aggregateId, String eventType, int version,
                 UUID actorId, Map<String, Object> payload);
}
