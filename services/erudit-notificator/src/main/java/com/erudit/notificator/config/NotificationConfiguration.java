package com.erudit.notificator.config;
import com.erudit.notificator.application.*;
import com.erudit.notificator.application.port.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
@Configuration public class NotificationConfiguration {
 @Bean NotificationIntake notificationIntake(NotificationStore store){return new NotificationIntake(store);}
 @Bean NotificationDelivery notificationDelivery(NotificationStore store,MessageDelivery delivery,@Value("${erudit.notifications.max-attempts:3}")int max){return new NotificationDelivery(store,delivery,max);}
}
