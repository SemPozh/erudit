package com.erudit.file.domain;

import java.time.Instant;
import java.util.UUID;

public record FileMetadata(UUID id, UUID ownerId, String name, String contentType,
                           long size, String sha256, State state, Instant updatedAt) {
    public enum State { STAGING, STORED, DELETING, DELETED }
    public FileMetadata withState(State next) {
        return new FileMetadata(id, ownerId, name, contentType, size, sha256, next, Instant.now());
    }
}
