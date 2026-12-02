package com.erudit.quiz;
import static org.assertj.core.api.Assertions.*;
import com.erudit.quiz.domain.Assessment.*;import com.erudit.quiz.adapter.out.persistence.AssessmentRepository;
import com.erudit.quiz.adapter.out.persistence.QuizRepository;
import com.erudit.quiz.adapter.out.persistence.CompetitionRepository;
import java.nio.file.*;import java.util.UUID;
import org.junit.jupiter.api.*;import org.springframework.jdbc.core.simple.JdbcClient;import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.*;import org.testcontainers.postgresql.PostgreSQLContainer;
@Testcontainers class AssessmentRepositoryTestcontainersTest {
 @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17-alpine");static final com.erudit.integration.event.DomainEventPublisher events=org.mockito.Mockito.mock(com.erudit.integration.event.DomainEventPublisher.class);
 @BeforeEach void resetEvents(){org.mockito.Mockito.reset(events);}
 static AssessmentRepository repository;static QuizRepository quizzes;static CompetitionRepository competitions;
 @BeforeAll static void setup()throws Exception{var jdbc=JdbcClient.create(new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword()));for(String file:java.util.List.of("V1__assessment.sql","V2__quizzes.sql","V3__competitions.sql"))for(String sql:Files.readString(Path.of("src/main/resources/db/migration/"+file)).split(";"))if(!sql.isBlank())jdbc.sql(sql).update();repository=new AssessmentRepository(jdbc,events);quizzes=new QuizRepository(jdbc,events);competitions=new CompetitionRepository(jdbc,events);}
 @Test void coversAssessmentAndProgramPersistence(){UUID user=UUID.randomUUID();assertThat(repository.questions()).hasSize(2);var started=repository.start(user);assertThat(repository.session(started.id())).isPresent();var done=repository.finish(new Session(started.id(),user,"COMPLETED",2,"ADVANCED"));assertThat(done.score()).isEqualTo(2);repository.saveProgram(new Program(user,"ADVANCED",0));assertThat(repository.program(user)).contains(new Program(user,"ADVANCED",0));assertThatThrownBy(()->repository.finish(done)).isInstanceOf(IllegalStateException.class);}
 @Test void coversDailyAttemptsHintsAndIdempotentSubmit(){UUID user=UUID.randomUUID();var daily=quizzes.daily();assertThat(quizzes.list()).contains(daily);var attempt=quizzes.start(daily.id(),user);assertThat(quizzes.hint(attempt).hintsUsed()).isOne();var done=quizzes.finish(quizzes.attempt(attempt.id()),1);assertThat(done.score()).isOne();assertThatThrownBy(()->quizzes.finish(done,1)).isInstanceOf(IllegalStateException.class);assertThat(quizzes.create("Generated","Q",java.util.List.of("A","B"),0,"H").title()).isEqualTo("Generated");}
 @Test void competitionFinishChecksOwnerAndEmitsOnlyOnce(){
 UUID owner=UUID.randomUUID();var competition=competitions.create("Finish test",owner);
 assertThatThrownBy(()->competitions.finish(competition.id(),UUID.randomUUID())).isInstanceOf(IllegalArgumentException.class);
 competitions.finish(competition.id(),owner);competitions.finish(competition.id(),owner);
 org.mockito.Mockito.verify(events).publish(org.mockito.ArgumentMatchers.eq("quiz.events"),org.mockito.ArgumentMatchers.eq(competition.id().toString()),org.mockito.ArgumentMatchers.eq("CompetitionFinished"),org.mockito.ArgumentMatchers.eq(1),org.mockito.ArgumentMatchers.eq(owner),org.mockito.ArgumentMatchers.any());
 org.mockito.Mockito.verifyNoMoreInteractions(events);
 }
 @Test void coversCompetitionMembersInvitesAndPeriodRatings(){UUID owner=UUID.randomUUID(),friend=UUID.randomUUID();var competition=competitions.create("Test",owner);competitions.invite(competition.id(),friend,owner);competitions.invite(competition.id(),friend,owner);competitions.join(competition.id(),friend);assertThat(competitions.leaderboard(competition.id())).hasSize(2);assertThat(competitions.ratings("WEEK")).hasSizeGreaterThanOrEqualTo(2);}
}
