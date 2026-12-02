package com.erudit.gateway;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.*;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import static org.assertj.core.api.Assertions.*;

class FileStreamingLimitTest {
    @Test void forwardsChunksBeforeCompletionAndStopsAtLimit() {
        var factory=DefaultDataBufferFactory.sharedInstance;
        var received=new AtomicInteger();
        var body=Flux.defer(()->Flux.just(factory.wrap(new byte[4]),factory.wrap(new byte[4])));
        var exchange=MockServerWebExchange.from(MockServerHttpRequest.post("/api/v1/files").body(body));
        var filter=new RequestBodyLimitFilter(6);
        assertThatThrownBy(()->filter.filter(exchange,next->next.getRequest().getBody().doOnNext(buffer->{
            received.addAndGet(buffer.readableByteCount()); DataBufferUtils.release(buffer);
        }).then()).block()).isInstanceOf(ResponseStatusException.class);
        assertThat(received.get()).isEqualTo(4);
    }
    @Test void streamsAllChunksWhenWithinLimit() {
        var factory=DefaultDataBufferFactory.sharedInstance;
        var received=new AtomicInteger();
        var exchange=MockServerWebExchange.from(MockServerHttpRequest.post("/api/v1/files")
                .body(Flux.just(factory.wrap(new byte[4]),factory.wrap(new byte[4]))));
        new RequestBodyLimitFilter(8).filter(exchange,next->next.getRequest().getBody().doOnNext(buffer->{
            received.addAndGet(buffer.readableByteCount()); DataBufferUtils.release(buffer);
        }).then()).block();
        assertThat(received.get()).isEqualTo(8);
    }
}
