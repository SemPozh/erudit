package com.erudit.notificator.adapter.out.delivery;
import com.erudit.notificator.application.port.MessageDelivery;
import com.erudit.notificator.domain.DeliveryCommand;
import org.slf4j.*;
import org.springframework.stereotype.Component;
@Component public class LocalMessageDelivery implements MessageDelivery {
 private static final Logger log=LoggerFactory.getLogger(LocalMessageDelivery.class);
 @Override public void deliver(DeliveryCommand command){log.info("notification_delivered id={} channel={} user={}",command.notificationId(),command.channel(),command.userId());}
}
