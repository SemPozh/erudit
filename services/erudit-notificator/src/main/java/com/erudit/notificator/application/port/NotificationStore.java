package com.erudit.notificator.application.port;
import com.erudit.integration.event.EventEnvelope;
import com.erudit.notificator.domain.*;
import java.util.*;
public interface NotificationStore {
    boolean accept(EventEnvelope event,String template,String title,String body);
    Optional<DeliveryCommand> delivery(UUID notificationId);
    boolean markSent(UUID notificationId);
    void retry(DeliveryCommand command,String reason,int maxAttempts);
    boolean replay(UUID eventId,UUID actorId);
}
