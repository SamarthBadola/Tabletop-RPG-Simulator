package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.number;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.text;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.character.persistence.CharacterStore;
import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.Creature;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Entry;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.MonsterState;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth.State;
import com.github.sbadolankaur.rpg.engine.content.ContentSet;
import com.github.sbadolankaur.rpg.engine.dice.DiceExpression;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.engine.monster.Regeneration;
import com.github.sbadolankaur.rpg.engine.monster.ZeroHitPointHook;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The stat block traits that change how a monster takes damage and starts its turn (12.4, 12.5).
 */
final class MonsterTraits {
  private MonsterTraits() {}

  static MonsterState initial(Map<?, ?> definition) {
    String base = definition.get("baseForm") instanceof String form ? form : null;
    int legendary =
        definition.get("legendaryActions") instanceof Map<?, ?> pool ? number(pool, "uses") : 0;
    return MonsterState.NONE.form(base).legendaryPoints(legendary);
  }

  static Map<String, Object> definition(Context context, Entry entry) {
    return definition(context.content, entry);
  }

  static Map<String, Object> definition(ContentSet content, Entry entry) {
    @SuppressWarnings("unchecked")
    var fields =
        (Map<String, Object>) content.find("monster", entry.monster()).orElseThrow().fields();
    return fields;
  }

  /** A trait or action tied to forms applies only in those forms (RS-MON-024). */
  static boolean inForm(Map<?, ?> entry, String form) {
    return !(entry.get("forms") instanceof List<?> forms) || form != null && forms.contains(form);
  }

  static List<Map<?, ?>> effects(Context context, Entry entry, String type) {
    return effects(context.content, entry, type);
  }

  static List<Map<?, ?>> effects(ContentSet content, Entry entry, String type) {
    if (entry.monster() == null) return List.of();
    var fields = definition(content, entry);
    var out = new ArrayList<Map<?, ?>>();
    if (fields.get("traits") instanceof List<?> traits) {
      for (var value : traits) {
        var trait = object(value);
        if (!inForm(trait, entry.state().form())) continue;
        if (trait.get("effects") instanceof List<?> effects)
          for (var effect : effects)
            if (type.equals(object(effect).get("type"))) out.add(object(effect));
      }
    }
    return out;
  }

  /** The stat-block actions the DM can run now: in the current form and not spent. */
  static List<String> usableActions(Map<String, Object> fields, Entry entry) {
    var names = new ArrayList<String>();
    for (String list : List.of("actions", "bonusActions")) {
      if (!(fields.get(list) instanceof List<?> entries)) continue;
      for (var value : entries) {
        var action = object(value);
        if (!inForm(action, entry.state().form())) continue;
        try {
          requireAvailable(entry, action);
          names.add(text(action, "name"));
        } catch (CampaignException spent) {
          // A spent recharge ability is not offered.
        }
      }
    }
    return names;
  }

  static List<String> formKeys(Map<String, Object> fields) {
    var keys = new ArrayList<String>();
    if (fields.get("baseForm") instanceof String base) keys.add(base);
    if (fields.get("forms") instanceof List<?> forms)
      forms.forEach(value -> keys.add(text(object(value), "key")));
    return keys;
  }

  /**
   * Rust Metal and Antennae (RS-MON-026): a nonmagical metal item takes a permanent, cumulative -1.
   * A weapon is destroyed at -5, armor when it would offer armor class 10, and a shield at +0.
   */
  /** Whether an item is metal and not magical, so a rust monster harms it. */
  static boolean corrodible(Context context, String itemKey) {
    var fields = context.content.find("item", itemKey).orElseThrow().fields();
    boolean metal =
        Boolean.TRUE.equals(fields.get("metal"))
            || Boolean.TRUE.equals(object(fields.get("armorData")).get("metal"));
    return metal && !Boolean.TRUE.equals(fields.get("magical"));
  }

