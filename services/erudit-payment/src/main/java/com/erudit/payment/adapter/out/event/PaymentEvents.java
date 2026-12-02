package com.erudit.payment.adapter.out.event;

import com.erudit.integration.event.DomainEventPublisher;
import com.erudit.payment.model.*;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public final class PaymentEvents {
    private final DomainEventPublisher events;
    public PaymentEvents(DomainEventPublisher events) { this.events=events; }
    public void changed(Subscription value) {
        events.publish("payment.events",value.userId().toString(),"SubscriptionChanged",1,value.userId(),
                Map.of("userId",value.userId().toString(),"subscriptionId",value.id().toString(),"status",value.status(),"expiresAt",value.endDate().toString()));
    }
    public void paid(Payment value) {
        events.publish("payment.events",value.userId().toString(),value.status().equals("PAID")?"PaymentSucceeded":"PaymentFailed",1,value.userId(),
                Map.of("userId",value.userId().toString(),"paymentId",value.id().toString(),"status",value.status()));
    }
}
