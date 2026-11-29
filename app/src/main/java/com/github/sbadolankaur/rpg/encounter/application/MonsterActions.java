package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.number;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.text;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.AttackOption;
import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.Creature;
import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.DamageDice;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth.State;
import com.github.sbadolankaur.rpg.engine.combat.CombatRolls.Cover;
import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import com.github.sbadolankaur.rpg.engine.combat.TurnBudget;
import com.github.sbadolankaur.rpg.engine.dice.RollMode;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.engine.kernel.DurationKind;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import com.github.sbadolankaur.rpg.engine.spell.SpellHealth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class MonsterActions {
  private MonsterActions() {}

  static AttackOption attack(String key, Map<?, ?> action, int bonus) {
    var attack = object(action.get("attack"));
    String kind = text(attack, "kind");
    boolean ranged = kind.startsWith("ranged");
    var range = object(attack.get("range"));
    var distances = ranged ? range : attack;
    String primary = ranged ? "normal" : "reach";
    int normal = distances.containsKey(primary) ? number(distances, primary) : 5;
    int longRange = ranged && range.containsKey("long") ? number(range, "long") : normal;
    var damage =
        ((List<?>) attack.get("hits"))
            .stream()
                .map(
                    value -> {
                      var hit = object(value);
                      return new DamageDice(text(hit, "roll"), text(hit, "damageType"));
                    })
                .toList();
    return new AttackOption(
        key,
        text(action, "name"),
        bonus,
        20,
        ranged,
        normal,
        longRange,
        false,
        false,
        kind.endsWith("spell"),
        damage);
  }

  static void execute(Context context, Creature source, Map<?, ?> action, List<UUID> targets) {
    if (!targets.stream().allMatch(context.entries::containsKey))
      throw CombatSpellcasting.invalid("targetIds", "INCORRECT");
    targets.forEach(target -> CombatActions.target(context, target));
    String name = text(action, "name");
    UUID actor = source.entry().id();
    var variables = variables(context, source);
    var attack = object(action.get("attack"));
    if (!attack.isEmpty()) {
      int bonus =
          CombatSpellcasting.formula(context, name, actor, text(attack, "bonus"), variables);
      var option = attack(source.entry().monster() + ":action:" + name, action, bonus);
      var hitTargets = new ArrayList<UUID>();
      for (UUID target : targets) {
        var request =
            new CombatActions.Attack(
                actor,
                target,
                option.key(),
                option.ranged() ? Math.min(10, option.normalRange()) : option.normalRange(),
                Cover.NONE,
                RollMode.NORMAL,
                false,
                false,
                false,
                false,
                false,
                false,
                List.of(),
                null,
                null,
                null);
        if (CombatActions.resolveMonsterAttack(context, request, source, option)) {
          hitTargets.add(target);
        }
      }
      targets = hitTargets;
    }
    var save = object(action.get("save"));
    var successes = new HashMap<UUID, Boolean>();
    if (!save.isEmpty() && !targets.isEmpty()) {
      int dc = CombatSpellcasting.formula(context, name, actor, text(save, "dc"), variables);
      var ability = Ability.valueOf(text(save, "ability").toUpperCase(Locale.ROOT));
      var results =
          CombatActions.resolveCheck(
              context,
              new CombatActions.Check(
                  actor, targets, ability, null, dc, true, Map.of(), null, null, false, false,
                  false, null),
              true);
      for (var result : results) {
        successes.put((UUID) result.get("combatantId"), Boolean.TRUE.equals(result.get("success")));
      }
    }
    if (!(action.get("effects") instanceof List<?> effects)) return;
    var damaged = new HashMap<String, int[]>();
    for (var value : effects) {
      var effect = object(value);
      switch (text(effect, "type")) {
        case "reduce_hp_max" -> {
          for (UUID target : targets) {
            if (successes.getOrDefault(target, false) || context.lastDamage <= 0) continue;
            var creature = context.creature(target);
            CombatEffects.add(
                context,
                creature,
                new ConditionInstance(
                    SpellHealth.HP_MAX_REDUCTION + context.lastDamage,
                    context.nextDamageInstance(),
                    new ConditionInstance.End(DurationKind.UNTIL_LONG_REST, null, null, null)));
            var reduced = context.creature(target);
            if (SpellHealth.reducedToZero(reduced.baseMaximumHp(), reduced.vitals().effects())) {
              var health = reduced.vitals().health();
              context.health(reduced, new CombatHealth(0, health.maximum(), 0, State.DEAD, 0, 3));
            }
            context.dm(
                "HitPointMaximumReduced", Map.of("targetId", target, "amount", context.lastDamage));
          }
        }
        case "zero_hp_rider" -> {
          for (UUID target : targets) {
            var seen = damaged.get(target + ":" + text(effect, "damageType"));
            var creature = context.creature(target);
            var health = creature.vitals().health();
            if (seen == null
                || seen[0] <= 0
                || seen[1] <= 0
                || health.current() != 0
                || health.state() == State.DEAD) continue;
            if (Boolean.TRUE.equals(effect.get("stable")))
              context.health(creature, health.stabilize());
            long until =
                Math.addExact(
                    context.seconds, ((Number) effect.get("durationSeconds")).longValue());
            for (var key : (List<?>) effect.get("conditions")) {
              CombatEffects.add(
                  context,
                  context.creature(target),
                  new ConditionInstance(
                      String.valueOf(key),
                      context.rootActionId,
                      new ConditionInstance.End(DurationKind.CLOCK, null, until, null)));
            }
            context.dm(
                "ZeroHitPointRiderApplied",
                Map.of("targetId", target, "damageType", text(effect, "damageType")));
          }
        }
        case "damage" -> {
          int amount =
              CombatSpellcasting.formula(context, name, actor, text(effect, "amount"), variables);
          for (UUID target : targets) {
            int applied =
                successes.getOrDefault(target, false)
                    ? ("half".equals(text(save, "onSuccess")) ? amount / 2 : 0)
                    : amount;
            int before = context.creature(target).vitals().health().current();
            if (applied > 0)
              CombatSpellcasting.damage(context, target, text(effect, "damageType"), applied);
            damaged.put(target + ":" + text(effect, "damageType"), new int[] {applied, before});
          }
        }
        case "condition" -> {
          for (UUID target : targets) {
            if (!successes.getOrDefault(target, false))
              CombatEffects.add(
                  context,
                  context.creature(target),
                  new ConditionInstance(
                      text(effect, "condition"),
                      context.rootActionId,
                      new ConditionInstance.End(DurationKind.UNTIL_DISPELLED, null, null, null)));
          }
        }
        case "heal" -> {
          int amount =
              CombatSpellcasting.formula(context, name, actor, text(effect, "amount"), variables);
          for (UUID target : targets) {
            var creature = context.creature(target);
            context.health(creature, creature.vitals().health().heal(Math.max(0, amount)));
          }
        }
        default ->
            context.dm(
                "MonsterEffectAdjudication",
                Map.of("creatureId", actor, "optionName", name, "effect", text(effect, "type")));
      }
    }
  }

  /** One stat-block action named by the DM (RS-MON-008): Multiattack expands into its attacks. */
  public record Use(
      UUID actorId, String actionName, List<String> attackNames, List<UUID> targetIds) {
    public Use {
      if (actorId == null) throw invalid("actorId");
      if (actionName == null || actionName.isBlank() || actionName.length() > 120)
        throw invalid("actionName");
      if (attackNames == null || attackNames.size() > 12) throw invalid("attackNames");
      if (targetIds == null
          || targetIds.size() > 30
          || new java.util.HashSet<>(targetIds).size() != targetIds.size())
        throw invalid("targetIds");
      attackNames = List.copyOf(attackNames);
      targetIds = List.copyOf(targetIds);
    }
  }

  private static CampaignException invalid(String field) {
    return new CampaignException(new FieldError(field, "INCORRECT"));
  }

  static void run(Context context, Use use) {
    var source = context.canAct(use.actorId());
    var entry = source.entry();
    if (entry.monster() == null) throw invalid("actorId");
    var fields = MonsterTraits.definition(context, entry);
    var action = find(fields, "actions", use.actionName());
    boolean bonus = false;
    if (action == null) {
      action = find(fields, "bonusActions", use.actionName());
      bonus = action != null;
    }
    if (action == null) throw invalid("actionName");
    if (!MonsterTraits.inForm(action, entry.state().form())) throw refused("actionName");
    MonsterTraits.requireAvailable(entry, action);
    if (!use.targetIds().stream().allMatch(context.entries::containsKey))
      throw invalid("targetIds");
    CombatActions.spend(context, bonus ? TurnBudget::bonusAction : TurnBudget::action);
    var labels =
        perform(context, use.actorId(), fields, action, use.attackNames(), use.targetIds());
    var next = context.entries.get(use.actorId());
    context.update(next.state(MonsterTraits.markUsed(next.state(), action)));
    context.dm(
        "MonsterActionUsed",
        Map.of(
            "creatureId",
            use.actorId(),
            "actionName",
            use.actionName(),
            "attacks",
            labels,
            "targetIds",
            use.targetIds()));
  }

  /** Runs one action, expanding a Multiattack into its attacks. Returns the names that ran. */
  static List<String> perform(
      Context context,
      UUID actor,
      Map<String, Object> fields,
      Map<?, ?> action,
      List<String> attackNames,
      List<UUID> targetIds) {
    var entry = context.entries.get(actor);
    var steps = new ArrayList<Map<?, ?>>();
    var labels = new ArrayList<String>();
    if (action.get("attacks") instanceof List<?> slots) {
      var replacements =
          action.get("replacements") instanceof List<?> list
              ? list.stream().map(String::valueOf).toList()
              : List.<String>of();
      for (int i = 0; i < slots.size(); i++) {
        var alternatives = List.of(String.valueOf(slots.get(i)).split("\\|"));
        String chosen = i < attackNames.size() ? attackNames.get(i) : alternatives.get(0);
        if (!alternatives.contains(chosen) && !replacements.contains(chosen))
          throw invalid("attackNames");
        var step = find(fields, "actions", chosen);
        if (step == null || !MonsterTraits.inForm(step, entry.state().form()))
          throw invalid("attackNames");
        steps.add(step);
        labels.add(chosen);
      }
    } else {
      steps.add(action);
      labels.add(text(action, "name"));
    }
    for (int i = 0; i < steps.size(); i++) {
      var step = steps.get(i);
      boolean single = !object(step.get("attack")).isEmpty() && object(step.get("save")).isEmpty();
      if (single && targetIds.isEmpty()) throw invalid("targetIds");
      var targets = single ? List.of(targetIds.get(i % targetIds.size())) : targetIds;
      execute(context, context.creature(actor), step, targets);
    }
    return labels;
  }

  static Map<?, ?> find(Map<String, Object> fields, String list, String name) {
    if (!(fields.get(list) instanceof List<?> entries)) return null;
    return entries.stream()
        .map(SpellDefinition::object)
        .filter(entry -> name.equals(entry.get("name")))
        .findFirst()
        .orElse(null);
  }

  private static CampaignException refused(String field) {
    return CampaignException.ruleRefusal(new FieldError(field, "INCORRECT"));
  }

  private static Map<String, Object> variables(Context context, Creature source) {
    var out = new HashMap<String, Object>();
    source
        .abilities()
        .forEach((ability, bonus) -> out.put(ability.name().toLowerCase(Locale.ROOT), bonus));
    var definition = context.content.find("monster", source.entry().monster()).orElseThrow();
    out.put("prof", number(object(definition.fields().get("challenge")), "proficiencyBonus"));
    return out;
  }
}
