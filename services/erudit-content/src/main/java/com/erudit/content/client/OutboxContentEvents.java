package com.erudit.content.client;

import com.erudit.content.model.ContentItem;
import com.erudit.content.service.ContentEvents;
import com.erudit.integration.event.DomainEventPublisher;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component @RequiredArgsConstructor
public class OutboxContentEvents implements ContentEvents {
    private final DomainEventPublisher publisher;
    public void created(ContentItem item){emit(item,"ContentCreated",null,Map.of("status",item.status(),"title",item.title()));}
    public void moderationRequested(ContentItem item){emit(item,"ContentModerationRequested",null,Map.of("status",item.status()));}
    public void published(ContentItem item,UUID actor){emit(item,"ContentPublished",actor,Map.of("title",item.title(),"categoryId",item.categoryId().toString()));}
    public void archived(UUID id,UUID actor){publisher.publish("content.events",id.toString(),"ContentArchived",1,actor,Map.of("contentId",id.toString()));}
    private void emit(ContentItem item,String type,UUID actor,Map<String,Object> details){
        var payload=new java.util.HashMap<String,Object>(details);payload.put("contentId",item.id().toString());
        publisher.publish("content.events",item.id().toString(),type,1,actor,payload);
    }
}
