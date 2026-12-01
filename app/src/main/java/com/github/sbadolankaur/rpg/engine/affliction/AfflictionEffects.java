package com.github.sbadolankaur.rpg.engine.affliction;

import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import com.github.sbadolankaur.rpg.engine.kernel.AdvantageSources;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * What the live afflictions of a creature do (RS-MAD-008 to 011). Only ACTIVE instances have
 * effects: a suppressed instance has none while it keeps counting, and an ended one has none. Each
 * effect carries the id of its instance as its source tag, so ending an instance removes exactly
 * its own effects and cannot remove another source's. Conditions do not stack: two instances that
 * give one condition leave it applied until the last of them ends.
 */
public final class AfflictionEffects {
  private AfflictionEffects() {}

  /** A disadvantage of one instance. */
  public record ActiveModifier(UUID instance, AdvantageSources.Source source) {}

  /** The text of a FLAG for the DM and the player. */
  public record FlagText(UUID instance, String text) {}

  /** A saving throw that a trigger asks for. The application makes it and applies the effect. */
  public record SaveRequest(
      UUID instance, UUID creature, String ability, int dc, String effect, long seconds) {}

  /** The instances after the damage, and the saving throws the triggers ask for. */
  public record DamageResult(List<Affliction> afflictions, List<SaveRequest> requests) {}

  /** The conditions the instances give, each with the instance as its source. */
  public static List<ConditionInstance> conditions(
      List<Affliction> afflictions, Function<String, AfflictionDefinition> definitions) {
    var result = new ArrayList<ConditionInstance>();
    for (var affliction : active(afflictions)) {
      for (var effect : effectsOf(affliction, definitions)) {
        if (effect instanceof AfflictionEffect.Condition condition) {
          var end =
              affliction.endsAt() == null
                  ? ConditionInstance.End.untilDispelled()
                  : ConditionInstance.End.clock(affliction.endsAt());
          result.add(new ConditionInstance(condition.condition(), affliction.id(), end));
        }
      }
    }
    return List.copyOf(result);
  }

  /** The distinct condition keys that apply, however many instances give them. */
  public static Set<String> conditionKeys(
      List<Affliction> afflictions, Function<String, AfflictionDefinition> definitions) {
    var keys = new HashSet<String>();
    for (var instance : conditions(afflictions, definitions)) keys.add(instance.key());
    return Set.copyOf(keys);
  }

  public static List<ActiveModifier> modifiers(
      List<Affliction> afflictions, Function<String, AfflictionDefinition> definitions) {
    var result = new ArrayList<ActiveModifier>();
    for (var affliction : active(afflictions)) {
      for (var effect : effectsOf(affliction, definitions)) {
        if (effect instanceof AfflictionEffect.Modifier modifier) {
          for (var source : modifier.sources()) {
            result.add(new ActiveModifier(affliction.id(), source));
          }
        }
      }
    }
    return List.copyOf(result);
  }

  /** The flags, shown and never enforced (RS-MAD-013). */
  public static List<FlagText> flags(
      List<Affliction> afflictions, Function<String, AfflictionDefinition> definitions) {
    var result = new ArrayList<FlagText>();
    for (var affliction : active(afflictions)) {
      for (var effect : effectsOf(affliction, definitions)) {
        if (effect instanceof AfflictionEffect.Flag flag) {
          result.add(new FlagText(affliction.id(), flag.text()));
        }
      }
    }
    return List.copyOf(result);
  }

  /**
   * The creature took damage. Triggers of active instances run in the order of the list. An
   * instance whose trigger ends it ends now with the reason DAMAGED, and its effects go with it. A
   * suppressed instance does not run its triggers.
   */
  public static DamageResult onDamageTaken(
      List<Affliction> afflictions, Function<String, AfflictionDefinition> definitions, long now) {
    var result = new ArrayList<Affliction>();
    var requests = new ArrayList<SaveRequest>();
    for (var affliction : afflictions) {
      var current = affliction;
      if (affliction.state() == Affliction.State.ACTIVE) {
        for (var effect : effectsOf(affliction, definitions)) {
          if (current.state() != Affliction.State.ACTIVE) break;
          if (!(effect instanceof AfflictionEffect.Trigger trigger)
              || trigger.point() != AfflictionEffect.TriggerPoint.AFTER_DAMAGE_TAKEN) {
            continue;
          }
          switch (trigger.action()) {
            case AfflictionEffect.TriggerAction.EndInstance end ->
                current = current.ended(now, Affliction.DAMAGED);
            case AfflictionEffect.TriggerAction.SaveOrEffect save ->
                requests.add(
                    new SaveRequest(
                        affliction.id(),
                        affliction.creature(),
                        save.ability(),
                        save.dc(),
                        save.effect(),
                        save.seconds()));
          }
        }
      }
      result.add(current);
    }
    return new DamageResult(List.copyOf(result), List.copyOf(requests));
  }

  private static List<Affliction> active(List<Affliction> afflictions) {
    var active = new ArrayList<Affliction>();
    for (var affliction : afflictions) {
      if (affliction.state() == Affliction.State.ACTIVE) active.add(affliction);
    }
    return active;
  }

  private static List<AfflictionEffect> effectsOf(
      Affliction affliction, Function<String, AfflictionDefinition> definitions) {
    if (affliction.definitionKey() == null) return List.of();
    var definition = definitions.apply(affliction.definitionKey());
    return definition == null ? List.of() : definition.effects();
  }
}
