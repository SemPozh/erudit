package com.erudit.file.adapter.in.web;

import com.erudit.file.application.FileFailure;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

@RestControllerAdvice
public class FileErrors {
    @ExceptionHandler(FileFailure.class)
    public ResponseEntity<ProblemDetail> fileFailure(FileFailure error) {
        return ResponseEntity.status(error.status()).body(ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(error.status()),error.getMessage()));
    }
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ProblemDetail> tooLarge() {
        return ResponseEntity.status(413).body(ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(413),"File exceeds the upload limit"));
    }
}
