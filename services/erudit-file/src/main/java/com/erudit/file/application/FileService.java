package com.erudit.file.application;

import com.erudit.file.application.port.*;
import com.erudit.file.domain.FileMetadata;
import com.erudit.file.domain.FileMetadata.State;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.time.*;
import java.util.*;
import static com.erudit.file.application.FileFailure.Code.*;

public class FileService {
    private final FileMetadataRepository repository;
    private final ObjectStorage storage;
    private final FileEvents events;
    private final UnitOfWork transactions;
    private final long maxSize;

    public FileService(FileMetadataRepository repository, ObjectStorage storage, FileEvents events,
                       UnitOfWork transactions, long maxSize) {
        if (maxSize < 1) throw new IllegalArgumentException("maxSize must be positive");
        this.repository = repository; this.storage = storage; this.events = events;
        this.transactions = transactions; this.maxSize = maxSize;
    }

    public FileMetadata upload(UUID owner, UUID requestId, String name, String mime, InputStream input) {
        Objects.requireNonNull(owner);
        if (mime == null || !Set.of("image/png", "image/jpeg", "audio/mpeg", "video/mp4", "application/pdf").contains(mime))
            throw new FileFailure(INVALID, "Unsupported file type");
        Path spool = null;
        try {
            spool = Files.createTempFile("erudit-upload-", ".tmp");
            var digest = MessageDigest.getInstance("SHA-256");
            long size = 0;
            try (var output = Files.newOutputStream(spool); var source = new DigestInputStream(input, digest)) {
                byte[] buffer = new byte[8192];
                for (int count; (count = source.read(buffer)) != -1;) {
                    size += count;
                    if (size > maxSize) throw new FileFailure(TOO_LARGE, "File exceeds maximum size");
                    output.write(buffer, 0, count);
                }
            }
            if (size == 0) throw new FileFailure(INVALID, "File must not be empty");
            try (var source = Files.newInputStream(spool)) { validateSignature(mime, source.readNBytes(16)); }
            UUID id = requestId == null ? UUID.randomUUID() : requestId;
            var file = new FileMetadata(id, owner, safeName(name), mime, size,
                    HexFormat.of().formatHex(digest.digest()), State.STAGING, Instant.now());
            boolean reserved = transactions.execute(() -> repository.reserve(file));
            if (!reserved) {
                var existing = repository.find(id).orElseThrow(() -> new FileFailure(CONFLICT, "Upload is being processed"));
                requireOwner(existing, owner);
                if (existing.state() != State.STORED || !existing.sha256().equals(file.sha256())
                        || !existing.contentType().equals(mime) || !existing.name().equals(file.name()))
                    throw new FileFailure(CONFLICT, "Idempotency key already used for another or unfinished upload");
                return existing;
            }
            try (var source = Files.newInputStream(spool)) { storage.put(id, source, size, mime); }
            var stored = file.withState(State.STORED);
            // SQL transition and lifecycle event commit atomically, after the object is durable.
            transactions.execute(() -> {
                if (!repository.transition(file, stored)) throw new FileFailure(CONFLICT, "Upload state changed");
                events.stored(stored); return null;
            });
            return stored;
        } catch (IOException exception) {
            throw new FileFailure(UNAVAILABLE, "Could not process file storage");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        } finally {
            if (spool != null) try { Files.deleteIfExists(spool); } catch (IOException ignored) { /* OS temp cleanup */ }
        }
    }

    public FileMetadata metadata(UUID id, UUID owner) {
        var file = repository.find(id).orElseThrow(() -> new FileFailure(NOT_FOUND, "File not found"));
        requireOwner(file, owner);
        if (file.state() != State.STORED) throw new FileFailure(NOT_FOUND, "File not found");
        return file;
    }

    public Download download(UUID id, UUID owner) {
        var file = metadata(id, owner);
        return new Download(file, storage.open(id));
    }

    public void delete(UUID id, UUID owner) {
        var file = repository.find(id).orElseThrow(() -> new FileFailure(NOT_FOUND, "File not found"));
        requireOwner(file, owner);
        if (file.state() == State.DELETED) return;
        if (file.state() == State.STAGING) throw new FileFailure(CONFLICT, "Upload is not complete");
        var deleting = file.withState(State.DELETING);
        if (file.state() == State.STORED) transactions.execute(() -> {
            if (!repository.transition(file, deleting)) throw new FileFailure(CONFLICT, "File state changed");
            return null;
        });
        finishDeletion(deleting, true);
    }

    public void reconcile(Instant before) {
        for (var file : repository.interrupted(before, 50)) {
            try { finishDeletion(file, file.state() == State.DELETING); }
            catch (RuntimeException ignored) { /* Retained state is retried on the next bounded poll. */ }
        }
    }

    private void finishDeletion(FileMetadata file, boolean published) {
        storage.delete(file.id()); // Missing objects are an idempotent success.
        transactions.execute(() -> {
            var deleted = file.withState(State.DELETED);
            if (repository.transition(file, deleted) && published) events.deleted(deleted);
            return null;
        });
    }

    private static void requireOwner(FileMetadata file, UUID owner) {
        if (!file.ownerId().equals(owner)) throw new FileFailure(FORBIDDEN, "File belongs to another user");
    }
    private static String safeName(String name) {
        String value = name == null ? "file" : name.replace('\\', '/');
        value = value.substring(value.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}\\\"]", "_");
        if (value.isBlank() || value.equals(".") || value.equals("..")) value = "file";
        return value.substring(0, Math.min(value.length(), 200));
    }
    private static void validateSignature(String mime, byte[] bytes) {
        boolean valid = switch (mime) {
            case "image/png" -> starts(bytes, 137, 80, 78, 71, 13, 10, 26, 10);
            case "image/jpeg" -> starts(bytes, 255, 216, 255);
            case "application/pdf" -> starts(bytes, 37, 80, 68, 70, 45);
            case "audio/mpeg" -> starts(bytes, 73, 68, 51) || (bytes.length > 1 && (bytes[0] & 255) == 255 && (bytes[1] & 224) == 224);
            case "video/mp4" -> bytes.length > 7 && bytes[4] == 'f' && bytes[5] == 't' && bytes[6] == 'y' && bytes[7] == 'p';
            default -> false;
        };
        if (!valid) throw new FileFailure(INVALID, "File signature does not match content type");
    }
    private static boolean starts(byte[] bytes, int... prefix) {
        if (bytes.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) if ((bytes[i] & 255) != prefix[i]) return false;
        return true;
    }
    public record Download(FileMetadata metadata, InputStream input) { }
}
