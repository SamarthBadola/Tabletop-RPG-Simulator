package com.github.sbadolankaur.rpg.platform.live;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignView.Role;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.platform.account.AccountSettings;
import com.github.sbadolankaur.rpg.platform.live.EncounterNotifier.Change;
import com.github.sbadolankaur.rpg.platform.security.AppUserPrincipal;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.session.SessionRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Component
@ConditionalOnProperty("features.player-live-view")
class LiveStreams {
  private static final int MAX_PER_USER = 5;
  private static final Duration ABSOLUTE_SESSION_LIMIT = Duration.ofDays(14);
  private final Set<Connection> open = new HashSet<>();
  private final ScheduledExecutorService heartbeats = Executors.newSingleThreadScheduledExecutor();
  private final LiveState states;
  private final Campaigns campaigns;
  private final AccountSettings accounts;
  private final SessionRepository<?> sessions;
  private boolean stopping;

  LiveStreams(
      LiveState states,
      Campaigns campaigns,
      AccountSettings accounts,
      SessionRepository<?> sessions) {
    this.states = states;
    this.campaigns = campaigns;
    this.accounts = accounts;
    this.sessions = sessions;
    heartbeats.scheduleWithFixedDelay(this::heartbeat, 15, 15, TimeUnit.SECONDS);
  }

  SseEmitter open(UUID campaign, AppUserPrincipal user, String sessionId) {
    Role role = campaigns.requireMember(campaign, user.getId()).role();
    var connection = new Connection(campaign, user, role, sessionId, new SseEmitter(0L));
    var emitter = connection.emitter();
    emitter.onCompletion(() -> remove(connection));
    emitter.onError(error -> remove(connection));
    emitter.onTimeout(() -> close(connection));
    synchronized (connection) {
      synchronized (open) {
        if (stopping) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        if (open.stream().filter(client -> client.user().getId().equals(user.getId())).count()
            >= MAX_PER_USER) {
          throw new CampaignException(CampaignException.Code.RATE_LIMITED);
        }
        open.add(connection);
      }
      try {
        // Subscribe before reading state so a commit during connect cannot be missed.
        var state = states.current(campaign);
        Object body = role == Role.DM ? state : new LiveState.PlayerState(state.encounterId());
        send(connection, SseEmitter.event().name("state").data(body));
      } catch (RuntimeException error) {
        close(connection);
        throw error;
      }
    }
    return emitter;
  }

  @TransactionalEventListener
  public void changed(Change change) {
    var clients = snapshot();
    if (clients.isEmpty()) return;
    states
        .version(change)
        .ifPresent(
            version -> {
              String scope = change.scope().name().toLowerCase(Locale.ROOT);
              for (Connection client : clients) {
                boolean dm = client.role() == Role.DM;
                if (!client.campaign().equals(version.campaignId())
                    || !change.visibleTo(client.user().getId(), dm)) continue;
                Object body =
                    dm
                        ? new DmChange(scope, change.id(), version.version())
                        : new PlayerChange(scope, change.id());
                synchronized (client) {
                  if (!connected(client)) continue;
                  if (authorized(client)) {
                    send(client, SseEmitter.event().name("changed").data(body));
                  } else {
                    close(client);
                  }
                }
              }
            });
  }

  void heartbeat() {
    for (Connection client : snapshot()) {
      synchronized (client) {
        if (!connected(client)) continue;
        if (authorized(client)) {
          send(client, SseEmitter.event().comment("heartbeat"));
        } else {
          close(client);
        }
      }
    }
  }

  private boolean authorized(Connection client) {
    try {
      var session = sessions.findById(client.sessionId());
      boolean validSession =
          session != null
              && session.getCreationTime().plus(ABSOLUTE_SESSION_LIMIT).isAfter(Instant.now())
              && accounts
                  .currentPrincipal(client.user())
                  .filter(user -> !user.mustChangePassword())
                  .isPresent();
      return validSession
          && campaigns.requireMember(client.campaign(), client.user().getId()).role()
              == client.role();
    } catch (RuntimeException error) {
      return false;
    }
  }

  long activeConnections(UUID campaign) {
    return snapshot().stream().filter(client -> client.campaign().equals(campaign)).count();
  }

  private void send(Connection client, SseEmitter.SseEventBuilder event) {
    try {
      client.emitter().send(event);
    } catch (IOException | IllegalStateException error) {
      // The container owns completion after a write fails.
      remove(client);
    }
  }

  private boolean connected(Connection client) {
    synchronized (open) {
      return open.contains(client);
    }
  }

  private Set<Connection> snapshot() {
    synchronized (open) {
      return Set.copyOf(open);
    }
  }

  private void remove(Connection client) {
    synchronized (open) {
      open.remove(client);
    }
  }

  private void close(Connection client) {
    remove(client);
    try {
      client.emitter().complete();
    } catch (IllegalStateException alreadyClosed) {
      // The client can disconnect between removing it and completing the response.
    }
  }

  // Finish long-lived responses before the web server waits for requests to drain.
  @EventListener(ContextClosedEvent.class)
  @PreDestroy
  void stop() {
    synchronized (open) {
      stopping = true;
    }
    heartbeats.shutdownNow();
    snapshot().forEach(this::close);
  }

  private record Connection(
      UUID campaign, AppUserPrincipal user, Role role, String sessionId, SseEmitter emitter) {}

  private record DmChange(String scope, UUID id, long version) {}

  private record PlayerChange(String scope, UUID id) {}
}
