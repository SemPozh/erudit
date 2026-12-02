package com.erudit.quiz.application.port;
import java.util.Map;
import java.util.UUID;

public interface GenerationOperations {
    Operation create(UUID owner,String seed,String text);
    Operation get(UUID id,UUID owner);
    void complete(UUID id,UUID actor,boolean success,Map<String,Object> payload,String errorCode);
    record Operation(UUID id,String status,Map<String,Object> result,String errorCode) { }
}
