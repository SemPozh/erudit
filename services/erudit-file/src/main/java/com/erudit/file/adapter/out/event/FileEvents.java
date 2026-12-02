package com.erudit.file.adapter.out.event;

import com.erudit.file.application.port.EventPublisher;
import com.erudit.file.domain.FileMetadata;
import com.erudit.integration.event.DomainEventPublisher;
import java.util.Map;

public final class FileEvents implements EventPublisher {
    private final DomainEventPublisher publisher;
    public FileEvents(DomainEventPublisher publisher) { this.publisher=publisher; }
    public void stored(FileMetadata f) { publish("FileStored",f); }
    public void deleted(FileMetadata f) { publish("FileDeleted",f); }
    private void publish(String type,FileMetadata f) {
        publisher.publish("file.events",f.id().toString(),type,1,f.ownerId(),Map.of(
                "aggregateId",f.id().toString(),"fileId",f.id().toString(),"ownerId",f.ownerId().toString(),
                "contentType",f.contentType(),"size",f.size(),"sha256",f.sha256()));
    }
}
