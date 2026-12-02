package com.erudit.content.service;

import com.erudit.content.model.ContentItem;
import java.util.UUID;

public interface ContentEvents {
    void created(ContentItem item);
    void moderationRequested(ContentItem item);
    void published(ContentItem item, UUID actor);
    void archived(UUID id, UUID actor);
}
