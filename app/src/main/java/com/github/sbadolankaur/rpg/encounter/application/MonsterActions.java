package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.number;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.text;

import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.AttackOption;
import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.Creature;
import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.DamageDice;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.engine.combat.CombatRolls.Cover;
import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import com.github.sbadolankaur.rpg.engine.dice.RollMode;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.engine.kernel.DurationKind;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

final class MonsterActions {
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
    for (var value : effects) {
      var effect = object(value);
      switch (text(effect, "type")) {
        case "damage" -> {
          int amount =
              CombatSpellcasting.formula(context, name, actor, text(effect, "amount"), variables);
          for (UUID target : targets) {
            int applied =
                successes.getOrDefault(target, false)
                    ? ("half".equals(text(save, "onSuccess")) ? amount / 2 : 0)
                    : amount;
            if (applied > 0)
              CombatSpellcasting.damage(context, target, text(effect, "damageType"), applied);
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
