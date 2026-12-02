package com.erudit.file.adapter.in.web;

import com.erudit.file.application.FileFailure;
import com.erudit.file.openapi.model.FileError;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

@RestControllerAdvice
public class FileErrorHandler {
    @ExceptionHandler(FileFailure.class)
    public ResponseEntity<FileError> failure(FileFailure failure) {
        int status = switch (failure.code()) {
            case INVALID -> 400; case TOO_LARGE -> 413; case NOT_FOUND -> 404;
            case FORBIDDEN -> 403; case CONFLICT -> 409; case UNAVAILABLE -> 503;
        };
        return ResponseEntity.status(status).body(new FileError(status, failure.getMessage()));
    }
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<FileError> tooLarge() {
        return ResponseEntity.status(413).body(new FileError(413, "File exceeds maximum size"));
    }
}
