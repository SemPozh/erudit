package com.erudit.integration.event;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class EventSdkTest {
    @Test void envelopeRoundTripsAndRejectsInvalidMetadata() {
        var json=new EventJson(JsonMapper.builder().findAndAddModules().build());
        var event=new EventEnvelope(UUID.randomUUID(),"UserCreated",1,Instant.now(),"erudit-user","request-1",null,Map.of("userId","1"));
        assertThat(json.read(json.write(event))).isEqualTo(event);
        assertThatThrownBy(()->new EventEnvelope(null,"",0,null,"",null,null,null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->json.read("not-json")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void publisherMarksSuccessAndSchedulesBoundedRetry() throws Exception {
        OutboxStore store=mock(OutboxStore.class); EventTransport transport=mock(EventTransport.class);
        UUID ok=UUID.randomUUID(),bad=UUID.randomUUID();
        when(store.pending(10)).thenReturn(List.of(new OutboxEvent(ok,"user.events","u1","{}",0,Instant.now()),new OutboxEvent(bad,"user.events","u2","{}",20,Instant.now())));
        doThrow(new IllegalStateException("offline")).when(transport).send("user.events","u2","{}");
        new OutboxPublisher(store,transport,10).publish();
        verify(store).published(ok);verify(store).retry(eq(bad),eq(java.time.Duration.ofSeconds(300)),contains("offline"));
    }
    @Test void contractRejectsUnknownTypeAndVersion(){
        var contract=new EventContract(Map.of("UserCreated",java.util.Set.of(1)));
        var known=new EventEnvelope(UUID.randomUUID(),"UserCreated",1,Instant.now(),"user",null,null,Map.of());
        assertThat(contract.requireSupported(known)).isSameAs(known);
        assertThatThrownBy(()->contract.requireSupported(new EventEnvelope(UUID.randomUUID(),"Other",1,Instant.now(),"user",null,null,Map.of()))).isInstanceOf(EventContract.UnsupportedEventException.class);
        assertThatThrownBy(()->contract.requireSupported(new EventEnvelope(UUID.randomUUID(),"UserCreated",2,Instant.now(),"user",null,null,Map.of()))).isInstanceOf(EventContract.UnsupportedEventException.class);
    }
}
