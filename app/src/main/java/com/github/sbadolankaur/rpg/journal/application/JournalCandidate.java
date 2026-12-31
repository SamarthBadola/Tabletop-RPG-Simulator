package com.github.sbadolankaur.rpg.journal.application;

import static com.github.sbadolankaur.rpg.journal.application.JournalAudience.invalid;

import java.util.Optional;
import java.util.UUID;

public record JournalCandidate(long sequence, Origin origin, long gameTime) {
  public UUID id() {
    return new UUID(0, sequence);
  }

  public enum Origin {
    SessionStarted("Session started", "The group started a session."),
    SessionEnded("Session ended", "The group ended a session."),
    SceneActivated("Scene changed", "The group entered a scene."),
    CharacterLeveledUp("Character level gained", "A character gained a level."),
    CreatureDied("Creature death", "A creature died during play.");

    private final String title;
    private final String text;

    Origin(String title, String text) {
      this.title = title;
      this.text = text;
    }

    public String title() {
      return title;
    }
  }

  public enum Decision {
    KEEP,
    DISMISS
  }

  public record Review(Decision decision, JournalAudience audience) {
    public Review {
      if (decision == null) throw invalid("decision", "REQUIRED");
      if (decision == Decision.DISMISS && audience.scope() != JournalAudience.Scope.DM)
        throw invalid("audience", "INCORRECT");
    }

    public Optional<JournalEntry.Draft> entryFor(JournalCandidate candidate) {
      if (decision == Decision.DISMISS) return Optional.empty();
      return Optional.of(
          new JournalEntry.Draft(
              JournalEntry.Kind.ENTRY,
              candidate.origin.title,
              candidate.origin.text,
              candidate.gameTime,
              audience,
              null));
    }
  }
}
