package com.erudit.file;

import com.erudit.file.adapter.out.storage.MinioStorage;
import com.erudit.file.application.FileFailure;
import io.minio.*;
import java.io.InputStream;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class StorageAdapterTest {
    @Test void initializesAndDoesNotRecreateAnExistingBucket() throws Exception {
        var client=mock(MinioClient.class); var storage=new MinioStorage(client,"files");
        storage.initialize(); verify(client).makeBucket(any());
        when(client.bucketExists(any())).thenReturn(true); storage.initialize(); verify(client,times(1)).makeBucket(any());
    }
    @Test void convertsInfrastructureFailuresToSafeUnavailableErrors() throws Exception {
        var client=mock(MinioClient.class); var storage=new MinioStorage(client,"files");
        when(client.bucketExists(any())).thenThrow(new RuntimeException("secret endpoint"));
        assertUnavailable(storage::initialize);
        when(client.putObject(any())).thenThrow(new RuntimeException("secret credentials"));
        assertUnavailable(()->storage.put(UUID.randomUUID(),InputStream.nullInputStream(),1,"text/plain"));
        when(client.getObject(any())).thenThrow(new RuntimeException("secret endpoint"));
        assertUnavailable(()->storage.open(UUID.randomUUID()));
        doThrow(new RuntimeException("secret endpoint")).when(client).removeObject(any());
        assertUnavailable(()->storage.delete(UUID.randomUUID()));
    }
    private void assertUnavailable(Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(FileFailure.class,e->{
            assertThat(e.status()).isEqualTo(503); assertThat(e.getMessage()).doesNotContain("secret");
        });
    }
}
