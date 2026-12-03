package com.erudit.aiplatform;

import com.erudit.aiplatform.adapter.in.kafka.GenerationWorker;
import com.erudit.aiplatform.service.*;
import com.erudit.integration.event.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.assertj.core.api.Assertions.*;

class GenerationWorkerTest {
    final UUID id=UUID.randomUUID(),owner=UUID.randomUUID();
    final GenerationService generator=mock(GenerationService.class);
    final Inbox inbox=mock(Inbox.class);
    final DomainEventPublisher events=mock(DomainEventPublisher.class);
    final KafkaTemplate<String,String> kafka=mock(KafkaTemplate.class);
    final JsonMapper mapper=JsonMapper.builder().findAndAddModules().build();
    final GenerationWorker worker=new GenerationWorker(generator,inbox,events,mapper,kafka);
    GenerationWorkerTest() {
        when(inbox.consume(any(),any(),any(),any())).thenAnswer(call->{
            Consumer<EventEnvelope> effect=call.getArgument(2);effect.accept(call.getArgument(3));return true;
        });
        when(kafka.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(null));
    }
    ConsumerRecord<String,String> record(int attempt) {
        var event=new EventEnvelope(UUID.randomUUID(),"QuizGenerationRequested",1,Instant.now(),"erudit-quiz","correlation-106",owner,
                Map.of("operationId",id.toString(),"seed","Seed","sourceText","Source text for generation"));
        var record=new ConsumerRecord<String,String>("ai.quiz.requested",0,0,id.toString(),new EventJson(mapper).write(event));
        if(attempt>0)record.headers().add("x-retry-attempt",Integer.toString(attempt).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return record;
    }
    @Test void successfulGenerationEmitsResultInInboxEffect() {
        when(generator.quiz(any(),any())).thenReturn(new GenerationProvider.QuizResult("Question",List.of("A","B"),1));
        worker.receive(record(0));verify(events).publish(eq("ai.quiz.results"),eq(id.toString()),eq("QuizGenerationCompleted"),eq(1),eq(owner),any());
        verifyNoInteractions(kafka);
    }
    @Test void retriesProviderFailureAndEmitsTerminalFailureWithDiagnosticHeaders() {
        when(generator.quiz(any(),any())).thenThrow(new GenerationException("AI_TIMEOUT","Timeout"));
        worker.receive(record(0));
        verify(kafka).send(argThat((ProducerRecord<String,String> r)->r.topic().equals("ai-platform.retry")&&r.headers().lastHeader("x-error-class")!=null));
        verifyNoInteractions(events);
        worker.receive(record(3));
        verify(kafka).send(argThat((ProducerRecord<String,String> r)->r.topic().equals("ai-platform.dlt")&&r.headers().lastHeader("x-correlation-id")!=null));
        verify(events).publish(eq("ai.quiz.results"),eq(id.toString()),eq("QuizGenerationFailed"),eq(1),eq(owner),any());
    }
    @Test void routingFailureLeavesSourceUnacknowledgedAndMalformedMessagesAreRouted() {
        worker.receive(new ConsumerRecord<>("ai.quiz.requested",0,0,"bad","invalid json"));
        verify(kafka).send(any(ProducerRecord.class));
        doReturn(CompletableFuture.failedFuture(new IllegalStateException("broker down"))).when(kafka).send(any(ProducerRecord.class));
        assertThatThrownBy(()->worker.receive(new ConsumerRecord<>("ai.quiz.requested",0,0,"bad","invalid json")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("routing unavailable");
    }
}
