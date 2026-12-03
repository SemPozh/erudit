package com.erudit.notificator.adapter.out.persistence;
import com.erudit.integration.event.*;
import com.erudit.notificator.application.port.NotificationStore;
import com.erudit.notificator.domain.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;
@Repository @RequiredArgsConstructor
public class JdbcNotificationStore implements NotificationStore {
 private final JdbcClient jdbc; private final TransactionTemplate tx; private final DomainEventPublisher events;
 @Override public boolean accept(EventEnvelope event,String template,String title,String body){
  return Boolean.TRUE.equals(tx.execute(status->{
   int first=jdbc.sql("INSERT INTO event_inbox(event_id,consumer) VALUES(:id,'notification-intake') ON CONFLICT DO NOTHING").param("id",event.eventId()).update();
   if(first==0)return false;
   UUID user=user(event); if(user==null)return false;
   var preference=jdbc.sql("SELECT enabled,channels FROM notification_preferences WHERE user_id=:id").param("id",user).query((r,n)->new Pref(r.getBoolean(1),r.getString(2))).optional().orElse(new Pref(true,"IN_APP"));
   if(!preference.enabled()||!Arrays.asList(preference.channels().split(",")).contains("IN_APP"))return false;
   UUID notification=UUID.randomUUID();
   jdbc.sql("INSERT INTO notifications(id,user_id,template_code,title,body,created_at,event_id,channel,delivery_status) VALUES(:id,:user,:template,:title,:body,now(),:event,'IN_APP','PENDING')")
    .param("id",notification).param("user",user).param("template",template).param("title",title).param("body",body).param("event",event.eventId()).update();
   events.publish("notifications.delivery",notification.toString(),"NotificationDeliveryRequested",1,user,Map.of("notificationId",notification.toString(),"attempt",0));
   return true;
  }));
 }
 @Override public Optional<DeliveryCommand> delivery(UUID id){return jdbc.sql("SELECT event_id,id,user_id,channel,title,body,(SELECT count(*) FROM delivery_attempts WHERE notification_id=n.id) attempt FROM notifications n WHERE id=:id AND delivery_status NOT IN ('SENT','DLT')").param("id",id).query((r,n)->new DeliveryCommand(r.getObject("event_id",UUID.class),r.getObject("id",UUID.class),r.getObject("user_id",UUID.class),DeliveryChannel.valueOf(r.getString("channel")),r.getString("title"),r.getString("body"),r.getInt("attempt"))).optional();}
 @Override public boolean markSent(UUID id){return tx.execute(status->{int updated=jdbc.sql("UPDATE notifications SET delivery_status='SENT' WHERE id=:id AND delivery_status<>'SENT'").param("id",id).update();if(updated==1){record(id,"SENT");events.publish("notifications.events",id.toString(),"NotificationSent",1,null,Map.of("notificationId",id.toString()));}return updated==1;});}
 @Override public void retry(DeliveryCommand command,String reason,int max){tx.executeWithoutResult(status->{int attempt=command.attempt()+1;record(command.notificationId(),"FAILED");if(attempt>=max){jdbc.sql("UPDATE notifications SET delivery_status='DLT' WHERE id=:id").param("id",command.notificationId()).update();jdbc.sql("INSERT INTO notification_dlt(event_id,notification_id,payload,reason,attempts) VALUES(:event,:id,:payload,:reason,:attempts) ON CONFLICT(event_id) DO NOTHING").param("event",command.eventId()).param("id",command.notificationId()).param("payload",command.notificationId().toString()).param("reason",reason).param("attempts",attempt).update();events.publish("notifications.events",command.notificationId().toString(),"NotificationFailed",1,command.userId(),Map.of("notificationId",command.notificationId().toString(),"terminal",true));}else{events.publish("notifications.retry",command.notificationId().toString(),"NotificationDeliveryRequested",1,command.userId(),Map.of("notificationId",command.notificationId().toString(),"attempt",attempt));}});}
 @Override public boolean replay(UUID eventId,UUID actor){return Boolean.TRUE.equals(tx.execute(status->{var row=jdbc.sql("SELECT notification_id FROM notification_dlt WHERE event_id=:event AND replayed_at IS NULL FOR UPDATE").param("event",eventId).query(UUID.class).optional();if(row.isEmpty())return false;UUID id=row.get();jdbc.sql("UPDATE notification_dlt SET replayed_at=now(),replayed_by=:actor WHERE event_id=:event").param("actor",actor).param("event",eventId).update();jdbc.sql("UPDATE notifications SET delivery_status='PENDING' WHERE id=:id").param("id",id).update();events.publish("notifications.delivery",id.toString(),"NotificationDeliveryRequested",1,actor,Map.of("notificationId",id.toString(),"replay",true));return true;}));}
 private void record(UUID id,String status){int attempt=jdbc.sql("SELECT count(*) FROM delivery_attempts WHERE notification_id=:id").param("id",id).query(Integer.class).single()+1;jdbc.sql("INSERT INTO delivery_attempts(id,notification_id,attempt,status,payload_preview,created_at) VALUES(:attemptId,:id,:attempt,:status,'redacted',now())").param("attemptId",UUID.randomUUID()).param("id",id).param("attempt",attempt).param("status",status).update();}
 private UUID user(EventEnvelope event){Object value=event.payload().get("userId");if(value==null)value=event.payload().get("ownerId");if(value==null)return event.actorId();try{return UUID.fromString(value.toString());}catch(IllegalArgumentException ignored){return null;}}
 private record Pref(boolean enabled,String channels){}
}
