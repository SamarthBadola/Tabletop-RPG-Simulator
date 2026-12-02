package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.Creature;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.engine.combat.CombatRolls.Cover;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Offer;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Option;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Point;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Step;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class FallReactions {
  private static final String FEATHER_FALL = "srd-5.1:feather-fall";
  private static final String CANCEL = "cancel-fall";
  private static final int MAXIMUM_TARGETS = 5;

  private FallReactions() {}

  static boolean cancelled(Context context, UUID target) {
    var option = new Option(CANCEL, "Cancel fall", false, null, 0);
    return CANCEL.equals(
        context
            .reactions()
            .choose(Point.ON_FALL, Step.ACTING_RESULT, target, List.of(option), null));
  }

  static void offerFeatherFall(Context context, UUID falling) {
    var spell = SpellDefinition.find(context.content, FEATHER_FALL).orElse(null);
    if (spell == null || context.activeFall(falling).protectedAt(context.seconds)) return;
    var target = context.creature(falling);
    context
        .reactions()
        .window(
            Point.ON_FALL,
            () -> offers(context, target, spell),
            null,
            (caster, key) -> cast(context, falling, spell, caster, key));
  }

  private static List<Offer> offers(Context context, Creature target, SpellDefinition spell) {
    if (context.activeFall(target.entry().id()).protectedAt(context.seconds)) return List.of();
    return context.entries.values().stream()
        .filter(Encounters::present)
        .filter(entry -> entry.initiative() != null)
        .map(entry -> context.creature(entry.id()))
        .filter(caster -> reachable(context, caster, target, spell.rangeFeet()))
        .flatMap(caster -> SpellReactions.reactionSlots(context, caster, FEATHER_FALL, 0).stream())
        .toList();
  }

  private static void cast(
      Context context, UUID falling, SpellDefinition spell, UUID casterId, String key) {
    var caster = context.creature(casterId);
    var candidates =
        context.entries.values().stream()
            .filter(Encounters::present)
            .filter(entry -> context.activeFall(entry.id()) != null)
            .sorted(Encounters.ORDER)
            .map(entry -> context.creature(entry.id()))
            .filter(target -> reachable(context, caster, target, spell.rangeFeet()))
            .toList();
    var targets = targets(context, casterId, candidates);
    int slot = Integer.parseInt(key.substring(key.indexOf('/') + 1));
    var result = SpellReactions.castReaction(context, casterId, spell.key(), slot, targets);
    if (result == null) return;
    long expires =
        Math.addExact(
            context.seconds,
            spell.section("duration").get("seconds") instanceof Number seconds
                ? seconds.longValue()
                : 60);
    for (UUID id : targets) {
      context.saveFall(context.activeFall(id).protectUntil(expires));
    }
    context.dm(
        "FeatherFallApplied",
        Map.of(
            "casterId",
            casterId,
            "fallingCreatureId",
            falling,
            "targetIds",
            targets,
            "expiresAt",
            expires));
  }

  private static List<UUID> targets(Context context, UUID caster, List<Creature> candidates) {
    if (candidates.size() == 1) return List.of(candidates.getFirst().entry().id());
    var picked = new ArrayList<UUID>();
    while (picked.size() < MAXIMUM_TARGETS && picked.size() < candidates.size()) {
      var options = new ArrayList<Option>();
      for (var candidate : candidates) {
        UUID id = candidate.entry().id();
        if (!picked.contains(id))
          options.add(new Option(id.toString(), candidate.name(), false, null, 0));
      }
      if (!picked.isEmpty()) options.add(new Option("done", "No more targets", false, null, 0));
      String choice =
          context.reactions().followUp(Point.ON_FALL, Step.DEFENDING_RESULT, caster, options);
      if ("done".equals(choice)) break;
      picked.add(UUID.fromString(choice));
    }
    return List.copyOf(picked);
  }

  private static boolean reachable(Context context, Creature caster, Creature target, int feet) {
    if (caster.entry().id().equals(target.entry().id())) return true;
    return MappedEncounters.inRange(context, caster, target, feet)
        && MappedEncounters.cover(context, caster, target) != Cover.TOTAL;
  }
}
