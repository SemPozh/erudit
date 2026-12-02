package com.erudit.file.adapter.in.web;

import com.erudit.file.application.FileService;
import com.erudit.file.domain.FileMetadata;
import com.erudit.file.openapi.api.FilesApi;
import com.erudit.file.openapi.model.FileResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
public class FileController implements FilesApi {
    private final FileService service;
    public FileController(FileService service) { this.service = service; }
    @Override public ResponseEntity<FileResponse> uploadFile(UUID xUserId, MultipartFile file, UUID idempotencyKey) {
        try (var input = file.getInputStream()) {
            return ResponseEntity.status(201).body(response(service.upload(xUserId, idempotencyKey,
                    file.getOriginalFilename(), file.getContentType(), input)));
        } catch (IOException exception) {
            throw new com.erudit.file.application.FileFailure(
                    com.erudit.file.application.FileFailure.Code.UNAVAILABLE, "Could not read upload");
        }
    }
    @Override public ResponseEntity<FileResponse> getFileMetadata(UUID id, UUID xUserId) {
        return ResponseEntity.ok(response(service.metadata(id, xUserId)));
    }
    @Override public ResponseEntity<Resource> downloadFile(UUID id, UUID xUserId) {
        var download = service.download(id, xUserId);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(download.metadata().contentType()))
                .contentLength(download.metadata().size())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(download.metadata().name(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(new InputStreamResource(download.input()));
    }
    @Override public ResponseEntity<Void> deleteFile(UUID id, UUID xUserId) {
        service.delete(id, xUserId); return ResponseEntity.noContent().build();
    }
    private static FileResponse response(FileMetadata file) {
        return new FileResponse(file.id(), file.ownerId(), file.name(), file.contentType(), file.size(),
                file.sha256(), "/api/v1/files/" + file.id());
    }
}
