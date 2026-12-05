package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.number;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.text;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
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
import java.util.Set;
import java.util.UUID;

public final class MonsterActions {
  private MonsterActions() {}

  static AttackOption attack(
      com.github.sbadolankaur.rpg.engine.content.ContentSet content,
      String key,
      Map<?, ?> action,
      int bonus) {
    return attack(content, key, action, bonus, false);
  }

  /** A swarm bites for less once it has half its hit points or fewer (RS-MON-023). */
  static AttackOption attack(
      com.github.sbadolankaur.rpg.engine.content.ContentSet content,
      String key,
      Map<?, ?> action,
      int bonus,
      boolean bloodied) {
    var attack = object(action.get("attack"));
    String kind = text(attack, "kind");
    boolean ranged = kind.startsWith("ranged");
    var range = object(attack.get("range"));
    var distances = ranged ? range : attack;
    String primary = ranged ? "normal" : "reach";
    int normal = distances.containsKey(primary) ? number(distances, primary) : 5;
    int longRange = ranged && range.containsKey("long") ? number(range, "long") : normal;
    var damage =
        ((List<?>)
                (bloodied && attack.get("bloodiedHits") instanceof List<?> lower
                    ? lower
                    : attack.get("hits")))
            .stream()
                .map(
                    value -> {
                      var hit = object(value);
                      return new DamageDice(text(hit, "roll"), text(hit, "damageType"));
                    })
                .toList();
    var weapon =
        content
            .find("item", text(attack, "weaponKey"))
            .map(def -> object(def.fields().get("weaponData")))
            .orElse(Map.of());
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
        damage,
        CombatRoster.EquipmentAttack.NONE.exempt(
            Boolean.TRUE.equals(weapon.get(ranged ? "underwaterRanged" : "underwaterMelee"))),
        kind.endsWith("spell"));
  }

  static void execute(Context context, Creature source, Map<?, ?> action, List<UUID> targets) {
    execute(context, source, action, targets, null);
  }

  /**
   * {@code allyNear} is the DM's answer to whether an ally of the attacker is within 5 feet of the
   * target and able to act (RS-MON-018). Without a grid the answer is theirs and is recorded.
   */
  static void execute(
      Context context, Creature source, Map<?, ?> action, List<UUID> targets, Boolean allyNear) {
    if (!targets.stream().allMatch(context.entries::containsKey))
      throw CombatSpellcasting.invalid("targetIds", "INCORRECT");
    targets.forEach(target -> CombatActions.target(context, target));
    String name = text(action, "name");
    UUID actor = source.entry().id();
    var variables = variables(context, source);
    var attack = object(action.get("attack"));
    if (!attack.isEmpty()) {
      rejectSelfAttack(actor, targets);
      int bonus =
          CombatSpellcasting.formula(context, name, actor, text(attack, "bonus"), variables);
      var health = source.vitals().health();
      var base =
          attack(
              context.content,
              source.entry().monster() + ":action:" + name,
              action,
              bonus,
              health.current() * 2 <= health.maximum());
      var hitTargets = new ArrayList<UUID>();
      for (UUID target : targets) {
        Boolean adjacent =
            context.geometry == EncounterGeometry.MAPPED
                ? Boolean.valueOf(
                    MappedEncounters.allyNearTarget(context, source, context.creature(target)))
                : allyNear;
        RollMode mode = traitMode(context, source, adjacent, target);
        var extra = extraDamage(context, source, target, adjacent, base);
        var option =
            extra == null
                ? base
                : new AttackOption(
                    base.key(),
                    base.label(),
                    base.bonus(),
                    base.criticalOn(),
                    base.ranged(),
                    base.normalRange(),
                    base.longRange(),
                    base.light(),
                    base.offHand(),
                    base.magical(),
                    java.util.stream.Stream.concat(
                            base.damage().stream(), java.util.stream.Stream.of(extra))
                        .toList(),
                    base.equipment(),
                    base.spellAttack());
        var request =
            new CombatActions.Attack(
                actor,
                target,
                option.key(),
                option.ranged() ? Math.min(10, option.normalRange()) : option.normalRange(),
                Cover.NONE,
                mode,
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
        var before = context.creature(target).vitals().health();
        if (CombatActions.resolveMonsterAttack(context, request, source, option)) {
          hitTargets.add(target);
          if (extra != null) {
            var current = context.entries.get(actor);
            context.update(current.state(current.state().spent(ONCE_PER_TURN, 1)));
          }
          var after = context.creature(target).vitals().health();
          if (!option.ranged()
              && before.state() == State.ALIVE
              && after.state() != State.ALIVE
              && !MonsterTraits.effects(context, source.entry(), "grant_bonus_action_option")
                  .stream()
                  .filter(effect -> Boolean.TRUE.equals(effect.get("afterMeleeKill")))
                  .toList()
                  .isEmpty()) {
            var current = context.entries.get(actor);
            context.update(current.state(current.state().spent(RAMPAGE, 1)));
            context.dm("RampageOffered", Map.of("creatureId", actor, "targetId", target));
          }
        }
      }
      targets = hitTargets;
    }
    resolveSaveAndEffects(
        context,
        actor,
        context.rootActionId,
        name,
        source.entry().state().form(),
        action,
        targets,
        variables);
  }

  static void resolveSaveAndEffects(
      Context context,
      UUID actor,
      UUID effectSource,
      String name,
      String sourceForm,
      Map<?, ?> action,
      List<UUID> targets,
      Map<String, Object> variables) {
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
        case "corrode_item" -> {
          for (UUID target : targets) {
            if (successes.getOrDefault(target, false)) continue;
            var creature = context.creature(target);
            context.inventory(creature).stream()
                .filter(item -> item.id().equals(context.chosenItem))
                .findFirst()
                .ifPresent(item -> MonsterTraits.corrode(context, creature, item));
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
          if (effect.get("inForm") instanceof String needed && !needed.equals(sourceForm)) continue;
          boolean sourced =
              Set.of("srd-5.1:grappled", "srd-5.1:charmed", "srd-5.1:frightened")
                  .contains(text(effect, "condition"));
          for (UUID target : targets) {
            if (!successes.getOrDefault(target, false))
              CombatEffects.add(
                  context,
                  context.creature(target),
                  withEscape(
                      new ConditionInstance(
                          text(effect, "condition"),
                          sourced ? actor : effectSource,
                          new ConditionInstance.End(
                              DurationKind.UNTIL_DISPELLED, null, null, null)),
                      effect));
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

  /** The escape of a restraint a monster causes, from the effect's escape block. */
  private static ConditionInstance withEscape(ConditionInstance condition, Map<?, ?> effect) {
    if (!(effect.get("escape") instanceof Map<?, ?> escape)) return condition;
    ConditionInstance.WebObject object = null;
    if (escape.get("object") instanceof Map<?, ?> web)
      object =
          new ConditionInstance.WebObject(
              text(web, "name"),
              number(web, "armorClass"),
              number(web, "hitPoints"),
              web.get("vulnerable") instanceof List<?> list
                  ? list.stream().map(String::valueOf).toList()
                  : List.of(),
              web.get("immune") instanceof List<?> list
                  ? list.stream().map(String::valueOf).toList()
                  : List.of());
    return condition.escaping(
        new ConditionInstance.Escape(
            Ability.valueOf(
                text(escape, "ability").toUpperCase(java.util.Locale.ROOT).substring(0, 3)),
            number(escape, "dc"),
            Boolean.TRUE.equals(escape.get("disadvantage")),
            object));
  }

  /** One stat-block action named by the DM (RS-MON-008): Multiattack expands into its attacks. */
  public record Use(
      UUID actorId,
      String actionName,
      List<String> attackNames,
      List<UUID> targetIds,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          Boolean allyNearTarget,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          UUID itemId) {
    public Use(UUID actorId, String actionName, List<String> attackNames, List<UUID> targetIds) {
      this(actorId, actionName, attackNames, targetIds, null, null);
    }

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
    context.geometry.validateAllyNearTarget(use.allyNearTarget());
    context.chosenItem = use.itemId();
    var fields = MonsterTraits.definition(context, entry);
    if (!use.targetIds().stream().allMatch(context.entries::containsKey))
      throw invalid("targetIds");
    if (context.geometry == EncounterGeometry.MAPPED
        && use.targetIds().stream().anyMatch(id -> context.entries.get(id).position() == null))
      throw new CampaignException(Code.INVALID_TARGET);
    if ("Rampage".equals(use.actionName())) {
      rampage(context, use, fields);
      return;
    }
    var action = find(fields, "actions", use.actionName());
    boolean bonus = false;
    if (action == null) {
      action = find(fields, "bonusActions", use.actionName());
      bonus = action != null;
    }
    if (action == null) throw invalid("actionName");
    if (!MonsterTraits.inForm(action, entry.state().form())) throw refused("actionName");
    MonsterTraits.requireAvailable(entry, action);
    CombatActions.spend(context, bonus ? TurnBudget::bonusAction : TurnBudget::action);
    var labels =
        perform(
            context,
            use.actorId(),
            fields,
            action,
            use.attackNames(),
            use.targetIds(),
            use.allyNearTarget());
    var next = context.entries.get(use.actorId());
    context.update(next.state(MonsterTraits.markUsed(next.state(), action)));
    var event = new java.util.LinkedHashMap<String, Object>();
    event.put("creatureId", use.actorId());
    event.put("actionName", use.actionName());
    event.put("attacks", labels);
    event.put("targetIds", use.targetIds());
    // Without a grid the DM's answer about an ally near the target is the record (RS-MON-018).
    if (use.allyNearTarget() != null) event.put("allyNearTarget", use.allyNearTarget());
    context.dm("MonsterActionUsed", event);
  }

  /** Runs one action, expanding a Multiattack into its attacks. Returns the names that ran. */
  static List<String> perform(
      Context context,
      UUID actor,
      Map<String, Object> fields,
      Map<?, ?> action,
      List<String> attackNames,
      List<UUID> targetIds,
      Boolean allyNear) {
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
    var plannedTargets = new ArrayList<List<UUID>>(steps.size());
    for (int i = 0; i < steps.size(); i++) {
      var step = steps.get(i);
      boolean attacks = !object(step.get("attack")).isEmpty();
      boolean single = attacks && object(step.get("save")).isEmpty();
      if (single && targetIds.isEmpty()) throw invalid("targetIds");
      var targets = single ? List.of(targetIds.get(i % targetIds.size())) : targetIds;
      if (attacks) rejectSelfAttack(actor, targets);
      plannedTargets.add(targets);
    }
    for (int i = 0; i < steps.size(); i++)
      execute(context, context.creature(actor), steps.get(i), plannedTargets.get(i), allyNear);
    return labels;
  }

  private static void rejectSelfAttack(UUID actor, List<UUID> targets) {
    if (targets.contains(actor)) throw new CampaignException(Code.INVALID_TARGET);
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

  /** Rampage (RS-MON-022): a bonus action after a melee kill, to bite once more. */
  private static void rampage(Context context, Use use, Map<String, Object> fields) {
    var entry = context.entries.get(use.actorId());
    var effect =
        MonsterTraits.effects(context, entry, "grant_bonus_action_option").stream()
            .filter(candidate -> Boolean.TRUE.equals(candidate.get("afterMeleeKill")))
            .findFirst()
            .orElseThrow(() -> invalid("actionName"));
    if (entry.state().spent(RAMPAGE) == 0 || use.targetIds().size() != 1)
      throw refused("actionName");
    var bite = find(fields, "actions", text(effect, "attack"));
    CombatActions.spend(context, TurnBudget::bonusAction);
    context.update(entry.state(entry.state().spent(RAMPAGE, 0)));
    execute(context, context.creature(use.actorId()), bite, use.targetIds(), use.allyNearTarget());
    context.dm(
        "MonsterActionUsed",
        Map.of(
            "creatureId",
            use.actorId(),
            "actionName",
            "Rampage",
            "attacks",
            List.of(text(effect, "attack")),
            "targetIds",
            use.targetIds()));
  }

  static final String ONCE_PER_TURN = "once-per-turn";
  static final String RAMPAGE = "rampage";

  private static RollMode traitMode(
      Context context, Creature source, Boolean allyNear, UUID target) {
    boolean advantage =
        Boolean.TRUE.equals(allyNear)
                && !MonsterTraits.effects(context, source.entry(), "advantage_near_ally").isEmpty()
            || !MonsterTraits.effects(context, source.entry(), "grapple_advantage").isEmpty()
                && CombatActions.sourced(
                    context.creature(target), "srd-5.1:grappled", source.entry().id());
    return advantage ? RollMode.ADVANTAGE : RollMode.NORMAL;
  }

  /** Martial Advantage once a turn, and Surprise Attack in the first round (RS-MON-020, 021). */
  private static DamageDice extraDamage(
      Context context, Creature source, UUID target, Boolean allyNear, AttackOption option) {
    String type = option.damage().isEmpty() ? "bludgeoning" : option.damage().getFirst().type();
    if (Boolean.TRUE.equals(allyNear) && source.entry().state().spent(ONCE_PER_TURN) == 0) {
      for (var effect : MonsterTraits.effects(context, source.entry(), "extra_damage_near_ally"))
        return new DamageDice(text(effect, "amount"), type);
    }
    if (context.table.round() == 1 && context.creature(target).entry().tactics().surprised()) {
      for (var effect : MonsterTraits.effects(context, source.entry(), "surprise_attack_damage"))
        return new DamageDice(text(effect, "amount"), type);
    }
    return null;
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
