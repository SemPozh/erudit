package com.erudit.user;
import static org.assertj.core.api.Assertions.*;
import com.erudit.user.domain.UserSettings;
import com.erudit.user.adapter.out.persistence.UserRepository;
import com.erudit.user.adapter.out.persistence.SocialRepository;
import java.nio.file.*;import java.time.OffsetDateTime;
import org.junit.jupiter.api.*;import org.springframework.jdbc.core.simple.JdbcClient;import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.*;import org.testcontainers.postgresql.PostgreSQLContainer;
@Testcontainers class UserRepositoryTestcontainersTest {
 @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17-alpine");static UserRepository repository;static SocialRepository social;
 @BeforeAll static void setup()throws Exception{var jdbc=JdbcClient.create(new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword()));for(String file:java.util.List.of("V1__users.sql","V2__friends_and_devices.sql","V3__authentication.sql","V4__correct_seed_password.sql"))for(String sql:Files.readString(Path.of("src/main/resources/db/migration/"+file)).split(";"))if(!sql.isBlank())jdbc.sql(sql).update();repository=new UserRepository(jdbc);social=new SocialRepository(jdbc);}
 @Test void documentedSeedCredentialsWorkAfterMigrationsAndDemoFixtures() throws Exception {
  try(var connection=java.sql.DriverManager.getConnection(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword())) {
   org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(connection,
       new org.springframework.core.io.FileSystemResource("src/main/resources/db/demo/R__demo_fixtures.sql"));
  }
  var encoder=new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder();
  for(String email:java.util.List.of("demo@erudit.local","friend@erudit.local","pending@erudit.local")) {
   var credentials=repository.credentials(email).orElseThrow();
   assertThat(encoder.matches("password",credentials.passwordHash())).as(email).isTrue();
   assertThat(encoder.matches("incorrect",credentials.passwordHash())).as(email).isFalse();
  }
  assertThat(repository.credentials("demo@erudit.local").orElseThrow().user().role()).isEqualTo("SUPERVISOR");
 }
 @Test void seedPasswordCorrectionPreservesAnAlreadyChangedPassword() throws Exception {
  var jdbc=JdbcClient.create(new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword()));
  var original=repository.credentials("demo@erudit.local").orElseThrow().passwordHash();
  var changed=new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode("changed-by-owner");
  try {
   jdbc.sql("UPDATE users SET password_hash=:hash WHERE email='demo@erudit.local'").param("hash",changed).update();
   try(var connection=java.sql.DriverManager.getConnection(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword())) {
    org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(connection,
        new org.springframework.core.io.FileSystemResource("src/main/resources/db/migration/V4__correct_seed_password.sql"));
   }
   assertThat(repository.credentials("demo@erudit.local").orElseThrow().passwordHash()).isEqualTo(changed);
  } finally {
   jdbc.sql("UPDATE users SET password_hash=:hash WHERE email='demo@erudit.local'").param("hash",original).update();
  }
 }
 @Test void coversCrudSearchVerificationAndSettings(){var user=repository.create("new@example.com","New","hash","LEARNER","token",OffsetDateTime.now().plusHours(1));assertThat(repository.get(user.id())).isPresent();assertThat(repository.credentials("NEW@example.com")).get().extracting(v->v.passwordHash()).isEqualTo("hash");assertThat(repository.search("New",0,20)).hasSize(1);assertThat(repository.count("New")).isOne();assertThat(repository.verify("token")).isTrue();assertThat(repository.update(user.id(),"Updated").displayName()).isEqualTo("Updated");assertThat(repository.settings(user.id()).locale()).isEqualTo("ru");assertThat(repository.save(new UserSettings(user.id(),"en",20)).dailyGoal()).isEqualTo(20);repository.delete(user.id());assertThat(repository.get(user.id())).isEmpty();}
 @Test void coversIdempotentFriendsAndDevices(){var a=repository.create("a@example.com","A","hash","LEARNER","a",OffsetDateTime.now().plusHours(1));var b=repository.create("b@example.com","B","hash","LEARNER","b",OffsetDateTime.now().plusHours(1));var request=social.request(a.id(),b.id());assertThat(social.request(a.id(),b.id())).isEqualTo(request);social.decide(b.id(),request,true);assertThat(social.friends(a.id(),0,20)).hasSize(1);var device=social.saveDevice(a.id(),"push-token-a","ANDROID");assertThat(social.saveDevice(a.id(),"push-token-a","ANDROID").id()).isEqualTo(device.id());assertThat(social.internal(a.id()).deviceIds()).contains(device.id());social.revokeDevice(a.id(),device.id());social.remove(a.id(),b.id());}
}
