package com.erudit.content;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.erudit.content.client.OutboxContentEvents;
import com.erudit.content.model.ContentItem;
import com.erudit.integration.event.DomainEventPublisher;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OutboxContentEventsTest {
    @Test void mapsAllContentLifecycleEventsWithoutBody(){
        var publisher=mock(DomainEventPublisher.class);var events=new OutboxContentEvents(publisher);var id=UUID.randomUUID();var actor=UUID.randomUUID();
        var item=new ContentItem(id,UUID.randomUUID(),"ARTICLE","Title","description","private body",null,"BEGINNER",10,false,"PUBLISHED",List.of(),Instant.now());
        events.created(item);events.moderationRequested(item);events.published(item,actor);events.archived(id,actor);
        verify(publisher).publish(eq("content.events"),eq(id.toString()),eq("ContentCreated"),eq(1),isNull(),argThat(map->!map.containsValue("private body")));
        verify(publisher).publish(eq("content.events"),eq(id.toString()),eq("ContentModerationRequested"),eq(1),isNull(),anyMap());
        verify(publisher).publish(eq("content.events"),eq(id.toString()),eq("ContentPublished"),eq(1),eq(actor),anyMap());
        verify(publisher).publish(eq("content.events"),eq(id.toString()),eq("ContentArchived"),eq(1),eq(actor),anyMap());
    }
}
