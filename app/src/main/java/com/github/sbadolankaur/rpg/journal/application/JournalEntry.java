package com.github.sbadolankaur.rpg.journal.application;

import static com.github.sbadolankaur.rpg.journal.application.JournalAudience.invalid;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class JournalEntry {
  private JournalEntry() {}

  public record Draft(
      Kind kind,
      String title,
      String body,
      Long gameTime,
      JournalAudience audience,
      Status status) {
    public Draft {
      if (kind == null) throw invalid("kind", "REQUIRED");
      title = text("title", title, 120, true);
      body = text("body", body, 20000, false);
      if (gameTime != null && gameTime < 0) throw invalid("gameTime", "OUT_OF_RANGE");
      if (kind == Kind.ENTRY && status != null) throw invalid("status", "INCORRECT");
      if (kind == Kind.QUEST && status == null) status = Status.OPEN;
    }
  }

  public record Player(
      UUID id,
      Kind kind,
      String title,
      String body,
      long gameTime,
      Status status,
      OffsetDateTime createdAt) {}

  public record Dm(
      UUID id,
      Kind kind,
      String title,
      String body,
      long gameTime,
      Status status,
      OffsetDateTime createdAt,
      long sequence,
      JournalAudience audience) {
    public Player playerView() {
      return new Player(id, kind, title, body, gameTime, status, createdAt);
    }
  }

  public record Page(List<?> entries, String nextCursor) {}

  public record Member(UUID id, String username) {}

  public enum Kind {
    ENTRY,
    QUEST
  }

  public enum Status {
    OPEN,
    DONE
  }

  static String text(String field, String value, int limit, boolean required) {
    String text = value == null ? "" : value.strip();
    if (text.isEmpty() && required) throw invalid(field, "REQUIRED");
    if (text.codePointCount(0, text.length()) > limit) throw invalid(field, "TOO_LONG");
    return text;
  }
}
