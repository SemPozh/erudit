package com.erudit.notificator.adapter.in.kafka;
import com.erudit.integration.event.*;
import com.erudit.notificator.application.*;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
@Component @RequiredArgsConstructor
public class NotificationConsumers {
 private final NotificationIntake intake; private final NotificationDelivery delivery; private final ObjectMapper mapper; private final MeterRegistry metrics;
 @KafkaListener(topics={"user.events","content.events","quiz.events","payment.events","notifications.requested"},groupId="erudit-notificator-intake")
 public void intake(String json){EventEnvelope event=new EventJson(mapper).read(json);if(intake.accept(event))metrics.counter("erudit.notifications.accepted","type",event.eventType()).increment();}
 @KafkaListener(topics={"notifications.delivery","notifications.retry"},groupId="erudit-notificator-delivery")
 public void deliver(String json){EventEnvelope event=new EventJson(mapper).read(json);Object id=event.payload().get("notificationId");if(id!=null){delivery.deliver(UUID.fromString(id.toString()));metrics.counter("erudit.notifications.delivery.consumed").increment();}}
}
