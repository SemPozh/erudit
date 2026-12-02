package com.erudit.quiz.adapter.in.kafka;

import com.erudit.quiz.application.port.GenerationOperations;
import com.erudit.integration.event.*;
import com.erudit.integration.RequestContext;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
@ConditionalOnProperty(name="erudit.generation.consumer.enabled",havingValue="true")
public final class GenerationResults {
    private final GenerationOperations operations; private final Inbox inbox; private final EventJson json;
    public GenerationResults(GenerationOperations operations,Inbox inbox,ObjectMapper mapper) { this.operations=operations; this.inbox=inbox; json=new EventJson(mapper); }
    @KafkaListener(topics="ai.quiz.results",groupId="quiz-generation-results-v1")
    public void receive(String body) {
        var event=json.read(body);
        if(!event.producer().equals("erudit-ai-platform") || event.eventVersion()!=1 ||
                !java.util.Set.of("QuizGenerationCompleted","QuizGenerationFailed").contains(event.eventType()))throw new IllegalArgumentException("Unsupported generation result");
        java.util.UUID id=java.util.UUID.fromString(String.valueOf(event.payload().get("operationId")));
        RequestContext.withRequestId(event.correlationId(),()->inbox.consume(event.eventId(),"quiz-generation-results-v1",ignored->operations.complete(id,event.actorId(),event.eventType().equals("QuizGenerationCompleted"),event.payload(),String.valueOf(event.payload().get("errorCode"))),event));
    }
}
