package com.github.sbadolankaur.rpg.journal.application;

import static com.github.sbadolankaur.rpg.journal.application.JournalAudience.invalid;

import java.util.UUID;

public record StoryReminder(UUID id, Draft draft, Status status, UUID revealedEntryId) {
  public record Draft(
      Trigger trigger,
      UUID sceneId,
      Long gameTime,
      String note,
      String publicText,
      JournalAudience audience) {
    public Draft {
      if (trigger == null) throw invalid("trigger", "REQUIRED");
      if (trigger == Trigger.TIME && gameTime == null) throw invalid("gameTime", "REQUIRED");
      if (trigger != Trigger.TIME && gameTime != null) throw invalid("gameTime", "INCORRECT");
      if (gameTime != null && gameTime < 0) throw invalid("gameTime", "OUT_OF_RANGE");
      note = JournalEntry.text("note", note, 2000, true);
      publicText = JournalEntry.text("publicText", publicText, 2000, false);
    }
  }

  public enum Trigger {
    ARRIVAL,
    COMBAT_END,
    REST,
    TIME
  }

  public enum Status {
    OPEN,
    LATER,
    REVEALED,
    DISMISSED
  }

  public enum Decision {
    REVEAL,
    LATER,
    DISMISS
  }
}
