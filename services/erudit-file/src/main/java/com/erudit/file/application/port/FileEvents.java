package com.erudit.file.application.port;

import com.erudit.file.domain.FileMetadata;

public interface FileEvents {
    void stored(FileMetadata file);
    void deleted(FileMetadata file);
}
