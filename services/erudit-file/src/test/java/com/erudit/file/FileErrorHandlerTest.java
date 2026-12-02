package com.erudit.file;

import com.erudit.file.adapter.in.web.FileErrorHandler;
import com.erudit.file.application.FileFailure;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class FileErrorHandlerTest {
    @Test void mapsFailuresAndMultipartLimit() {
        var handler = new FileErrorHandler();
        int[] statuses = {400,413,404,403,409,503};
        for (var code : FileFailure.Code.values()) {
            var response = handler.failure(new FileFailure(code,"failure"));
            assertThat(response.getStatusCode().value()).isEqualTo(statuses[code.ordinal()]);
            assertThat(response.getBody().getMessage()).isEqualTo("failure");
        }
        assertThat(handler.tooLarge().getStatusCode().value()).isEqualTo(413);
    }
}
