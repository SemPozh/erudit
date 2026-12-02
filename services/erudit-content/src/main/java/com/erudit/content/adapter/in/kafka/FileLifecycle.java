package com.erudit.content.adapter.in.kafka;

import com.erudit.content.application.ContentFiles;
import com.erudit.integration.event.*;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
@ConditionalOnProperty(name="erudit.files.consumer.enabled",havingValue="true")
public final class FileLifecycle {
    private final ContentFiles files;
    private final Inbox inbox;
    private final EventJson json;
    public FileLifecycle(ContentFiles files,Inbox inbox,ObjectMapper mapper) {
        this.files=files; this.inbox=inbox; this.json=new EventJson(mapper);
    }
    @KafkaListener(topics="file.events",groupId="content-files-v1")
    public void receive(String body) {
        var event=json.read(body);
        if(!event.producer().equals("erudit-file"))throw new IllegalArgumentException("Unexpected file event producer");
        if(!event.eventType().equals("FileDeleted"))return;
        if(event.eventVersion()!=1)throw new IllegalArgumentException("Unsupported FileDeleted version");
        UUID id=UUID.fromString(String.valueOf(event.payload().get("fileId")));
        inbox.consume(event.eventId(),"content-files-v1",ignored->files.deleted(id),event);
    }
}
