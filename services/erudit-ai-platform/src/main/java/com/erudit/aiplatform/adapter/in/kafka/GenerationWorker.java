package com.erudit.aiplatform.adapter.in.kafka;

import com.erudit.aiplatform.service.GenerationService;
import com.erudit.integration.event.*;
import com.erudit.integration.RequestContext;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
@ConditionalOnProperty(name="erudit.generation.consumer.enabled",havingValue="true")
public final class GenerationWorker {
    private final GenerationService generator; private final Inbox inbox; private final DomainEventPublisher events;
    private final EventJson json; private final KafkaTemplate<String,String> kafka;
    public GenerationWorker(GenerationService generator,Inbox inbox,DomainEventPublisher events,ObjectMapper mapper,KafkaTemplate<String,String> kafka) {
        this.generator=generator; this.inbox=inbox; this.events=events; this.json=new EventJson(mapper); this.kafka=kafka;
    }
    @KafkaListener(topics={"ai.quiz.requested","ai-platform.retry"},groupId="ai-quiz-worker-v1")
    public void receive(ConsumerRecord<String,String> record) {
        EventEnvelope event=null; boolean validRequest=false;
        try {
            event=json.read(record.value());
            if(!event.producer().equals("erudit-quiz") || !event.eventType().equals("QuizGenerationRequested") || event.eventVersion()!=1 || event.actorId()==null)
                throw new IllegalArgumentException("Unsupported generation request");
            UUID id=UUID.fromString(String.valueOf(event.payload().get("operationId")));
            if(!id.toString().equals(record.key()))throw new IllegalArgumentException("Operation key mismatch");
            validRequest=true;
            var request=event;
            RequestContext.withRequestId(event.correlationId(),()->inbox.consume(request.eventId(),"ai-quiz-worker-v1",ignored->{
                var result=generator.quiz(String.valueOf(request.payload().get("seed")),String.valueOf(request.payload().get("sourceText")));
                events.publish("ai.quiz.results",id.toString(),"QuizGenerationCompleted",1,request.actorId(),
                        Map.of("operationId",id.toString(),"question",result.question(),"options",result.options(),"correctOption",result.correctOption()));
            },request));
        } catch(RuntimeException failure) {
            int attempt=attempt(record)+1; boolean terminal=attempt>=4;
            if(!terminal)java.util.concurrent.locks.LockSupport.parkNanos(java.time.Duration.ofMillis(250L*attempt).toNanos());
            // Acknowledgement follows durable broker acceptance; failed routing leaves the source unacked.
            var routed=new ProducerRecord<String,String>(terminal?"ai-platform.dlt":"ai-platform.retry",record.key(),record.value());
            header(routed,"x-retry-attempt",Integer.toString(attempt)); header(routed,"x-original-topic","ai.quiz.requested");
            header(routed,"x-error-class",failure.getClass().getName());
            if(event!=null && event.correlationId()!=null)header(routed,"x-correlation-id",event.correlationId());
            try { kafka.send(routed).get(30,java.util.concurrent.TimeUnit.SECONDS); }
            catch(Exception unavailable) { throw new IllegalStateException("Generation retry routing unavailable",unavailable); }
            if(terminal && validRequest) {
                var request=event;
                RequestContext.withRequestId(event.correlationId(),()->inbox.consume(request.eventId(),"ai-quiz-worker-v1",ignored->
                        events.publish("ai.quiz.results",String.valueOf(request.payload().get("operationId")),"QuizGenerationFailed",1,request.actorId(),
                                Map.of("operationId",request.payload().get("operationId"),"errorCode","AI_GENERATION_FAILED")),request));
            }
        }
    }
    private static void header(ProducerRecord<String,String> record,String name,String value) { record.headers().add(name,value.getBytes(StandardCharsets.UTF_8)); }
    private static int attempt(ConsumerRecord<String,String> record) {
        var header=record.headers().lastHeader("x-retry-attempt");
        try { return header==null?0:Math.min(3,Math.max(0,Integer.parseInt(new String(header.value(),StandardCharsets.UTF_8)))); }
        catch(NumberFormatException error) { return 3; }
    }
}
