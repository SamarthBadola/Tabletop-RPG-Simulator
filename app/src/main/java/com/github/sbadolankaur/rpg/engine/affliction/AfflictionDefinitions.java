package com.github.sbadolankaur.rpg.engine.affliction;

import com.github.sbadolankaur.rpg.engine.content.ContentExpression;
import com.github.sbadolankaur.rpg.engine.content.ContentSet;
import com.github.sbadolankaur.rpg.engine.content.Definition;
import com.github.sbadolankaur.rpg.engine.dice.RollMode;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.engine.kernel.AdvantageSources;
import com.github.sbadolankaur.rpg.engine.kernel.AdvantageSources.RollKind;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class AfflictionDefinitions {
  private AfflictionDefinitions() {}

  public static List<AfflictionEffects.ActiveModifier> rollModifiers(
      ContentSet content, Collection<Affliction> afflictions, long seconds) {
    var modifiers = new ArrayList<AfflictionEffects.ActiveModifier>();
    for (var instance :
        afflictions.stream().sorted(Comparator.comparing(Affliction::id)).toList()) {
      if (!isActive(instance, seconds)) continue;
      var definition = content.find("affliction", instance.definitionKey()).orElse(null);
      if (definition == null
          || definition.fields().containsKey("dmToggle") && !instance.details().toggleOn())
        continue;
      for (var row : records(definition, "rollModifiers")) {
        String ability = SpellDefinition.text(row, "ability");
        var source =
            new AdvantageSources.Source(
                definition.name(),
                RollMode.DISADVANTAGE,
                rollKind(SpellDefinition.text(row, "rollKind")),
                ability.isEmpty() ? null : Ability.valueOf(ability.toUpperCase(Locale.ROOT)),
                Set.of());
        modifiers.add(new AfflictionEffects.ActiveModifier(instance.id(), source));
      }
    }
    return List.copyOf(modifiers);
  }

  public static List<String> penalties(
      ContentSet content,
      Collection<Affliction> afflictions,
      long seconds,
      RollKind roll,
      Ability ability) {
    var sources =
        rollModifiers(content, afflictions, seconds).stream()
            .map(AfflictionEffects.ActiveModifier::source)
            .toList();
    return AdvantageSources.resolve(sources, roll, ability, Set.of()).disadvantages();
  }

  public static boolean endsOnDamage(
      ContentSet content, Affliction affliction, long seconds, int damage) {
    if (damage <= 0 || !isActive(affliction, seconds)) return false;
    var definition = content.find("affliction", affliction.definitionKey()).orElse(null);
    if (definition == null) return false;
    for (var trigger : records(definition, "triggers")) {
      if (!(trigger.get("when") instanceof String when)
          || Boolean.TRUE.equals(
              ContentExpression.parse(when, Map.of("damage_taken", ContentExpression.Type.INT))
                  .evaluate(
                      Map.of("damage_taken", (long) damage),
                      bound -> {
                        throw new IllegalStateException("A damage predicate does not roll");
                      }))) return true;
    }
    return false;
  }

  public static String chooseCondition(Definition definition, int d100) {
    if (d100 < 1 || d100 > 100) throw new IllegalArgumentException("Expected a d100 result");
    int to = 0;
    for (var choice : records(definition, "conditionChoice")) {
      to = Math.addExact(to, ((Number) choice.get("weight")).intValue());
      if (d100 <= to) return SpellDefinition.text(choice, "condition");
    }
    throw new IllegalArgumentException("Condition weights do not cover the d100");
  }

  public static List<String> flags(Definition definition) {
    if (!(definition.fields().get("flags") instanceof List<?> flags)) return List.of();
    return flags.stream().map(String.class::cast).toList();
  }

  private static boolean isActive(Affliction instance, long now) {
    return instance.state() == Affliction.State.ACTIVE
        && instance.timing().applied()
        && (instance.endsAt() == null || instance.endsAt() > now);
  }

  private static List<Map<?, ?>> records(Definition definition, String field) {
    var value = definition.fields().get(field);
    return value instanceof List<?> rows
        ? rows.stream().map(SpellDefinition::object).toList()
        : List.of();
  }

  private static RollKind rollKind(String key) {
    return switch (key) {
      case "attack" -> RollKind.ATTACK;
      case "save" -> RollKind.SAVING_THROW;
      case "check" -> RollKind.ABILITY_CHECK;
      case "damage" -> RollKind.DAMAGE;
      case "initiative" -> RollKind.INITIATIVE;
      case "death_save" -> RollKind.DEATH_SAVE;
      default -> throw new IllegalArgumentException("Unknown affliction roll kind " + key);
    };
  }
}
