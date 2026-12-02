package com.erudit.integration.event;

import java.time.Instant;
import java.util.UUID;

public record OutboxEvent(UUID id, String topic, String aggregateId, String body,
                          int attempts, Instant availableAt) { }
