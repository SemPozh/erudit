package com.erudit.file.adapter.in.web;

import com.erudit.file.application.FileFailure;
import com.erudit.file.application.FileService;
import com.erudit.file.domain.FileMetadata;
import com.erudit.file.openapi.api.FilesApi;
import com.erudit.file.openapi.model.FileMetadataResponse;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
public class FileController implements FilesApi {
    private final FileService files;
    public FileController(FileService files) { this.files=files; }
    @Override public ResponseEntity<FileMetadataResponse> uploadFile(UUID xUserId,MultipartFile file) {
        try(var stream=file.getInputStream()) {
            var stored=files.upload(xUserId,file.getOriginalFilename(),file.getContentType(),file.getSize(),stream);
            return ResponseEntity.created(URI.create("/api/v1/files/"+stored.id())).body(dto(stored));
        } catch(IOException failure) { throw new FileFailure(400,"Cannot read uploaded file"); }
    }
    @Override public ResponseEntity<Resource> downloadFile(UUID id,UUID xUserId) {
        var result=files.download(id,xUserId);
        return ResponseEntity.ok().contentLength(result.file().size()).contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment()
                        .filename(result.file().name(),StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options","nosniff").body(new InputStreamResource(result.stream()));
    }
    @Override public ResponseEntity<Void> deleteFile(UUID id,UUID xUserId) {
        files.delete(id,xUserId); return ResponseEntity.noContent().build();
    }
    @Override public ResponseEntity<FileMetadataResponse> getFileMetadata(UUID id,UUID xUserId) {
        return ResponseEntity.ok(dto(files.metadata(id,xUserId)));
    }
    private static FileMetadataResponse dto(FileMetadata f) {
        return new FileMetadataResponse().id(f.id()).ownerId(f.ownerId()).name(f.name()).contentType(f.contentType())
                .size(f.size()).sha256(f.sha256()).createdAt(f.createdAt().atOffset(ZoneOffset.UTC))
                .downloadUrl("/api/v1/files/"+f.id());
    }
}
