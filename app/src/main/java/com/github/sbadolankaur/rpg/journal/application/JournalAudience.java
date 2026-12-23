package com.github.sbadolankaur.rpg.journal.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import java.util.List;
import java.util.UUID;

public record JournalAudience(Scope scope, List<UUID> players) {
  public JournalAudience {
    players = players == null ? List.of() : List.copyOf(players);
    if (scope == null) throw invalid("audience", "REQUIRED");
    if (scope == Scope.PLAYERS) {
      if (players.isEmpty()) throw invalid("playerIds", "REQUIRED");
      if (players.stream().distinct().count() != players.size()) {
        throw invalid("playerIds", "INCORRECT");
      }
      players = players.stream().sorted().toList();
    } else if (!players.isEmpty()) {
      throw invalid("playerIds", "INCORRECT");
    }
  }

  public static JournalAudience fromForm(String requested, List<UUID> players) {
    Scope scope =
        switch (requested == null ? "dm-only" : requested) {
          case "dm-only" -> Scope.DM;
          case "all-players" -> Scope.ALL;
          case "named-players" -> Scope.PLAYERS;
          default -> throw invalid("audience", "UNKNOWN_VALUE");
        };
    return new JournalAudience(scope, players);
  }

  static CampaignException invalid(String field, String code) {
    return new CampaignException(new FieldError(field, code));
  }

  public enum Scope {
    DM("dm-only", "DM only"),
    ALL("all-players", "Everyone"),
    PLAYERS("named-players", "Chosen players");

    private final String formValue;
    private final String label;

    Scope(String formValue, String label) {
      this.formValue = formValue;
      this.label = label;
    }

    public String formValue() {
      return formValue;
    }

    public String label() {
      return label;
    }
  }
}
