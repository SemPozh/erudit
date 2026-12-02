package com.erudit.integration.event;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Stable technical envelope; payload remains owned by the producing service. */
public record EventEnvelope(UUID eventId, String eventType, int eventVersion, Instant occurredAt,
                            String producer, String correlationId, UUID actorId, Map<String, Object> payload) {
    public EventEnvelope {
        if (eventId == null || occurredAt == null || blank(eventType) || blank(producer) || eventVersion < 1)
            throw new IllegalArgumentException("Invalid event envelope");
        payload = payload == null ? Map.of() : Map.copyOf(payload);
    }
    private static boolean blank(String value) { return value == null || value.isBlank(); }
}
