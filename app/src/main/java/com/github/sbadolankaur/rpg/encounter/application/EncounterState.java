package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.engine.affliction.Breath;
import com.github.sbadolankaur.rpg.engine.combat.BardicInspiration;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth.DeathMode;
import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import com.github.sbadolankaur.rpg.engine.combat.TurnBudget;
import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.light.LightLevel;
import com.github.sbadolankaur.rpg.engine.spell.SpellTurn;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class EncounterState {
  private EncounterState() {}

  public enum Phase {
    SETUP,
    INITIATIVE,
    ACTIVE,
    FINISHED
  }

  public record Table(
      UUID id,
      UUID campaign,
      String name,
      Phase phase,
      int round,
      UUID acting,
      TurnBudget budget,
      long version,
      boolean inLair,
      UUID mapId) {
    public Table(
        UUID id,
        UUID campaign,
        String name,
        Phase phase,
        int round,
        UUID acting,
        TurnBudget budget,
        long version) {
      this(id, campaign, name, phase, round, acting, budget, version, false);
    }

    public Table(
        UUID id,
        UUID campaign,
        String name,
        Phase phase,
        int round,
        UUID acting,
        TurnBudget budget,
        long version,
        boolean inLair) {
      this(id, campaign, name, phase, round, acting, budget, version, inLair, null);
    }

    public Table map(UUID id) {
      return new Table(this.id, campaign, name, phase, round, acting, budget, version, inLair, id);
    }

    public boolean lairTurn() {
      return phase == Phase.ACTIVE && acting == null && inLair;
    }

    public Table position(Phase phase, int round, UUID acting, TurnBudget budget) {
      return new Table(id, campaign, name, phase, round, acting, budget, version, inLair, mapId);
    }
  }

  public record Entry(
      UUID id,
      UUID character,
      String monster,
      int ordinal,
      Integer initiative,
      Integer tie,
      Tactics tactics,
      Vitals npcVitals,
      MonsterState state,
      Breath breath,
      boolean underwater,
      LightLevel lightOverride,
      Cell position) {
    private static final int REMOVED = Integer.MAX_VALUE;

    public Entry {
      if (state == null) state = MonsterState.NONE;
      if (breath == null) breath = Breath.NORMAL;
    }

    public Entry(
        UUID id,
        UUID character,
        String monster,
        int ordinal,
        Integer initiative,
        Integer tie,
        Tactics tactics,
        Vitals npcVitals) {
      this(id, character, monster, ordinal, initiative, tie, tactics, npcVitals, null);
    }

    public Entry(
        UUID id,
        UUID character,
        String monster,
        int ordinal,
        Integer initiative,
        Integer tie,
        Tactics tactics,
        Vitals npcVitals,
        MonsterState state) {
      this(
          id,
          character,
          monster,
          ordinal,
          initiative,
          tie,
          tactics,
          npcVitals,
          state,
          Breath.NORMAL,
          false,
          null,
          null);
    }

    public Entry lightOverride(LightLevel next) {
      return new Entry(
          id,
          character,
          monster,
          ordinal,
          initiative,
          tie,
          tactics,
          npcVitals,
          state,
          breath,
          underwater,
          next,
          position);
    }

    public Entry breath(Breath next) {
      return new Entry(
          id,
          character,
          monster,
          ordinal,
          initiative,
          tie,
          tactics,
          npcVitals,
          state,
          next,
          underwater,
          lightOverride,
          position);
    }

    public Entry underwater(boolean next) {
      return new Entry(
          id,
          character,
          monster,
          ordinal,
          initiative,
          tie,
          tactics,
          npcVitals,
          state,
          breath,
          next,
          lightOverride,
          position);
    }

    public Entry position(Cell next) {
      return new Entry(
          id,
          character,
          monster,
          ordinal,
          initiative,
          tie,
          tactics,
          npcVitals,
          state,
          breath,
          underwater,
          lightOverride,
          next);
    }

    public boolean present() {
      return tactics.firstRound() != REMOVED;
    }

    Entry removed() {
      return tactics(tactics.assigned(REMOVED));
    }

    public Entry initiative(Integer next, Integer tie) {
      return new Entry(
          id,
          character,
          monster,
          ordinal,
          next,
          tie,
          tactics,
          npcVitals,
          state,
          breath,
          underwater,
          lightOverride,
          position);
    }

    public Entry tactics(Tactics next) {
      return new Entry(
          id,
          character,
          monster,
          ordinal,
          initiative,
          tie,
          next,
          npcVitals,
          state,
          breath,
          underwater,
          lightOverride,
          position);
    }

    public Entry vitals(Vitals next) {
      return new Entry(
          id,
          character,
          monster,
          ordinal,
          initiative,
          tie,
          tactics,
          next,
          state,
          breath,
          underwater,
          lightOverride,
          position);
    }

    public Entry state(MonsterState next) {
      return new Entry(
          id,
          character,
          monster,
          ordinal,
          initiative,
          tie,
          tactics,
          npcVitals,
          next,
          breath,
          underwater,
          lightOverride,
          position);
    }
  }

  /**
   * What a monster carries beyond hit points and conditions (Ruleset Specification 12.4 to 12.6):
   * its form, its legendary action points, who decides for it, whether a spell created it, the
   * trait flags, and the limited-use abilities it has spent.
   */
  public record MonsterState(
      String form,
      int legendaryPoints,
      UUID controller,
      boolean created,
      boolean regenSuppressed,
      boolean dyingByTrait,
      boolean inSunlight,
      Map<String, Integer> spent,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          Boolean sunlightOverride) {
    public static final MonsterState NONE =
        new MonsterState(null, 0, null, false, false, false, false, Map.of(), null);

    public MonsterState {
      if (legendaryPoints < 0) throw new IllegalArgumentException("Negative legendary points");
      spent = spent == null ? Map.of() : Map.copyOf(spent);
    }

    public MonsterState form(String next) {
      return new MonsterState(
          next,
          legendaryPoints,
          controller,
          created,
          regenSuppressed,
          dyingByTrait,
          inSunlight,
          spent,
          sunlightOverride);
    }

    public MonsterState created(boolean next, UUID by) {
      return new MonsterState(
          form,
          legendaryPoints,
          by,
          next,
          regenSuppressed,
          dyingByTrait,
          inSunlight,
          spent,
          sunlightOverride);
    }

    public MonsterState legendaryPoints(int next) {
      return new MonsterState(
          form,
          next,
          controller,
          created,
          regenSuppressed,
          dyingByTrait,
          inSunlight,
          spent,
          sunlightOverride);
    }

    public MonsterState regenSuppressed(boolean next) {
      return new MonsterState(
          form,
          legendaryPoints,
          controller,
          created,
          next,
          dyingByTrait,
          inSunlight,
          spent,
          sunlightOverride);
    }

    public MonsterState dyingByTrait(boolean next) {
      return new MonsterState(
          form,
          legendaryPoints,
          controller,
          created,
          regenSuppressed,
          next,
          inSunlight,
          spent,
          sunlightOverride);
    }

    public MonsterState inSunlight(boolean next) {
      return new MonsterState(
          form,
          legendaryPoints,
          controller,
          created,
          regenSuppressed,
          dyingByTrait,
          next,
          spent,
          next);
    }

    public MonsterState sunlightFromMap() {
      return new MonsterState(
          form,
          legendaryPoints,
          controller,
          created,
          regenSuppressed,
          dyingByTrait,
          false,
          spent,
          null);
    }

    public MonsterState spent(String key, int uses) {
      var next = new java.util.HashMap<>(spent);
      if (uses <= 0) next.remove(key);
      else next.put(key, uses);
      return new MonsterState(
          form,
          legendaryPoints,
          controller,
          created,
          regenSuppressed,
          dyingByTrait,
          inSunlight,
          next,
          sunlightOverride);
    }

    public int spent(String key) {
      return spent.getOrDefault(key, 0);
    }
  }

  public record SightRuling(
      UUID sceneId,
      com.github.sbadolankaur.rpg.engine.vision.SightState override,
      boolean tremorConfirmed) {}

  public record Tactics(
      int firstRound,
      int lastTurn,
      boolean surprised,
      boolean dodging,
      boolean hidden,
      boolean reactionAvailable,
      boolean deathSaveDue,
      UUID helping,
      UUID helpedTarget,
      String readied,
      List<Condition> conditions,
      DeathMode deathMode,
      Stealth stealth,
      SpellTurn spellTurn,
      List<CombatSpellcasting.PendingSpell> pendingSpells,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
          Map<UUID, SightRuling> sightRulings) {
    public Tactics {
      conditions = List.copyOf(conditions);
      if (spellTurn == null) spellTurn = SpellTurn.start();
      pendingSpells = pendingSpells == null ? List.of() : List.copyOf(pendingSpells);
      sightRulings = sightRulings == null ? Map.of() : Map.copyOf(sightRulings);
    }

    public static Tactics initial(int firstRound, boolean surprised, List<Condition> conditions) {
      return new Tactics(
          firstRound,
          0,
          surprised,
          false,
          false,
          true,
          false,
          null,
          null,
          null,
          conditions,
          null,
          null,
          SpellTurn.start(),
          List.of(),
          Map.of());
    }

    public Tactics start(int round) {
      return new Tactics(
          firstRound,
          round,
          surprised,
          false,
          hidden,
          true,
          false,
          null,
          null,
          null,
          conditions,
          deathMode,
          stealth,
          SpellTurn.start(),
          pendingSpells,
          sightRulings);
    }

    public Tactics end() {
      return new Tactics(
          firstRound,
          lastTurn,
          false,
          dodging,
          hidden,
          reactionAvailable,
          deathSaveDue,
          helping,
          helpedTarget,
          readied,
          conditions,
          deathMode,
          stealth,
          spellTurn,
          pendingSpells,
          sightRulings);
    }

    public Tactics flags(
        boolean dodging, boolean hidden, UUID helping, UUID target, String readied) {
      return new Tactics(
          firstRound,
          lastTurn,
          surprised,
          dodging,
          hidden,
          reactionAvailable,
          deathSaveDue,
          helping,
          target,
          readied,
          conditions,
          deathMode,
          hidden == this.hidden ? stealth : null,
          spellTurn,
          pendingSpells,
          sightRulings);
    }

    public Tactics assigned(int round) {
      return new Tactics(
          round,
          lastTurn,
          surprised,
          dodging,
          hidden,
          reactionAvailable,
          deathSaveDue,
          helping,
          helpedTarget,
          readied,
          conditions,
          deathMode,
          stealth,
          spellTurn,
          pendingSpells,
          sightRulings);
    }

    public Tactics retainLastTurn(int previous) {
      return new Tactics(
          firstRound,
          previous,
          surprised,
          dodging,
          hidden,
          reactionAvailable,
          deathSaveDue,
          helping,
          helpedTarget,
          readied,
          conditions,
          deathMode,
          stealth,
          spellTurn,
          pendingSpells,
          sightRulings);
    }

    public Tactics spendReaction() {
      if (!reactionAvailable) throw new IllegalStateException("No reaction available");
      return new Tactics(
          firstRound,
          lastTurn,
          surprised,
          dodging,
          hidden,
          false,
          deathSaveDue,
          helping,
          helpedTarget,
          readied,
          conditions,
          deathMode,
          stealth,
          spellTurn,
          pendingSpells,
          sightRulings);
    }

    public Tactics deathSave(boolean due) {
      return new Tactics(
          firstRound,
          lastTurn,
          surprised,
          dodging,
          hidden,
          reactionAvailable,
          due,
          helping,
          helpedTarget,
          readied,
          conditions,
          deathMode,
          stealth,
          spellTurn,
          pendingSpells,
          sightRulings);
    }

    public Tactics conditions(List<Condition> next) {
      return new Tactics(
          firstRound,
          lastTurn,
          surprised,
          dodging,
          hidden,
          reactionAvailable,
          deathSaveDue,
          helping,
          helpedTarget,
          readied,
          next,
          deathMode,
          stealth,
          spellTurn,
          pendingSpells,
          sightRulings);
    }

    Tactics deathMode(DeathMode mode) {
      return new Tactics(
          firstRound,
          lastTurn,
          surprised,
          dodging,
          hidden,
          reactionAvailable,
          deathSaveDue,
          helping,
          helpedTarget,
          readied,
          conditions,
          mode,
          stealth,
          spellTurn,
          pendingSpells,
          sightRulings);
    }

    Tactics surprise(boolean value) {
      return new Tactics(
          firstRound,
          lastTurn,
          value,
          dodging,
          hidden,
          reactionAvailable,
          deathSaveDue,
          helping,
          helpedTarget,
          readied,
          conditions,
          deathMode,
          stealth,
          spellTurn,
          pendingSpells,
          sightRulings);
    }

    Tactics stealth(Stealth next) {
      return new Tactics(
          firstRound,
          lastTurn,
          surprised,
          dodging,
          next != null && !next.hiddenFrom().isEmpty(),
          reactionAvailable,
          deathSaveDue,
          helping,
          helpedTarget,
          readied,
          conditions,
          deathMode,
          next,
          spellTurn,
          pendingSpells,
          sightRulings);
    }

    Tactics spellPayment(SpellTurn next, boolean available) {
      return new Tactics(
          firstRound,
          lastTurn,
          surprised,
          dodging,
          hidden,
          available,
          deathSaveDue,
          helping,
          helpedTarget,
          readied,
          conditions,
          deathMode,
          stealth,
          next,
          pendingSpells,
          sightRulings);
    }

    Tactics spellTurn(SpellTurn next) {
      return new Tactics(
          firstRound,
          lastTurn,
          surprised,
          dodging,
          hidden,
          reactionAvailable,
          deathSaveDue,
          helping,
          helpedTarget,
          readied,
          conditions,
          deathMode,
          stealth,
          next,
          pendingSpells,
          sightRulings);
    }

    Tactics pendingSpells(List<CombatSpellcasting.PendingSpell> next) {
      return new Tactics(
          firstRound,
          lastTurn,
          surprised,
          dodging,
          hidden,
          reactionAvailable,
          deathSaveDue,
          helping,
          helpedTarget,
          readied,
          conditions,
          deathMode,
          stealth,
          spellTurn,
          next,
          sightRulings);
    }

    Tactics sightRuling(UUID target, SightRuling ruling) {
      var next = new java.util.HashMap<>(sightRulings);
      if (ruling.override() == null && !ruling.tremorConfirmed()) next.remove(target);
      else next.put(target, ruling);
      return new Tactics(
          firstRound,
          lastTurn,
          surprised,
          dodging,
          hidden,
          reactionAvailable,
          deathSaveDue,
          helping,
          helpedTarget,
          readied,
          conditions,
          deathMode,
          stealth,
          spellTurn,
          pendingSpells,
          next);
    }

    boolean hiddenFrom(UUID observer) {
      return stealth == null ? hidden : stealth.hiddenFrom().contains(observer);
    }
  }

  public record Stealth(
      Integer total,
      Set<UUID> hiddenFrom,
      Set<UUID> noticedBy,
      Set<UUID> ties,
      Set<UUID> opponents) {
    public Stealth {
      hiddenFrom = Set.copyOf(hiddenFrom);
      noticedBy = Set.copyOf(noticedBy);
      ties = Set.copyOf(ties);
      opponents = Set.copyOf(opponents);
    }

    Stealth detectedBy(UUID observer) {
      var remaining = new HashSet<>(hiddenFrom);
      remaining.remove(observer);
      var noticed = new HashSet<>(noticedBy);
      noticed.add(observer);
      return new Stealth(total, remaining, noticed, ties, opponents);
    }
  }

  public record Condition(String key, UUID source) {}

  public record Vitals(
      CombatHealth health,
      Long recoveryAt,
      Set<String> conditions,
      List<ConditionInstance> effects,
      int exhaustion,
      BardicInspiration inspiration,
      Long recoveryOrder) {
    public Vitals {
      if (recoveryOrder == null) recoveryOrder = 0L;
      conditions = Set.copyOf(conditions);
      effects = effects == null ? List.of() : List.copyOf(effects);
    }

    public Vitals(CombatHealth health, Long recoveryAt, Set<String> conditions) {
      this(health, recoveryAt, conditions, List.of(), 0, null, 0L);
    }

    Vitals effects(List<ConditionInstance> next) {
      return new Vitals(
          health, recoveryAt, conditions, next, exhaustion, inspiration, recoveryOrder);
    }

    Vitals conditions(Set<String> next) {
      return new Vitals(health, recoveryAt, next, effects, exhaustion, inspiration, recoveryOrder);
    }

    Vitals inspiration(BardicInspiration next) {
      return new Vitals(health, recoveryAt, conditions, effects, exhaustion, next, recoveryOrder);
    }
  }
}
