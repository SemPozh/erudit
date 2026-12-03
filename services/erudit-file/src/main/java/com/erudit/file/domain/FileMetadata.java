package com.erudit.file.domain;

import java.time.Instant;
import java.util.UUID;

public record FileMetadata(UUID id, UUID ownerId, String name, String contentType,
                           long size, String sha256, State state, Instant createdAt) {
    public enum State { PENDING, READY, DELETING, DELETED }
    public FileMetadata state(State next, String checksum) {
        return new FileMetadata(id, ownerId, name, contentType, size, checksum, next, createdAt);
    }
}
