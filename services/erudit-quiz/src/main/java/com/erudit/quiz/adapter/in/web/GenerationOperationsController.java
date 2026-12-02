package com.erudit.quiz.adapter.in.web;

import com.erudit.quiz.application.port.GenerationOperations;
import com.erudit.quiz.openapi.api.GenerationOperationsApi;
import com.erudit.quiz.openapi.model.*;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class GenerationOperationsController implements GenerationOperationsApi {
    private final GenerationOperations operations;
    public GenerationOperationsController(GenerationOperations operations) { this.operations=operations; }
    @Override public ResponseEntity<GenerationOperationResponse> requestQuizGeneration(GenerationOperationRequest request,UUID owner) {
        var result=operations.create(owner,request.getSeed(),request.getSourceText());
        return ResponseEntity.accepted().location(URI.create("/api/v1/ai/quiz-generations/"+result.id())).body(dto(result));
    }
    @Override public ResponseEntity<GenerationOperationResponse> getQuizGeneration(UUID id,UUID owner) { return ResponseEntity.ok(dto(operations.get(id,owner))); }
    private GenerationOperationResponse dto(GenerationOperations.Operation value) {
        return new GenerationOperationResponse(value.id(),GenerationOperationResponse.StatusEnum.fromValue(value.status())).result(value.result()).errorCode(value.errorCode());
    }
}
