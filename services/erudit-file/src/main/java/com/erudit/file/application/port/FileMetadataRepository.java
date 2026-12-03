package com.erudit.file.application.port;

import com.erudit.file.domain.FileMetadata;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FileMetadataRepository {
    void insert(FileMetadata file);
    Optional<FileMetadata> get(UUID id);
    Optional<FileMetadata> lock(UUID id);
    void update(FileMetadata file);
    List<FileMetadata> stale(Instant cutoff, int limit);
}
