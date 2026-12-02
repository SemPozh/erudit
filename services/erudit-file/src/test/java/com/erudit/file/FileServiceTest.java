package com.erudit.file;

import com.erudit.file.application.*;
import com.erudit.file.application.port.*;
import com.erudit.file.domain.FileMetadata;
import com.erudit.file.domain.FileMetadata.State;
import java.io.*;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.erudit.file.application.FileFailure.Code.*;

class FileServiceTest {
    final UUID owner = UUID.randomUUID();
    final Map<UUID,FileMetadata> rows = new HashMap<>();
    final FileMetadataRepository repository = new FileMetadataRepository() {
        public Optional<FileMetadata> find(UUID id) { return Optional.ofNullable(rows.get(id)); }
        public boolean reserve(FileMetadata file) { return rows.putIfAbsent(file.id(), file) == null; }
        public boolean transition(FileMetadata before, FileMetadata after) {
            return rows.replace(before.id(), before, after);
        }
        public List<FileMetadata> interrupted(Instant before, int limit) {
            return rows.values().stream().filter(f -> f.state() == State.STAGING || f.state() == State.DELETING)
                    .filter(f -> f.updatedAt().isBefore(before)).limit(limit).toList();
        }
    };
    final ObjectStorage storage = mock(ObjectStorage.class);
    final FileEvents events = mock(FileEvents.class);
    final UnitOfWork transactions = new UnitOfWork() { public <T> T execute(Supplier<T> action) { return action.get(); } };
    final FileService service = new FileService(repository, storage, events, transactions, 1024);
    static final byte[] PDF = "%PDF-1.7\nhello".getBytes(java.nio.charset.StandardCharsets.UTF_8);
    FileMetadata upload(UUID id) { return service.upload(owner, id, "../file.pdf", "application/pdf", new ByteArrayInputStream(PDF)); }

