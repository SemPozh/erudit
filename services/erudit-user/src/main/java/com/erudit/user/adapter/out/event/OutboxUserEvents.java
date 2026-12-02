package com.erudit.user.adapter.out.event;

import com.erudit.integration.event.DomainEventPublisher;
import com.erudit.user.application.port.UserEvents;
import com.erudit.user.domain.User;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component @RequiredArgsConstructor
public class OutboxUserEvents implements UserEvents {
    private final DomainEventPublisher publisher;
    public void created(User user){publisher.publish("user.events",user.id().toString(),"UserCreated",1,null,
            Map.of("userId",user.id().toString(),"email",user.email(),"displayName",user.displayName(),"role",user.role()));}
    public void blocked(UUID id){publisher.publish("user.events",id.toString(),"UserBlocked",1,null,Map.of("userId",id.toString()));}
    public void deleted(User user){publisher.publish("user.events",user.id().toString(),"UserDeleted",1,null,Map.of("userId",user.id().toString()));}
}
