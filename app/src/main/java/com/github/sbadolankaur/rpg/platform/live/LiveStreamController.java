package com.github.sbadolankaur.rpg.platform.live;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.platform.security.AppUserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@ConditionalOnProperty("features.player-live-view")
class LiveStreamController {
  private final LiveStreams streams;

  LiveStreamController(LiveStreams streams) {
    this.streams = streams;
  }

  @GetMapping(path = "/campaigns/{campaignId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  ResponseEntity<SseEmitter> events(
      @PathVariable UUID campaignId,
      @AuthenticationPrincipal AppUserPrincipal user,
      HttpServletRequest request) {
    var session = request.getSession(false);
    if (user == null || session == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .header("X-Accel-Buffering", "no")
        .body(streams.open(campaignId, user, session.getId()));
  }

  @ExceptionHandler(CampaignException.class)
  ResponseEntity<ProblemDetail> refused(CampaignException failure) {
    HttpStatus status =
        switch (failure.code()) {
          case NOT_FOUND -> HttpStatus.NOT_FOUND;
          case RATE_LIMITED -> HttpStatus.TOO_MANY_REQUESTS;
          default -> throw failure;
        };
    var problem = ProblemDetail.forStatus(status);
    problem.setProperty("code", failure.code().name());
    return ResponseEntity.status(status)
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .cacheControl(CacheControl.noStore())
        .body(problem);
  }
}
