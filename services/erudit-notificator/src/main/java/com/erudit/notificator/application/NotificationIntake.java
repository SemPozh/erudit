package com.erudit.notificator.application;
import com.erudit.integration.event.EventEnvelope;
import com.erudit.notificator.application.port.NotificationStore;
import java.util.*;
import lombok.RequiredArgsConstructor;
@RequiredArgsConstructor
public final class NotificationIntake {
 private static final Map<String,View> VIEWS=Map.of(
  "QuizCompleted",new View("QUIZ_COMPLETED","Quiz completed","Your quiz result is ready"),
  "PaymentSucceeded",new View("PAYMENT_SUCCEEDED","Payment received","Your payment was completed"),
  "ContentPublished",new View("CONTENT_PUBLISHED","Content published","Your content is now available"));
 private final NotificationStore store;
 public boolean accept(EventEnvelope event){
  View view=VIEWS.get(event.eventType().replaceFirst("V1$",""));
  if(event.eventVersion()!=1||view==null)return false;
  return store.accept(event,view.template(),view.title(),view.body());
 }
 private record View(String template,String title,String body){}
}
