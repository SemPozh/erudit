package com.erudit.file.adapter.out.storage;

import com.erudit.file.application.FileFailure;
import com.erudit.file.application.port.ObjectStorage;
import io.minio.*;
import io.minio.errors.ErrorResponseException;
import java.io.InputStream;
import java.util.UUID;

public final class MinioStorage implements ObjectStorage {
    private final MinioClient client;
    private final String bucket;
    public MinioStorage(MinioClient client,String bucket) { this.client=client; this.bucket=bucket; }
    public void initialize() {
        try {
            if (!client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build())) {
                try { client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build()); }
                catch(ErrorResponseException error) {
                    if (!SetHolder.EXISTS.contains(error.errorResponse().code())) throw error;
                }
            }
        } catch(Exception error) { throw unavailable(); }
    }
    public void put(UUID id,InputStream source,long size,String type) {
        try { client.putObject(PutObjectArgs.builder().bucket(bucket).object(id.toString())
                .stream(source,size,5*1024*1024).contentType(type).build()); }
        catch(Exception error) { throw unavailable(); }
    }
    public InputStream open(UUID id) {
        try { return client.getObject(GetObjectArgs.builder().bucket(bucket).object(id.toString()).build()); }
        catch(ErrorResponseException error) {
            if("NoSuchKey".equals(error.errorResponse().code())) throw new FileFailure(404,"File object not found");
            throw unavailable();
        } catch(Exception error) { throw unavailable(); }
    }
    public void delete(UUID id) {
        try { client.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(id.toString()).build()); }
        catch(Exception error) { throw unavailable(); }
    }
    private static FileFailure unavailable() { return new FileFailure(503,"Object storage is temporarily unavailable"); }
    private static final class SetHolder {
        static final java.util.Set<String> EXISTS=java.util.Set.of("BucketAlreadyOwnedByYou","BucketAlreadyExists");
    }
}
