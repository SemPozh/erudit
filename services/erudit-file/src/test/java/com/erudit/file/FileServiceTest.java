package com.erudit.file;

import com.erudit.file.application.*;
import com.erudit.file.application.port.*;
import com.erudit.file.domain.FileMetadata;
import com.erudit.file.domain.FileMetadata.State;
import java.io.*;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import static org.assertj.core.api.Assertions.*;

class FileServiceTest {
    final UUID owner=UUID.randomUUID();
    final Memory files=new Memory();
    final Store storage=new Store();
    final List<String> events=new ArrayList<>();
    boolean failEvent;
    final EventPublisher publisher=new EventPublisher() {
        public void stored(FileMetadata f) { if(failEvent) throw new IllegalStateException("Outbox unavailable"); events.add("stored"); }
        public void deleted(FileMetadata f) { events.add("deleted"); }
    };
    final UnitOfWork tx=new UnitOfWork() {
        public <T> T execute(Supplier<T> operation) {
            var before=new HashMap<>(files.rows); var previous=new ArrayList<>(events);
            try { return operation.get(); }
            catch(RuntimeException failure) { files.rows.clear(); files.rows.putAll(before); events.clear(); events.addAll(previous); throw failure; }
        }
    };
    final Clock clock=Clock.fixed(Instant.parse("2026-01-02T00:00:00Z"),ZoneOffset.UTC);
    final FileService service=new FileService(files,storage,publisher,tx,clock,20);
    FileMetadata upload() { return service.upload(owner,"../../safe\r\n.txt","text/plain",3,new ByteArrayInputStream("abc".getBytes())); }
    @Test void streamsChecksumAndDownloadThenDeletesExactlyOnce() throws Exception {
        var f=upload();
        assertThat(f.name()).isEqualTo("safe__.txt");
        assertThat(f.sha256()).isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        assertThat(service.metadata(f.id(),owner)).isEqualTo(f);
        try(var stream=service.download(f.id(),owner).stream()) { assertThat(stream.readAllBytes()).isEqualTo("abc".getBytes()); }
        service.delete(f.id(),owner); service.delete(f.id(),owner);
        assertThat(events).containsExactly("stored","deleted"); assertThat(storage.objects).isEmpty();
        assertStatus(404,()->service.metadata(f.id(),owner));
    }
    @Test void rejectsForeignReadsAndDeletesWithoutStorageEffects() {
        var f=upload(); UUID other=UUID.randomUUID();
        assertStatus(403,()->service.metadata(f.id(),other));
        assertStatus(403,()->service.download(f.id(),other));
        assertStatus(403,()->service.delete(f.id(),other));
        assertThat(storage.objects).containsKey(f.id()); assertThat(events).containsExactly("stored");
    }
    @Test void validatesBeforeInsertingPendingRows() {
        for(String name:new String[]{null,"","..","."}) assertStatus(400,()->service.upload(owner,name,"text/plain",1,InputStream.nullInputStream()));
        assertStatus(400,()->service.upload(owner,"a","text/html",1,InputStream.nullInputStream()));
        assertStatus(400,()->service.upload(owner,"a",null,1,InputStream.nullInputStream()));
        assertStatus(400,()->service.upload(owner,"a","text/plain",0,InputStream.nullInputStream()));
        assertStatus(413,()->service.upload(owner,"a","text/plain",21,InputStream.nullInputStream()));
        assertStatus(401,()->service.upload(null,"a","text/plain",1,InputStream.nullInputStream()));
        assertThat(files.rows).isEmpty();
        assertThatThrownBy(()->new FileService(files,storage,publisher,tx,clock,0)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void boundsAndNormalizesTheName() {
        var f=service.upload(owner,"C:\\folder\\"+"a".repeat(150),"text/plain",1,new ByteArrayInputStream(new byte[1]));
        assertThat(f.name()).hasSize(120);
    }
    @Test void missingAndMissingContextHaveExplicitStatuses() {
        assertStatus(404,()->service.delete(UUID.randomUUID(),owner));
        assertStatus(404,()->service.metadata(UUID.randomUUID(),owner));
        var f=upload(); assertStatus(401,()->service.metadata(f.id(),null));
    }
    @Test void failedUploadLeavesNoObjectOrStoredEvent() {
        storage.failPut=true;
        assertStatus(503,this::upload);
        assertThat(storage.objects).isEmpty(); assertThat(events).isEmpty();
        assertThat(files.rows.values()).allMatch(f->f.state()==State.DELETED);
    }
    @Test void failedFinalizationRollsBackMetadataAndOutboxAndRemovesObject() {
        failEvent=true; assertStatus(503,this::upload);
        assertThat(events).isEmpty(); assertThat(storage.objects).isEmpty();
        assertThat(files.rows.values()).allMatch(f->f.state()==State.DELETED);
    }
    @Test void deletionFailureIsRetriedAndRecoveredWithoutDuplicateEvent() {
        var f=upload(); storage.failDelete=true;
        assertThatThrownBy(()->service.delete(f.id(),owner)).isInstanceOf(IllegalStateException.class);
        assertThat(files.rows.get(f.id()).state()).isEqualTo(State.DELETING);
        assertStatus(409,()->service.metadata(f.id(),owner));
        service.recover(); assertThat(storage.objects).containsKey(f.id());
        storage.failDelete=false; service.recover(); service.recover();
        assertThat(storage.objects).isEmpty(); assertThat(events).containsExactly("stored","deleted");
    }
    @Test void stalePendingUploadIsRecoveredWithoutAFalseDeletedFact() {
        UUID id=UUID.randomUUID();
        files.insert(new FileMetadata(id,owner,"pending.txt","text/plain",3,null,State.PENDING,clock.instant().minusSeconds(1000)));
        storage.objects.put(id,new byte[3]);
        assertStatus(409,()->service.delete(id,owner));
        service.recover(); assertThat(storage.objects).isEmpty(); assertThat(events).isEmpty();
    }
    @Test void incompleteStreamAndFailedCleanupRemainRecoverable() {
        storage.failDelete=true;
        assertStatus(400,()->service.upload(owner,"a","text/plain",3,new ByteArrayInputStream(new byte[2])));
        assertThat(files.rows.values()).allMatch(f->f.state()==State.DELETING);
        storage.failDelete=false; service.recover(); assertThat(storage.objects).isEmpty();
    }
    @Test void oversizedActualStreamFailsWithoutExposingAnObject() {
        assertStatus(503,()->service.upload(owner,"a","text/plain",2,new ByteArrayInputStream(new byte[3])));
        assertThat(storage.objects).isEmpty();
    }
    private static void assertStatus(int status,Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(FileFailure.class,e->assertThat(e.status()).isEqualTo(status));
    }
    static final class Store implements ObjectStorage {
        final Map<UUID,byte[]> objects=new HashMap<>(); boolean failPut,failDelete;
        public void put(UUID id,InputStream stream,long size,String type) {
            if(failPut) throw new IllegalStateException("unavailable");
            try { objects.put(id,stream.readAllBytes()); } catch(IOException e) { throw new IllegalStateException(e); }
        }
        public InputStream open(UUID id) { return new ByteArrayInputStream(objects.get(id)); }
        public void delete(UUID id) { if(failDelete) throw new IllegalStateException("unavailable"); objects.remove(id); }
    }
    static final class Memory implements FileMetadataRepository {
        final Map<UUID,FileMetadata> rows=new HashMap<>();
        public void insert(FileMetadata f) { rows.put(f.id(),f); }
        public Optional<FileMetadata> get(UUID id) { return Optional.ofNullable(rows.get(id)); }
        public Optional<FileMetadata> lock(UUID id) { return get(id); }
        public void update(FileMetadata f) { rows.put(f.id(),f); }
        public List<FileMetadata> stale(Instant cutoff,int limit) {
            return rows.values().stream().filter(f->f.state()==State.PENDING||f.state()==State.DELETING).limit(limit).toList();
        }
    }
}
