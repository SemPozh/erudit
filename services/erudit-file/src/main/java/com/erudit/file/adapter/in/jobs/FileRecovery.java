package com.erudit.file.adapter.in.jobs;

import com.erudit.file.application.FileService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class FileRecovery {
    private final FileService files;
    public FileRecovery(FileService files) { this.files=files; }
    @Scheduled(fixedDelayString="${erudit.files.recovery-interval:PT1M}")
    public void recover() { files.recover(); }
}
