package com.erudit.notificator.adapter.in.web;
import com.erudit.notificator.application.NotificationDelivery;
import com.erudit.notificator.openapi.api.NotificationAdminApi;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
@RestController @RequiredArgsConstructor
public class DltReplayController implements NotificationAdminApi {
 private final NotificationDelivery delivery;
 @Override public Mono<ResponseEntity<Void>> replayDeadLetterNotification(UUID eventId,ServerWebExchange exchange){
  var headers=exchange.getRequest().getHeaders();
  UUID actor=UUID.fromString(Objects.requireNonNull(headers.getFirst("X-User-Id"),"X-User-Id"));String roles=headers.getFirst("X-User-Roles");
  Set<String> allowed=Set.of("MODERATOR","SUPERVISOR");
  if(roles==null||Arrays.stream(roles.split(",")).map(String::trim).noneMatch(allowed::contains))return Mono.just(ResponseEntity.status(HttpStatus.FORBIDDEN).build());
  return Mono.just(delivery.replay(eventId,actor)?ResponseEntity.accepted().build():ResponseEntity.status(HttpStatus.CONFLICT).build());
 }
}
