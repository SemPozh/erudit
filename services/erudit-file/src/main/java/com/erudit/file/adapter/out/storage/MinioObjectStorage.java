package com.erudit.file.adapter.out.storage;

import com.erudit.file.application.FileFailure;
import com.erudit.file.application.port.ObjectStorage;
import io.minio.*;
import io.minio.errors.ErrorResponseException;
import java.io.InputStream;
import java.util.UUID;
import static com.erudit.file.application.FileFailure.Code.*;

public class MinioObjectStorage implements ObjectStorage {
    private final MinioClient client;
    private final String bucket;
    public MinioObjectStorage(MinioClient client, String bucket) { this.client = client; this.bucket = bucket; }
    public void initialize() {
        try {
            if (!client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build()))
                client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
        } catch (Exception exception) { throw unavailable(); }
    }
    public void put(UUID id, InputStream input, long size, String type) {
        try { client.putObject(PutObjectArgs.builder().bucket(bucket).object(id.toString())
                .stream(input, size, -1).contentType(type).build()); }
        catch (Exception exception) { throw unavailable(); }
    }
    public InputStream open(UUID id) {
        try { return client.getObject(GetObjectArgs.builder().bucket(bucket).object(id.toString()).build()); }
        catch (ErrorResponseException exception) {
            if (exception.errorResponse().code().equals("NoSuchKey")) throw new FileFailure(NOT_FOUND, "File object not found");
            throw unavailable();
        } catch (Exception exception) { throw unavailable(); }
    }
    public void delete(UUID id) {
        try { client.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(id.toString()).build()); }
        catch (Exception exception) { throw unavailable(); }
    }
    private static FileFailure unavailable() { return new FileFailure(UNAVAILABLE, "Object storage is unavailable"); }
}
