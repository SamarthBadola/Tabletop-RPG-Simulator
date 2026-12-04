package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.engine.kernel.DurationKind;
import com.github.sbadolankaur.rpg.engine.spell.ConcentrationRules;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class SpellFocus {
  static final String HASTE = "srd-5.1:haste";
  static final String HASTED = "srd-5.1:hasted";
  static final String LETHARGY = "srd-5.1:haste-lethargy";
  private static final String MARKER = "concentration:";

  private SpellFocus() {}

  static void resolve(Context context, CombatSpellcasting.Concentration request) {
    if (context.table.phase() != EncounterState.Phase.ACTIVE || request.caster() == null)
      throw CombatSpellcasting.invalid("combatantId", "INCORRECT");
    var caster = CombatActions.target(context, request.caster());
    if (caster.vitals().effects().stream().noneMatch(SpellFocus::isMarker))
      throw CombatSpellcasting.invalid("combatantId", "INCORRECT");
    if (request.dc() == null) {
      end(context, request.caster(), "VOLUNTARY");
    } else {
      if (request.dc() < 1 || request.dc() > 40)
        throw CombatSpellcasting.invalid("dc", "OUT_OF_RANGE");
      save(context, request.caster(), request.dc());
    }
  }

  static void start(Context context, UUID caster, SpellDefinition spell, int slot) {
    var marker = marker(caster, spell, slot, context.seconds, context.spellEffectSource());
    CombatEffects.add(context, context.creature(caster), marker);
    context.dm(
        "ConcentrationStarted",
        Map.of(
            "combatantId",
            caster,
            "spellKey",
            spell.key(),
            "slotLevel",
            slot,
            "endsAtSeconds",
            marker.end().seconds()));
  }

  static void hold(Context context, UUID caster, SpellDefinition spell, int slot, int dueRound) {
    var end = ConditionInstance.End.turn(DurationKind.UNTIL_TURN_START, dueRound, caster);
    var marker =
        new ConditionInstance(MARKER + spell.key(), context.spellEffectSource(), end)
            .fromSpell(
                new ConditionInstance.SpellTag(spell.key(), caster, slot, null, context.seconds));
    CombatEffects.add(context, context.creature(caster), marker);
    context.dm(
        "ConcentrationStarted",
        Map.of(
            "combatantId",
            caster,
            "spellKey",
            spell.key(),
            "slotLevel",
            slot,
            "endsAtTurn",
            dueRound));
  }

  static void expireReadied(Context context, UUID caster, boolean finished) {
    var pending = context.creature(caster).entry().tactics().pendingSpells();
    if (pending.stream()
        .anyMatch(spell -> spell.held() && (finished || spell.dueRound() <= context.table.round())))
      end(context, caster, finished ? "ENCOUNTER_ENDED" : "DURATION");
  }

  static ConditionInstance marker(
      UUID caster, SpellDefinition spell, int slot, long startedAt, UUID source) {
    long deadline = Math.addExact(startedAt, durationSeconds(spell, slot));
    var end = new ConditionInstance.End(DurationKind.CONCENTRATION, null, deadline, null);
    return new ConditionInstance(MARKER + spell.key(), source, end)
        .fromSpell(new ConditionInstance.SpellTag(spell.key(), caster, slot, null, startedAt));
  }

  static long durationSeconds(SpellDefinition spell, int slot) {
    var duration = spell.section("duration");
    var formula = SpellDefinition.text(duration, "max");
    if (!formula.isEmpty()) {
      var type = com.github.sbadolankaur.rpg.engine.content.ContentExpression.Type.INT;
      return (Long)
          com.github.sbadolankaur.rpg.engine.content.ContentExpression.parse(
                  formula, Map.of("slot_level", type, "spell_level", type))
              .evaluate(
                  Map.of("slot_level", (long) slot, "spell_level", (long) spell.level()),
                  bound -> {
                    throw new IllegalStateException("Concentration duration may not roll dice");
                  });
    }
    return 60;
  }

  static List<?> hasteActions(
      com.github.sbadolankaur.rpg.engine.content.ContentSet content,
      java.util.Set<String> conditions) {
    if (!conditions.contains(HASTED)) return List.of();
    var spell = SpellDefinition.find(content, HASTE).orElse(null);
    if (spell == null) return List.of();
    return CombatSpellcasting.sections(spell, "effects").stream()
        .filter(effect -> "grant_action".equals(effect.get("type")))
        .map(effect -> SpellRemedies.keys(effect, "only"))
        .findFirst()
        .orElse(List.of());
  }

  static void haste(Context context, UUID caster, UUID target, int slot) {
    var effect =
        new ConditionInstance(
                HASTED,
                context.spellEffectSource(),
                new ConditionInstance.End(
                    DurationKind.CONCENTRATION, null, Math.addExact(context.seconds, 60), null))
            .fromSpell(new ConditionInstance.SpellTag(HASTE, caster, slot, null, context.seconds));
    CombatEffects.add(context, context.creature(target), effect);
  }

  static void end(Context context, UUID caster, String reason) {
    var marker =
        context.creature(caster).vitals().effects().stream()
            .filter(SpellFocus::isMarker)
            .findFirst()
            .orElse(null);
    if (marker == null) return;
    var currentCaster = context.creature(caster).entry();
    var pending = currentCaster.tactics().pendingSpells();
    var remaining =
        pending.stream()
            .filter(spell -> !spell.held() || !spell.instance().equals(marker.source()))
            .toList();
    if (!remaining.equals(pending))
      context.update(currentCaster.tactics(currentCaster.tactics().pendingSpells(remaining)));
    for (UUID target : context.entries.keySet()) {
      var creature = context.creature(target);
      boolean hasHaste =
          creature.vitals().effects().stream()
              .anyMatch(
                  effect -> HASTED.equals(effect.key()) && marker.source().equals(effect.source()));
      boolean heldAffliction =
          creature.vitals().effects().stream()
              .anyMatch(effect -> SpellAfflictions.heldBy(effect, marker.source()));
      CombatEffects.removeAfflictionEffects(context, creature, marker.source());
      if (heldAffliction) SpellAfflictions.reconcile(context, target);
      if (hasHaste && context.table.phase() == EncounterState.Phase.ACTIVE) {
        int next =
            creature.entry().tactics().lastTurn() < context.table.round()
                ? context.table.round()
                : context.table.round() + 1;
        CombatEffects.add(
            context,
            context.creature(target),
            new ConditionInstance(
                LETHARGY,
                marker.source(),
                context.scene
                    ? ConditionInstance.End.clock(Math.addExact(context.seconds, 6))
                    : ConditionInstance.End.turn(DurationKind.UNTIL_TURN_END, next, target)));
      }
    }
    if (context.observesSpellLight()) context.removeSpellLight(marker.source());
    MonsterTraits.releaseBound(context, marker.source());
    context.dm(
        "ConcentrationEnded",
        Map.of(
            "combatantId",
            caster,
            "spellKey",
            marker.key().substring(MARKER.length()),
            "reason",
            reason));
  }

  static boolean isMarker(ConditionInstance effect) {
    return effect.concentrationRecord();
  }

  static void checkExpiry(Context context, UUID caster) {
    var creature = context.creature(caster);
    var marker =
        creature.vitals().effects().stream().filter(SpellFocus::isMarker).findFirst().orElse(null);
    if (marker == null) return;
    if (creature.incapacitated()) end(context, caster, "INCAPACITATED");
    else if (marker.end().seconds() != null && marker.end().seconds() <= context.seconds)
      end(context, caster, "DURATION");
  }

  static void afterDamage(Context context, UUID caster, int amount) {
    var creature = context.creature(caster);
    if (creature.vitals().effects().stream().noneMatch(SpellFocus::isMarker)) {
      if (amount > 0 && context.concentrationFailed.contains(caster))
        context.dm(
            "ConcentrationSaveSkipped",
            Map.of(
                "combatantId",
                caster,
                "dc",
                ConcentrationRules.afterDamage(amount, false).saveDc()));
      return;
    }
    var check = ConcentrationRules.afterDamage(amount, creature.incapacitated());
    if (check.endsImmediately()) {
      end(
          context,
          caster,
          creature.vitals().health().state().name().equals("DEAD") ? "DEAD" : "INCAPACITATED");
    } else if (check.requiresSave()) {
      save(context, caster, check.saveDc());
    }
  }

  private static void save(Context context, UUID caster, int dc) {
    var outcomes =
        CombatActions.resolveCheck(
            context,
            new CombatActions.Check(
                context.table.acting(),
                List.of(caster),
                Ability.CON,
                null,
                dc,
                true,
                Map.of(),
                null,
                null,
                false,
                false,
                false,
                null),
            true);
    if (!Boolean.TRUE.equals(outcomes.getFirst().get("success"))) {
      context.concentrationFailed.add(caster);
      end(context, caster, "SAVE_FAILED");
    }
  }
}
