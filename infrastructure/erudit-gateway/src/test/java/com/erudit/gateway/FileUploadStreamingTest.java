package com.erudit.gateway;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import static org.assertj.core.api.Assertions.*;

class FileUploadStreamingTest {
    @Test void forwardsChunksIncrementallyAndStopsBeforeOverflowingChunk() {
        var buffers = DefaultDataBufferFactory.sharedInstance;
        var body = Flux.just(buffers.wrap(new byte[20]), buffers.wrap(new byte[20]));
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.post("/api/v1/files").body(body));
        var consumed = new AtomicInteger();
        assertThatThrownBy(() -> new RequestBodyLimitFilter(32).filter(exchange,
                forwarded -> forwarded.getRequest().getBody().doOnNext(chunk -> {
                    consumed.incrementAndGet(); org.springframework.core.io.buffer.DataBufferUtils.release(chunk);
                }).then()).block()).isInstanceOfSatisfying(ResponseStatusException.class,
                        failure -> assertThat(failure.getStatusCode().value()).isEqualTo(413));
        assertThat(consumed.get()).isEqualTo(1);
    }
    @Test void acceptsEmptyAndExactLimitFileBodies() {
        for (int size : new int[]{0,32}) {
            var exchange = MockServerWebExchange.from(MockServerHttpRequest.post("/api/v1/files")
                    .body(Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(new byte[size]))));
            new RequestBodyLimitFilter(32).filter(exchange,
                    forwarded -> forwarded.getRequest().getBody().doOnNext(org.springframework.core.io.buffer.DataBufferUtils::release).then()).block();
        }
    }
}
