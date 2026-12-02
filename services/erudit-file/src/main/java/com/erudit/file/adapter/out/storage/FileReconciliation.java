package com.erudit.file.adapter.out.storage;

import com.erudit.file.application.FileService;
import java.time.Instant;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class FileReconciliation {
    private final FileService service;
    public FileReconciliation(FileService service) { this.service = service; }
    @Scheduled(fixedDelayString = "${erudit.files.reconcile-delay-ms:60000}")
    public void reconcile() { service.reconcile(Instant.now().minusSeconds(900)); }
}
