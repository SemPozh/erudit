package com.erudit.file.application;

import com.erudit.file.application.port.*;
import com.erudit.file.domain.FileMetadata;
import com.erudit.file.domain.FileMetadata.State;
import java.io.*;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Duration;
import java.util.*;

public final class FileService {
    private static final Set<String> TYPES = Set.of("image/png", "image/jpeg", "application/pdf", "text/plain", "audio/mpeg", "video/mp4");
    private final FileMetadataRepository files;
    private final ObjectStorage storage;
    private final EventPublisher events;
    private final UnitOfWork transactions;
    private final Clock clock;
    private final long maxBytes;

    public FileService(FileMetadataRepository files, ObjectStorage storage, EventPublisher events,
                       UnitOfWork transactions, Clock clock, long maxBytes) {
        if (maxBytes <= 0) throw new IllegalArgumentException("File limit must be positive");
        this.files=files; this.storage=storage; this.events=events;
        this.transactions=transactions; this.clock=clock; this.maxBytes=maxBytes;
    }

    public FileMetadata upload(UUID owner, String name, String type, long size, InputStream source) {
        if (owner == null) throw new FileFailure(401, "User context is required");
        if (!TYPES.contains(type == null ? "" : type)) throw new FileFailure(400, "Unsupported file type");
        if (size <= 0) throw new FileFailure(400, "File must not be empty");
        if (size > maxBytes) throw new FileFailure(413, "File exceeds the upload limit");
        var file = new FileMetadata(UUID.randomUUID(), owner, safeName(name), type, size,
                null, State.PENDING, clock.instant());
        transactions.execute(() -> { files.insert(file); return null; });
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            var counted = new LimitedStream(source, size);
            // MinIO consumes bounded parts; the servlet multipart spool stays on disk.
            storage.put(file.id(), new DigestInputStream(counted, digest), size, type);
            if (counted.count != size) throw new FileFailure(400, "File length does not match the request");
            String checksum = HexFormat.of().formatHex(digest.digest());
            // Metadata and Outbox are committed together, independently of object transfer.
            return transactions.execute(() -> {
                var current = locked(file.id());
                if (current.state() != State.PENDING) throw new FileFailure(409, "Upload was cancelled");
                var ready = current.state(State.READY, checksum);
                files.update(ready); events.stored(ready); return ready;
            });
        } catch (Exception failure) {
            // A commit acknowledgement may be lost. Never delete an already committed READY object.
            try {
                var current = files.get(file.id()).orElseThrow();
                if (current.state() == State.READY) return current;
                remove(file.id(), false);
            } catch (RuntimeException cleanupFailure) {
                failure.addSuppressed(cleanupFailure); // PENDING/DELETING rows remain recoverable.
            }
            if (failure instanceof FileFailure problem) throw problem;
            throw new FileFailure(503, "Object storage is temporarily unavailable");
        }
    }

    public FileMetadata metadata(UUID id, UUID owner) {
        var file=files.get(id).orElseThrow(() -> new FileFailure(404, "File not found"));
        authorize(file, owner);
        if (file.state() == State.DELETED) throw new FileFailure(404, "File not found");
        if (file.state() != State.READY) throw new FileFailure(409, "File is not ready");
        return file;
    }

    public Download download(UUID id, UUID owner) {
        var file=metadata(id, owner);
        return new Download(file, storage.open(id));
    }

    public void delete(UUID id, UUID owner) {
        transactions.execute(() -> {
            var file=locked(id); authorize(file, owner);
            if (file.state() == State.PENDING) throw new FileFailure(409, "Upload is in progress");
            if (file.state() == State.READY) files.update(file.state(State.DELETING, file.sha256()));
            return null;
        });
        if (files.get(id).orElseThrow().state() != State.DELETED) remove(id, true);
    }

    public void recover() {
        for (var file : files.stale(clock.instant().minus(Duration.ofMinutes(10)), 50)) {
            try { remove(file.id(), true); }
            catch (RuntimeException ignored) { /* Retained metadata is retried on the next bounded sweep. */ }
        }
    }

    private void remove(UUID id, boolean emitEvent) {
        boolean remove = transactions.execute(() -> {
            var file=locked(id);
            if (file.state() == State.READY) return false;
            if (file.state() != State.DELETED) files.update(file.state(State.DELETING, file.sha256()));
            return true;
        });
        if (!remove) return;
        storage.delete(id); // Idempotent, including partially failed uploads.
        transactions.execute(() -> {
            var file=locked(id);
            if (file.state() != State.DELETED) {
                files.update(file.state(State.DELETED, file.sha256()));
                if (emitEvent && file.sha256() != null) events.deleted(file);
            }
            return null;
        });
    }

    private FileMetadata locked(UUID id) {
        return files.lock(id).orElseThrow(() -> new FileFailure(404, "File not found"));
    }
    private static void authorize(FileMetadata file, UUID owner) {
        if (owner == null) throw new FileFailure(401, "User context is required");
        if (!file.ownerId().equals(owner)) throw new FileFailure(403, "File belongs to another user");
    }
    static String safeName(String supplied) {
        if (supplied == null) throw new FileFailure(400, "File name is required");
        String base=Normalizer.normalize(supplied.replace('\\','/'), Normalizer.Form.NFKC);
        base=base.substring(base.lastIndexOf('/')+1).replaceAll("[^\\p{L}\\p{N}._ -]", "_").strip();
        if (base.isBlank() || base.equals(".") || base.equals("..")) throw new FileFailure(400, "Invalid file name");
        return base.substring(0, Math.min(120, base.length()));
    }
    public record Download(FileMetadata file, InputStream stream) { }
    private static final class LimitedStream extends FilterInputStream {
        private final long limit;
        private long count;
        LimitedStream(InputStream source, long limit) { super(source); this.limit=limit; }
        private void add(int amount) throws IOException {
            if (amount > 0 && (count += amount) > limit) throw new IOException("Upload length exceeded");
        }
        @Override public int read() throws IOException { int b=in.read(); if(b>=0) add(1); return b; }
        @Override public int read(byte[] b,int off,int len) throws IOException { int n=in.read(b,off,len); add(n); return n; }
    }
}