  /**
   * A thrown weapon that hit a rust monster corrodes where it fell, or is destroyed (RS-MON-026).
   */
  static void corrodeThrown(
      Context context, Creature owner, CharacterStore.Item item, UUID groundId) {
    if (!corrodible(context, item.key())) return;
    int next = item.corrosion() + 1;
    UUID id = owner.entry().id();
    if (next >= 5) {
      context.destroyGroundItem(groundId);
      context.dm(
          "ItemDestroyed", Map.of("combatantId", id, "itemId", groundId, "itemKey", item.key()));
    } else {
      context.corrodeGroundItem(groundId, next);
      context.dm(
          "ItemCorroded",
          Map.of("combatantId", id, "itemId", groundId, "itemKey", item.key(), "penalty", next));
    }
  }

  static void corrode(Context context, Creature owner, CharacterStore.Item item) {
    var fields = context.content.find("item", item.key()).orElseThrow().fields();
    boolean metal =
        Boolean.TRUE.equals(fields.get("metal"))
            || Boolean.TRUE.equals(object(fields.get("armorData")).get("metal"));
    if (!metal || Boolean.TRUE.equals(fields.get("magical"))) return;
    int next = item.corrosion() + 1;
    int limit =
        switch (text(fields, "category")) {
          case "armor" -> Math.max(1, number(object(fields.get("armorData")), "baseAc") - 10);
          case "shield" -> 2;
          default -> 5;
        };
    UUID id = owner.entry().id();
    if (next >= limit) {
      context.changeItem(owner, item, item.quantity(0));
      context.dm(
          "ItemDestroyed", Map.of("combatantId", id, "itemId", item.id(), "itemKey", item.key()));
    } else {
      context.changeItem(owner, item, item.corrosion(next));
      context.dm(
          "ItemCorroded",
          Map.of("combatantId", id, "itemId", item.id(), "itemKey", item.key(), "penalty", next));
    }
  }

  static void changeForm(Context context, UUID actor, String form) {
    var creature = context.canAct(actor);
    var entry = creature.entry();
    if (entry.monster() == null || form == null || form.equals(entry.state().form()))
      throw CampaignException.ruleRefusal(new FieldError("form", "INCORRECT"));
    var fields = definition(context, entry);
    var allowed = new ArrayList<String>();
    if (fields.get("baseForm") instanceof String base) allowed.add(base);
    if (fields.get("forms") instanceof List<?> forms)
      forms.forEach(value -> allowed.add(text(object(value), "key")));
    if (!allowed.contains(form))
      throw CampaignException.ruleRefusal(new FieldError("form", "INCORRECT"));
    CombatActions.spend(context, com.github.sbadolankaur.rpg.engine.combat.TurnBudget::action);
    context.update(entry.state(entry.state().form(form)));
    context.dm("FormChanged", Map.of("combatantId", actor, "form", form));
  }

  /** A recharge ability is usable until spent, and a limited ability until its uses are gone. */
  static void requireAvailable(Entry entry, Map<?, ?> action) {
    String name = text(action, "name");
    if (action.get("recharge") instanceof Map<?, ?> && entry.state().spent(name) > 0)
      throw CampaignException.ruleRefusal(new FieldError("actionName", "INCORRECT"));
    if (action.get("limit") instanceof Map<?, ?> limit
        && entry.state().spent(name) >= Integer.parseInt(text(limit, "uses")))
      throw CampaignException.ruleRefusal(new FieldError("actionName", "INCORRECT"));
  }

  static MonsterState markUsed(MonsterState state, Map<?, ?> action) {
    String name = text(action, "name");
    if (action.get("recharge") instanceof Map<?, ?>) return state.spent(name, 1);
    if (action.get("limit") instanceof Map<?, ?>) return state.spent(name, state.spent(name) + 1);
    return state;
  }

