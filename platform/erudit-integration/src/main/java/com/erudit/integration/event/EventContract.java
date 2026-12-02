package com.erudit.integration.event;

import java.util.Map;
import java.util.Set;

/** Consumer-side allowlist that rejects unknown types and unsupported schema versions explicitly. */
public final class EventContract {
    private final Map<String, Set<Integer>> supported;
    public EventContract(Map<String, Set<Integer>> supported){this.supported=Map.copyOf(supported);}
    public EventEnvelope requireSupported(EventEnvelope event){
        var versions=supported.get(event.eventType());
        if(versions==null)throw new UnsupportedEventException("Unknown event type: "+event.eventType());
        if(!versions.contains(event.eventVersion()))throw new UnsupportedEventException("Unsupported "+event.eventType()+" version: "+event.eventVersion());
        return event;
    }
    public static final class UnsupportedEventException extends RuntimeException { public UnsupportedEventException(String message){super(message);} }
}
