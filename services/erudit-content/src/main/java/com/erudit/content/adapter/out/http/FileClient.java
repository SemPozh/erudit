package com.erudit.content.adapter.out.http;

import com.erudit.content.application.ContentFiles.Metadata;
import java.util.UUID;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

@FeignClient(name="erudit-file",contextId="contentFiles")
public interface FileClient {
    @GetMapping("/api/v1/files/{id}/metadata")
    Metadata metadata(@PathVariable("id")UUID id,@RequestHeader("X-User-Id")UUID owner);
}
