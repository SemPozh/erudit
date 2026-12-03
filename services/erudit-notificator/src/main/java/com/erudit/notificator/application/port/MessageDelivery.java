package com.erudit.notificator.application.port;
import com.erudit.notificator.domain.DeliveryCommand;
public interface MessageDelivery { void deliver(DeliveryCommand command); }
