package com.erudit.quiz.adapter.out.persistence;

import com.erudit.integration.event.*;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.ObjectMapper;

@Component
public class JdbcGenerationOperations implements com.erudit.quiz.application.port.GenerationOperations {
    private final JdbcClient jdbc; private final DomainEventPublisher events; private final ObjectMapper mapper;
    public JdbcGenerationOperations(JdbcClient jdbc,DomainEventPublisher events,ObjectMapper mapper) { this.jdbc=jdbc; this.events=events; this.mapper=mapper; }
    @Transactional public Operation create(UUID owner,String seed,String text) {
        if(owner==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Author context required");
        UUID id=UUID.randomUUID();
        jdbc.sql("INSERT INTO quiz_generations(id,owner_id,status) VALUES(:id,:owner,'PENDING')").param("id",id).param("owner",owner).update();
        events.publish("ai.quiz.requested",id.toString(),"QuizGenerationRequested",1,owner,
                Map.of("operationId",id.toString(),"seed",seed,"sourceText",text));
        return new Operation(id,"PENDING",null,null);
    }
    public Operation get(UUID id,UUID owner) {
        return jdbc.sql("SELECT * FROM quiz_generations WHERE id=:id").param("id",id).query((r,n)->{
            if(!r.getObject("owner_id",UUID.class).equals(owner))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Operation belongs to another author");
            String result=r.getString("result");
            return new Operation(id,r.getString("status"),result==null?null:mapper.readValue(result,Map.class),r.getString("error_code"));
        }).optional().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Operation not found"));
    }
    public void complete(UUID id,UUID actor,boolean success,Map<String,Object> payload,String errorCode) {
        UUID owner=jdbc.sql("SELECT owner_id FROM quiz_generations WHERE id=:id FOR UPDATE").param("id",id).query(UUID.class).optional().orElseThrow();
        if(!owner.equals(actor))throw new IllegalArgumentException("Result owner mismatch");
        jdbc.sql("UPDATE quiz_generations SET status=:status,result=CAST(:result AS jsonb),error_code=:error WHERE id=:id AND status='PENDING'")
                .param("id",id).param("status",success?"COMPLETED":"FAILED")
                .param("result",success?mapper.writeValueAsString(payload):null)
                .param("error",success?null:errorCode).update();
    }
}
