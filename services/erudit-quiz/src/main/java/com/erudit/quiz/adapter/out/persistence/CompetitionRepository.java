package com.erudit.quiz.adapter.out.persistence;import com.erudit.quiz.domain.CompetitionModels.*;import java.util.*;import lombok.RequiredArgsConstructor;import org.springframework.jdbc.core.simple.JdbcClient;import org.springframework.stereotype.Repository;
@Repository @RequiredArgsConstructor public class CompetitionRepository implements com.erudit.quiz.application.port.CompetitionRepository {private final JdbcClient jdbc; private final com.erudit.integration.event.DomainEventPublisher events;
 public Competition create(String title,UUID owner){var v=new Competition(UUID.randomUUID(),title,owner,"ACTIVE");jdbc.sql("INSERT INTO competitions(id,title,owner_id) VALUES(:id,:title,:owner)").param("id",v.id()).param("title",title).param("owner",owner).update();join(v.id(),owner);return v;}
 public void invite(UUID competition,UUID user,UUID actor){int inserted=jdbc.sql("INSERT INTO competition_invites(competition_id,user_id,invited_by) VALUES(:competition,:user,:actor) ON CONFLICT DO NOTHING").param("competition",competition).param("user",user).param("actor",actor).update();if(inserted==1)events.publish("quiz.events",competition.toString(),"CompetitionInvited",1,actor,Map.of("userId",user.toString(),"competitionId",competition.toString()));}
 public void finish(UUID id,UUID actor){
 var owner=jdbc.sql("SELECT owner_id FROM competitions WHERE id=:id FOR UPDATE").param("id",id).query(UUID.class).optional().orElseThrow(()->new IllegalArgumentException("Competition not found"));
 if(!owner.equals(actor))throw new IllegalArgumentException("Only the competition owner can finish it");
 if(jdbc.sql("UPDATE competitions SET status='FINISHED' WHERE id=:id AND status='ACTIVE'").param("id",id).update()==1)
 events.publish("quiz.events",id.toString(),"CompetitionFinished",1,actor,Map.of("competitionId",id.toString(),"ownerId",owner.toString()));
 }
 public void join(UUID competition,UUID user){jdbc.sql("INSERT INTO competition_members(competition_id,user_id) VALUES(:competition,:user) ON CONFLICT DO NOTHING").param("competition",competition).param("user",user).update();}
 public List<Rating> leaderboard(UUID competition){return ratings("WHERE competition_id=:id",competition);}
 public List<Rating> ratings(String period){String filter=switch(period){case "WEEK"->"WHERE joined_at>=now()-interval '7 days'";case "MONTH"->"WHERE joined_at>=now()-interval '30 days'";default->"";};return ratings(filter,null);}
 private List<Rating> ratings(String filter,UUID id){var query=jdbc.sql("SELECT user_id,sum(score) score,row_number() over(ORDER BY sum(score) DESC,user_id) position FROM competition_members "+filter+" GROUP BY user_id ORDER BY position LIMIT 50");if(id!=null)query=query.param("id",id);return query.query((r,n)->new Rating(r.getObject("user_id",UUID.class),r.getInt("score"),r.getInt("position"))).list();}
}
