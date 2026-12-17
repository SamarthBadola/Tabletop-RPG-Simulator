package com.github.sbadolankaur.rpg.platform.live;

import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/** Publishes invalidations without passing game data to the live transport. */
@Component
public class EncounterNotifier {
  private final ApplicationEventPublisher publisher;

  EncounterNotifier(ApplicationEventPublisher publisher) {
    this.publisher = publisher;
  }

  public void changed(Scope scope, UUID id, String audience, UUID recipient) {
    publisher.publishEvent(new Change(scope, id, Audience.valueOf(audience), recipient));
  }

  public enum Scope {
    CAMPAIGN,
    ENCOUNTER
  }

  enum Audience {
    DM,
    ALL,
    PLAYERS
  }

  record Change(Scope scope, UUID id, Audience audience, UUID recipient) {
    boolean visibleTo(UUID user, boolean dm) {
      return dm
          || audience == Audience.ALL
          || (audience == Audience.PLAYERS && user.equals(recipient));
    }
  }
}