  /**
   * Applies damage to a creature, running the zero-hit-point hook for a monster that the damage
   * would kill (RS-MON-013), and records the damage that suppresses Regeneration.
   */
  static void applyDamage(
      Context context,
      Creature target,
      CombatHealth.Damage damage,
      Map<String, Integer> applied,
      boolean critical) {
    UUID id = target.entry().id();
    var entry = target.entry();
    var health = damage.health();
    var before = target.vitals().health();
    boolean delayed = false;
    if (entry.monster() != null) {
      boolean instant =
          damage.damageTaken() - damage.absorbed() - damage.hitPointsLost() >= before.maximum();
      if (entry.state().dyingByTrait() && !instant && health.state() != State.ALIVE) {
        health = new CombatHealth(0, before.maximum(), health.temporary(), State.DYING, 0, 0);
        delayed = true;
      } else if (before.state() == State.ALIVE && health.state() == State.DEAD) {
        var result = zeroHitPoints(context, target, damage, applied, critical, instant);
        switch (result.outcome()) {
          case STAYS_UP ->
              health = CombatHealth.of(result.hitPoints(), before.maximum(), health.temporary());
          case DELAYED -> {
            health = new CombatHealth(0, before.maximum(), health.temporary(), State.DYING, 0, 0);
            delayed = true;
          }
          case DIES -> {}
        }
      }
    }
    context.health(target, health);
    var current = context.entries.get(id);
    var state = current.state();
    if (delayed) state = state.dyingByTrait(true);
    for (var regeneration : regenerations(context, current)) {
      for (var type : applied.entrySet())
        if (regeneration.suppressedBy(type.getKey(), type.getValue()))
          state = state.regenSuppressed(true);
    }
    if (!state.equals(current.state())) context.update(current.state(state));
    if (state.spent(VANISHES) > 0 && health.current() == 0) vanish(context, id);
  }

  /** Marks a created creature that disappears at 0 hit points instead of dying (RS-MON-040). */
  static final String VANISHES = "vanishes";

  /** Prefix of the key that ties a created creature to the concentration of one casting. */
  static final String BOUND = "bound:";

  /** The game second at which the creature's controller stops being obeyed (Animate Dead). */
  static final String CONTROL_UNTIL = "controlUntil";

  /** Removes the creatures tied to a concentration that ended, without death effects. */
  static void releaseBound(Context context, UUID source) {
    String key = BOUND + source;
    for (var entry : List.copyOf(context.entries.values()))
      if (entry.present() && entry.state().spent(key) > 0) vanish(context, entry.id());
  }

  /** After the controlled time the creature stays but obeys no command (RS-MON-040). */
  static void expireControl(Context context, UUID id) {
    var entry = context.entries.get(id);
    int until = entry.state().spent(CONTROL_UNTIL);
    if (until <= 0 || context.seconds < until) return;
    context.update(entry.state(entry.state().created(true, null).spent(CONTROL_UNTIL, 0)));
    context.dm("ControlExpired", Map.of("combatantId", id));
  }

  /** A creature that vanishes leaves the encounter without death saves, hooks or death effects. */
  static void vanish(Context context, UUID id) {
    CombatEffects.leaveEncounter(context, context.creature(id));
    context.update(context.creature(id).entry().removed());
    context.dm("CreatureVanished", Map.of("combatantId", id));
  }

