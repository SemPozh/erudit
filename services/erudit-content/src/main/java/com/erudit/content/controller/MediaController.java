package com.erudit.content.controller;

import com.erudit.content.openapi.api.MediaApi;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Retired routes remain explicit for clients upgrading from local media storage. */
@RestController
public class MediaController implements MediaApi {
    public ResponseEntity<Void> uploadMedia(MultipartFile file) { return ResponseEntity.status(410).build(); }
    public ResponseEntity<Void> getMedia(UUID id) { return ResponseEntity.status(410).build(); }
}
