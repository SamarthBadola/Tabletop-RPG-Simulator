package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.encounter.application.CombatSpellcasting.invalid;

import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.engine.affliction.Affliction;
import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import com.github.sbadolankaur.rpg.engine.kernel.DurationKind;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class SpellAfflictions {
  private static final String MARKER = ConditionInstance.AFFLICTION_SUPPRESSION_PREFIX;

  private SpellAfflictions() {}

  static Map<?, ?> cureEffect(List<Map<?, ?>> effects) {
    return effects.stream()
        .filter(effect -> "ends_affliction".equals(effect.get("type")))
        .findFirst()
        .orElse(Map.of());
  }

  static void validateCure(
      Context context, CombatSpellcasting.Cast cast, Map<?, ?> effect, List<UUID> targets) {
    if (cast.conditionKey() != null) throw invalid("conditionKey", "INCORRECT");
    if (cast.effectId() == null) return;
    if (targets.size() != 1
        || instances(context, targets.getFirst(), effect).stream()
            .noneMatch(instance -> instance.id().equals(cast.effectId())))
      throw invalid("effectId", "INCORRECT");
  }

  static void cure(
      Context context, CombatSpellcasting.Cast cast, List<UUID> targets, Map<?, ?> effect) {
    boolean dmJudged = Boolean.TRUE.equals(effect.get("dmJudged"));
    for (UUID target : targets) {
      var instances = instances(context, target, effect);
      if (dmJudged && cast.effectId() == null) {
        if (instances.isEmpty()) continue;
        var data =
            Map.of(
                "targetId",
                target,
                "afflictionIds",
                instances.stream().map(Affliction::id).toList());
        context.dm("AfflictionCureOffered", data);
        context.result("afflictionCureOffer", data);
        continue;
      }
      for (var instance : instances) {
        if (cast.effectId() != null && !cast.effectId().equals(instance.id())) continue;
        context.disableUndo();
        context.affliction(target, instance.cure(context.seconds));
        CombatEffects.removeAfflictionEffects(context, context.creature(target), instance.id());
        context.dm(
            "AfflictionEnded",
            Map.of("targetId", target, "afflictionId", instance.id(), "reason", Affliction.CURED));
      }
    }
  }

  static void suppress(
      Context context,
      UUID target,
      SpellDefinition spell,
      UUID caster,
      int slot,
      Map<?, ?> effect) {
    long deadline = Math.addExact(context.seconds, SpellFocus.durationSeconds(spell, slot));
    UUID source = context.spellEffectSource();
    for (var instance : instances(context, target, effect)) {
      if (!instance.timing().applied()) continue;
      context.disableUndo();
      var tracked =
          new ConditionInstance(
                  MARKER + instance.id(),
                  source,
                  new ConditionInstance.End(DurationKind.CONCENTRATION, null, deadline, null))
              .fromSpell(
                  new ConditionInstance.SpellTag(spell.key(), caster, slot, null, context.seconds));
      CombatEffects.add(context, context.creature(target), tracked);
      long until =
          instance.timing().suppressedUntil() == null
              ? deadline
              : Math.max(deadline, instance.timing().suppressedUntil());
      var updated =
          instance
              .suppressed()
              .advance(
                  instance.timing().suppression(until), instance.progress(), instance.endsAt());
      context.affliction(target, updated);
      CombatEffects.removeAfflictionEffects(context, context.creature(target), instance.id());
      context.dm(
          "AfflictionSuppressed",
          Map.of("targetId", target, "afflictionId", instance.id(), "until", until));
    }
  }

  static boolean heldBy(ConditionInstance effect, UUID source) {
    return effect.key().startsWith(MARKER) && source.equals(effect.source());
  }

  static void reconcile(Context context, UUID target) {
    var suppressed =
        context.afflictions(target).values().stream()
            .filter(
                instance ->
                    instance.state() == Affliction.State.SUPPRESSED
                        && instance.timing().suppressedUntil() != null)
            .sorted(Comparator.comparing(Affliction::id))
            .toList();
    for (var instance : suppressed) {
      String key = MARKER + instance.id();
      var latest =
          context.creature(target).vitals().effects().stream()
              .filter(
                  effect ->
                      key.equals(effect.key())
                          && effect.end().seconds() != null
                          && effect.end().seconds() > context.seconds)
              .map(effect -> effect.end().seconds())
              .max(Long::compare);
      if (latest.isPresent()) {
        if (!latest.get().equals(instance.timing().suppressedUntil())) {
          context.disableUndo();
          context.affliction(
              target,
              instance.advance(
                  instance.timing().suppression(latest.get()),
                  instance.progress(),
                  instance.endsAt()));
        }
        continue;
      }
      long at = Math.min(context.seconds, instance.timing().suppressedUntil());
      if (instance.endsAt() != null && instance.endsAt() <= at) continue;
      context.disableUndo();
      var active =
          instance
              .resumed()
              .advance(instance.timing().suppression(null), instance.progress(), instance.endsAt());
      context.affliction(target, active);
      if (instance.endsAt() == null || instance.endsAt() > context.seconds)
        context
            .content
            .find("affliction", instance.definitionKey())
            .ifPresent(def -> CombatAfflictions.applyConditions(context, target, def, active));
      context.dmAt(
          "AfflictionResumed", at, Map.of("targetId", target, "afflictionId", instance.id()));
    }
  }

  private static List<Affliction> instances(Context context, UUID target, Map<?, ?> effect) {
    var kinds = SpellRemedies.keys(effect, "kinds");
    return context.afflictions(target).values().stream()
        .filter(
            instance ->
                SpellRemedies.active(instance, context.seconds)
                    && kinds.contains(instance.kind().name()))
        .sorted(Comparator.comparing(Affliction::id))
        .toList();
  }
}
