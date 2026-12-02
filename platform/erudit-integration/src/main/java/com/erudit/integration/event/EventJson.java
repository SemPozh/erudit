package com.erudit.integration.event;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

public final class EventJson {
    private final ObjectMapper mapper;
    public EventJson(ObjectMapper mapper) { this.mapper = mapper; }
    public String write(EventEnvelope event) {
        try { return mapper.writeValueAsString(event); }
        catch (JacksonException error) { throw new IllegalArgumentException("Event cannot be serialized", error); }
    }
    public EventEnvelope read(String json) {
        try { return mapper.readValue(json, EventEnvelope.class); }
        catch (JacksonException error) { throw new IllegalArgumentException("Unsupported event JSON", error); }
    }
}
