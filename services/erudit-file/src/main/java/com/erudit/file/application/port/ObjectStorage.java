package com.erudit.file.application.port;

import java.io.InputStream;
import java.util.UUID;

public interface ObjectStorage {
    void put(UUID id, InputStream source, long size, String contentType);
    InputStream open(UUID id);
    void delete(UUID id);
}
