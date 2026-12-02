package com.erudit.file.adapter.out.event;

import com.erudit.file.application.port.FileEvents;
import com.erudit.file.domain.FileMetadata;
import com.erudit.integration.event.DomainEventPublisher;
import java.util.Map;

public class OutboxFileEvents implements FileEvents {
    private final DomainEventPublisher publisher;
    public OutboxFileEvents(DomainEventPublisher publisher) { this.publisher = publisher; }
    public void stored(FileMetadata file) { publish("FileStored", file); }
    public void deleted(FileMetadata file) { publish("FileDeleted", file); }
    private void publish(String type, FileMetadata file) {
        publisher.publish("file.events", file.id().toString(), type, 1, file.ownerId(),
                Map.of("fileId", file.id().toString(), "ownerId", file.ownerId().toString(),
                        "contentType", file.contentType(), "size", file.size()));
    }
}
