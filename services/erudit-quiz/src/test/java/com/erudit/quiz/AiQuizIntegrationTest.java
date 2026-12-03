package com.erudit.quiz;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.erudit.quiz.application.QuizService;
import com.erudit.quiz.application.port.QuizRepository;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
class AiQuizIntegrationTest {
 @Test void manualAuthoringUsesSuppliedQuestionsWithoutRemoteGeneration(){
 var repository=mock(QuizRepository.class);var service=new QuizService(repository);
 service.create("Quiz","Local question",List.of("A","B"),1,"Hint");
 verify(repository).create("Quiz","Local question",List.of("A","B"),1,"Hint");
 assertThatThrownBy(()->service.create("Bad","Question",List.of("A","B"),4,"Hint")).isInstanceOf(IllegalArgumentException.class);
 }
}
