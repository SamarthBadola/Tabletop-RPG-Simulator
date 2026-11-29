package com.github.sbadolankaur.rpg.engine.spell;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class SpellBook {
  private SpellBook() {}

  public static int preparationLimit(int level, int abilityModifier, boolean halfCaster) {
    return Math.max(1, (halfCaster ? level / 2 : level) + abilityModifier);
  }

  public static Preparation prepare(
      List<Entry> selection,
      Set<String> eligible,
      Set<String> alwaysPrepared,
      int limit,
      SlotPool slots,
      Long lastLongRest,
      Long lastPreparation,
      boolean waiveTime) {
    if (lastLongRest == null) throw new Rejected(Refusal.INCORRECT);
    if (lastPreparation != null && lastPreparation >= lastLongRest)
      throw new Rejected(Refusal.ALREADY_PREPARED);
    var selected = new LinkedHashSet<String>();
    long seconds = 0;
    for (var entry : selection) {
      if (entry.level() == 0) throw new Rejected(Refusal.INCORRECT);
      if (alwaysPrepared.contains(entry.key())) continue;
      if (!eligible.contains(entry.key()) || !selected.add(entry.key())) {
        throw new Rejected(Refusal.INCORRECT);
      }
      if (!slots.limits().containsKey(entry.level())) throw new Rejected(Refusal.INCORRECT);
      seconds = Math.addExact(seconds, entry.level() * 60L);
    }
    if (selected.size() > limit) throw new Rejected(Refusal.OUT_OF_RANGE);
    return new Preparation(List.copyOf(selected), waiveTime ? 0 : seconds);
  }

  public static Ritual ritual(
      boolean hasRitualFeature, boolean onRitualList, long castingSeconds, boolean interrupted) {
    if (!hasRitualFeature || !onRitualList) throw new Rejected(Refusal.INCORRECT);
    if (castingSeconds <= 0) throw new IllegalArgumentException("Invalid casting time");
    return new Ritual(Math.addExact(castingSeconds, 600), !interrupted);
  }

  public record Entry(String key, int level) {}

  public record Preparation(List<String> spellKeys, long seconds) {
    public Preparation {
      spellKeys = List.copyOf(spellKeys);
    }
  }

  public record Ritual(long seconds, boolean resolves) {}

  public enum Refusal {
    ALREADY_PREPARED,
    INCORRECT,
    OUT_OF_RANGE
  }

  public static final class Rejected extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final Refusal reason;

    Rejected(Refusal reason) {
      super(reason.name());
      this.reason = reason;
    }

    public Refusal reason() {
      return reason;
    }
  }
}
