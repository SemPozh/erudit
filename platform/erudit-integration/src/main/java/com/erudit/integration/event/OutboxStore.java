package com.erudit.integration.event;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

public interface OutboxStore {
    void append(UUID id, String topic, String aggregateId, String body);
    List<OutboxEvent> pending(int limit);
    void published(UUID id);
    void retry(UUID id, Duration delay, String error);
}
