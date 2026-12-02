package com.erudit.file;

import com.erudit.file.adapter.out.storage.*;
import com.erudit.file.application.*;
import io.minio.*;
import io.minio.errors.ErrorResponseException;
import io.minio.messages.ErrorResponse;
import java.io.ByteArrayInputStream;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;

class StorageFailureTest {
    @Test void bucketInitializationIsIdempotentAndStorageFailuresAreSanitized() throws Exception {
        var client = mock(MinioClient.class);
        var storage = new MinioObjectStorage(client,"test-bucket");
        when(client.bucketExists(any())).thenReturn(false,true);
        storage.initialize(); storage.initialize();
        verify(client,times(1)).makeBucket(any());
        var exception = new IllegalStateException("secret endpoint");
        when(client.bucketExists(any())).thenThrow(exception);
        unavailable(storage::initialize);
        when(client.putObject(any())).thenThrow(exception);
        unavailable(() -> storage.put(UUID.randomUUID(),new ByteArrayInputStream(new byte[]{1}),1,"image/png"));
        doThrow(exception).when(client).removeObject(any());
        unavailable(() -> storage.delete(UUID.randomUUID()));
        when(client.getObject(any())).thenThrow(exception);
        unavailable(() -> storage.open(UUID.randomUUID()));
    }
    @Test void missingObjectHas404AndOtherS3FailuresHave503() throws Exception {
        var client = mock(MinioClient.class);
        var storage = new MinioObjectStorage(client,"test-bucket");
        var error = mock(ErrorResponse.class);
        var failure = mock(ErrorResponseException.class);
        when(failure.errorResponse()).thenReturn(error);
        when(client.getObject(any())).thenThrow(failure);
        when(error.code()).thenReturn("NoSuchKey");
        assertThatThrownBy(() -> storage.open(UUID.randomUUID())).isInstanceOfSatisfying(FileFailure.class,
                exception -> assertThat(exception.code()).isEqualTo(FileFailure.Code.NOT_FOUND));
        when(error.code()).thenReturn("AccessDenied");
        unavailable(() -> storage.open(UUID.randomUUID()));
    }
    @Test void reconciliationRunsAgainstAnAgeCutoff() {
        var files = mock(FileService.class);
        new FileReconciliation(files).reconcile();
        verify(files).reconcile(any());
    }
    private static void unavailable(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(FileFailure.class, exception -> {
            assertThat(exception.code()).isEqualTo(FileFailure.Code.UNAVAILABLE);
            assertThat(exception.getMessage()).doesNotContain("secret endpoint");
        });
    }
}
