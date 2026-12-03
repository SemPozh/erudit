package com.erudit.notificator.domain;
import java.util.UUID;
public record DeliveryCommand(UUID eventId,UUID notificationId,UUID userId,DeliveryChannel channel,String title,String body,int attempt) {
    public DeliveryCommand { if(eventId==null||notificationId==null||userId==null||channel==null||title==null||body==null||attempt<0) throw new IllegalArgumentException("Invalid delivery command"); }
}