  private static ZeroHitPointHook.Result zeroHitPoints(
      Context context,
      Creature target,
      CombatHealth.Damage damage,
      Map<String, Integer> applied,
      boolean critical,
      boolean instant) {
    var handlers = new ArrayList<ZeroHitPointHook.Handler>();
    for (var effect : effects(context, target.entry(), "stay_up")) {
      handlers.add(
          new ZeroHitPointHook.StayUp(
              text(effect, "ability"),
              number(effect, "dcBase"),
              effect.get("exceptDamageTypes") instanceof List<?> types
                  ? types.stream().map(String::valueOf).collect(Collectors.toSet())
                  : Set.of(),
              Boolean.TRUE.equals(effect.get("exceptCritical")),
              effect.containsKey("hitPoints") ? number(effect, "hitPoints") : 1));
    }
    for (var effect : effects(context, target.entry(), "regeneration"))
      if (Boolean.TRUE.equals(effect.get("delaysDeath")))
        handlers.add(new ZeroHitPointHook.DelayDeath());
    var types =
        applied.entrySet().stream()
            .filter(entry -> entry.getValue() > 0)
            .map(Map.Entry::getKey)
            .collect(Collectors.toSet());
    var facts = new ZeroHitPointHook.Damage(damage.damageTaken(), types, critical, instant);
    UUID id = target.entry().id();
    return ZeroHitPointHook.resolve(
        facts,
        handlers,
        save -> {
          var results =
              CombatActions.resolveCheck(
                  context,
                  new CombatActions.Check(
                      id,
                      List.of(id),
                      Ability.valueOf(save.ability().toUpperCase(Locale.ROOT)),
                      null,
                      save.dc(),
                      true,
                      Map.of(),
                      null,
                      null,
                      false,
                      false,
                      false,
                      null),
                  true);
          return Boolean.TRUE.equals(results.getFirst().get("success"));
        });
  }

  private static List<Regeneration> regenerations(Context context, Entry entry) {
    return effects(context, entry, "regeneration").stream()
        .map(
            effect ->
                new Regeneration(
                    Integer.parseInt(text(effect, "amount")),
                    effect.get("suppressedBy") instanceof List<?> types
                        ? types.stream().map(String::valueOf).collect(Collectors.toSet())
                        : Set.of()))
        .toList();
  }

  /**
   * START_OF_OWN_TURN (RS-MON-036): Regeneration first, then the legendary action points refill and
   * the recharge rolls.
   */
  static void startOfTurn(Context context, UUID id) {
    var creature = context.creature(id);
    var entry = creature.entry();
    if (entry.monster() == null) return;
    expireControl(context, id);
    entry = context.entries.get(id);
    for (var regeneration : regenerations(context, entry)) {
      var turn =
          Regeneration.atStartOfTurn(entry.state().dyingByTrait(), entry.state().regenSuppressed());
      var health = creature.vitals().health();
      switch (turn) {
        case REGAINS -> {
          var healed = health.heal(regeneration.amount());
          if (!healed.equals(health)) {
            context.health(creature, healed);
            context.dm(
                "RegenerationRegained",
                Map.of("combatantId", id, "amount", healed.current() - health.current()));
          }
        }
        case DIES -> {
          context.health(
              creature,
              new CombatHealth(0, health.maximum(), 0, State.DEAD, health.successes(), 3));
          context.dm("RegenerationFailed", Map.of("combatantId", id));
        }
        case SUPPRESSED -> context.dm("RegenerationSuppressed", Map.of("combatantId", id));
      }
    }
    var current = context.entries.get(id);
    var state =
        current
            .state()
            .regenSuppressed(false)
            .dyingByTrait(false)
            .spent(MonsterActions.ONCE_PER_TURN, 0)
            .spent(MonsterActions.RAMPAGE, 0);
    var fields = definition(context, current);
    if (fields.get("legendaryActions") instanceof Map<?, ?> pool)
      state = state.legendaryPoints(number(pool, "uses"));
    if (fields.get("actions") instanceof List<?> actions) {
      for (var value : actions) {
        var action = object(value);
        if (!(action.get("recharge") instanceof Map<?, ?> recharge)
            || !"START_OF_OWN_TURN".equals(recharge.get("on"))
            || state.spent(text(action, "name")) == 0) continue;
        var roll = DiceExpression.parse(text(recharge, "die")).roll(context.random());
        context.dice("Recharge", id, roll);
        boolean back = roll.total() >= number(recharge, "threshold");
        if (back) state = state.spent(text(action, "name"), 0);
        context.dm(
            "RechargeRolled",
            Map.of("combatantId", id, "action", text(action, "name"), "recharged", back));
      }
    }
    if (!state.equals(current.state())) context.update(current.state(state));
  }
}
