package com.erudit.quiz.adapter.out.http;
import com.erudit.quiz.application.port.CompetitionParticipants;
import com.erudit.user.client.UserClient;
import com.erudit.integration.ResilientExecutor;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.util.UUID;
import org.springframework.stereotype.Component;
import lombok.RequiredArgsConstructor;
@Component @RequiredArgsConstructor
public class QuizRemoteAdapter implements CompetitionParticipants {
    private final UserClient users;
    private final CircuitBreakerRegistry breakers;
    public boolean active(UUID user) {
        return ResilientExecutor.execute(breakers.circuitBreaker("internal"),()->users.get(user).active(),()->false);
    }
}
