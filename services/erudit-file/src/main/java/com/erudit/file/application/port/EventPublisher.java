package com.erudit.file.application.port;

import com.erudit.file.domain.FileMetadata;

public interface EventPublisher {
    void stored(FileMetadata file);
    void deleted(FileMetadata file);
}
