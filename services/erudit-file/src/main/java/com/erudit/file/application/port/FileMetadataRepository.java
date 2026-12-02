package com.erudit.file.application.port;

import com.erudit.file.domain.FileMetadata;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FileMetadataRepository {
    Optional<FileMetadata> find(UUID id);
    boolean reserve(FileMetadata metadata);
    boolean transition(FileMetadata before, FileMetadata after);
    List<FileMetadata> interrupted(Instant before, int limit);
}
