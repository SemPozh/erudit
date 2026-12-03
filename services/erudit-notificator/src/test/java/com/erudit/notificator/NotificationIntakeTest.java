package com.erudit.notificator;
import static org.assertj.core.api.Assertions.*;import static org.mockito.Mockito.*;
import com.erudit.integration.event.EventEnvelope;import com.erudit.notificator.application.NotificationIntake;import com.erudit.notificator.application.port.NotificationStore;
import java.time.Instant;import java.util.*;import org.junit.jupiter.api.Test;
class NotificationIntakeTest {
 @Test void mapsSupportedEventsAndIgnoresUnknownVersions(){var store=mock(NotificationStore.class);var intake=new NotificationIntake(store);var event=event("QuizCompleted",1);when(store.accept(eq(event),eq("QUIZ_COMPLETED"),any(),any())).thenReturn(true);assertThat(intake.accept(event)).isTrue();assertThat(intake.accept(event("QuizCompleted",2))).isFalse();assertThat(intake.accept(event("Unknown",1))).isFalse();verify(store,times(1)).accept(any(),any(),any(),any());}
 private static EventEnvelope event(String type,int version){return new EventEnvelope(UUID.randomUUID(),type,version,Instant.now(),"test",null,UUID.randomUUID(),Map.of("userId",UUID.randomUUID().toString()));}
}
