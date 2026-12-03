package com.erudit.notificator;
import static org.assertj.core.api.Assertions.*;import static org.mockito.Mockito.*;
import com.erudit.notificator.application.NotificationDelivery;import com.erudit.notificator.application.port.*;import com.erudit.notificator.domain.*;import java.util.*;import org.junit.jupiter.api.Test;
class NotificationDeliveryTest {
 @Test void marksSuccessfulDeliveryExactlyOnce(){var store=mock(NotificationStore.class);var port=mock(MessageDelivery.class);UUID id=UUID.randomUUID();var command=command(id);when(store.delivery(id)).thenReturn(Optional.of(command));new NotificationDelivery(store,port,3).deliver(id);verify(port).deliver(command);verify(store).markSent(id);verify(store,never()).retry(any(),any(),anyInt());}
 @Test void schedulesFailureWithoutLeakingMessage(){var store=mock(NotificationStore.class);var port=mock(MessageDelivery.class);UUID id=UUID.randomUUID();var command=command(id);when(store.delivery(id)).thenReturn(Optional.of(command));doThrow(new IllegalStateException("secret message")).when(port).deliver(command);new NotificationDelivery(store,port,3).deliver(id);verify(store).retry(command,"IllegalStateException",3);}
 private static DeliveryCommand command(UUID id){return new DeliveryCommand(UUID.randomUUID(),id,UUID.randomUUID(),DeliveryChannel.IN_APP,"title","body",0);}
}