    @Test void streamsHashesNormalizesAndReplaysSameUpload() throws Exception {
        UUID id = UUID.randomUUID();
        var file = upload(id);
        assertThat(file.name()).isEqualTo("file.pdf");
        assertThat(file.state()).isEqualTo(State.STORED);
        assertThat(file.size()).isEqualTo(PDF.length);
        assertThat(file.sha256()).isEqualTo(HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(PDF)));
        assertThat(upload(id)).isEqualTo(file);
        verify(storage, times(1)).put(eq(id), any(), eq((long) PDF.length), eq("application/pdf"));
        verify(events, times(1)).stored(file);
        when(storage.open(id)).thenReturn(new ByteArrayInputStream(PDF));
        try (var input = service.download(id, owner).input()) { assertThat(input.readAllBytes()).isEqualTo(PDF); }
        service.delete(id, owner); service.delete(id, owner);
        assertThat(rows.get(id).state()).isEqualTo(State.DELETED);
        verify(events, times(1)).deleted(any());
        failure(() -> service.metadata(id, owner), NOT_FOUND);
    }
    @Test void ownershipAndMissingFilesAreEnforced() {
        var id = upload(null).id();
        failure(() -> service.metadata(id, UUID.randomUUID()), FORBIDDEN);
        failure(() -> service.delete(id, UUID.randomUUID()), FORBIDDEN);
        failure(() -> service.metadata(UUID.randomUUID(), owner), NOT_FOUND);
        failure(() -> service.delete(UUID.randomUUID(), owner), NOT_FOUND);
    }
    @Test void idempotencyKeyCannotReplaceDifferentContentOrAnotherOwnersFile() {
        var id = upload(null).id();
        failure(() -> service.upload(owner,id,"file.pdf","application/pdf",new ByteArrayInputStream("%PDF-other".getBytes())), CONFLICT);
        failure(() -> service.upload(UUID.randomUUID(),id,"file.pdf","application/pdf",new ByteArrayInputStream(PDF)), FORBIDDEN);
        failure(() -> service.upload(owner,id,"new.pdf","application/pdf",new ByteArrayInputStream(PDF)), CONFLICT);
    }
    @Test void sizeAndTypeValidationRunsBeforePersistence() {
        failure(() -> service.upload(owner,null,"empty","application/pdf",new ByteArrayInputStream(new byte[0])), INVALID);
        failure(() -> service.upload(owner,null,"bad","text/html",new ByteArrayInputStream(PDF)), INVALID);
        failure(() -> service.upload(owner,null,"bad",null,new ByteArrayInputStream(PDF)), INVALID);
        failure(() -> service.upload(owner,null,"bad","image/png",new ByteArrayInputStream(PDF)), INVALID);
        failure(() -> service.upload(owner,null,"large","application/pdf",new ByteArrayInputStream(new byte[1025])), TOO_LARGE);
        assertThat(rows).isEmpty(); verifyNoInteractions(storage, events);
        assertThatThrownBy(() -> new FileService(repository,storage,events,transactions,0)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void brokenInputIsReportedAndLeavesNoMetadata() {
        failure(() -> service.upload(owner,null,"io","application/pdf",new InputStream() {
            public int read() throws IOException { throw new IOException("disconnected"); }
        }), UNAVAILABLE);
        assertThat(rows).isEmpty();
    }
    @Test void failedUploadIsRetainedAndReconciledWithoutPublishingStored() {
        doThrow(new FileFailure(UNAVAILABLE,"offline")).when(storage).put(any(),any(),anyLong(),anyString());
        UUID id = UUID.randomUUID(); failure(() -> upload(id), UNAVAILABLE);
        failure(() -> upload(id), CONFLICT);
        failure(() -> service.delete(id,owner), CONFLICT);
        service.reconcile(Instant.now().plusSeconds(1));
        assertThat(rows.get(id).state()).isEqualTo(State.DELETED); verifyNoInteractions(events);
    }
    @Test void failedDeletionIsHiddenThenReconciledExactlyOnce() {
        var id = upload(null).id();
        doThrow(new FileFailure(UNAVAILABLE,"offline")).doNothing().when(storage).delete(id);
        failure(() -> service.delete(id,owner), UNAVAILABLE);
        failure(() -> service.metadata(id,owner), NOT_FOUND);
        service.reconcile(Instant.now().plusSeconds(1)); service.reconcile(Instant.now().plusSeconds(1));
        verify(events, times(1)).deleted(any());
    }
    @Test void failedReconciliationRetainsWorkForNextPoll() {
        doThrow(new FileFailure(UNAVAILABLE,"offline")).when(storage).put(any(),any(),anyLong(),anyString());
        UUID id = UUID.randomUUID(); failure(() -> upload(id), UNAVAILABLE);
        doThrow(new FileFailure(UNAVAILABLE,"offline")).when(storage).delete(id);
        service.reconcile(Instant.now().plusSeconds(1));
        assertThat(rows.get(id).state()).isEqualTo(State.STAGING);
    }
    @ParameterizedTest @CsvSource({"image/png,89504e470d0a1a0a", "image/jpeg,ffd8ff", "audio/mpeg,494433", "audio/mpeg,ffe0", "video/mp4,0000000066747970"})
    void acceptsAllowedSignatures(String mime, String hex) {
        var file = service.upload(owner,null,"\\dir\\\"x\n",mime,new ByteArrayInputStream(HexFormat.of().parseHex(hex)));
        assertThat(file.name()).doesNotContain("\\", "\"", "\n");
    }
    @Test void defaultFilenameAndGeneratedIds() {
        var file = service.upload(owner,null,null,"application/pdf",new ByteArrayInputStream(PDF));
        assertThat(file.name()).isEqualTo("file");
    }
    static void failure(Runnable action, FileFailure.Code code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(FileFailure.class, f -> assertThat(f.code()).isEqualTo(code));
    }
}
