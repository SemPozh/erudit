package com.erudit.notificator.application;
import com.erudit.notificator.application.port.*;
import com.erudit.notificator.domain.DeliveryCommand;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
@RequiredArgsConstructor
public final class NotificationDelivery {
 private final NotificationStore store; private final MessageDelivery delivery; private final int maxAttempts;
 public void deliver(UUID notificationId){
  DeliveryCommand command=store.delivery(notificationId).orElseThrow(()->new IllegalArgumentException("Notification not found"));
  try { delivery.deliver(command); store.markSent(notificationId); }
  catch(RuntimeException failure){ store.retry(command,safe(failure),maxAttempts); }
 }
 public boolean replay(UUID eventId,UUID actorId){return store.replay(eventId,actorId);}
 private String safe(Throwable error){String value=error.getClass().getSimpleName();return value.length()>100?value.substring(0,100):value;}
}
