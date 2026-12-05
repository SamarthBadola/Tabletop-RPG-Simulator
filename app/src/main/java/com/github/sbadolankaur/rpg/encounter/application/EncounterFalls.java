package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.encounter.persistence.FallStore.Event;
import com.github.sbadolankaur.rpg.engine.fall.Fall;
import com.github.sbadolankaur.rpg.engine.fall.FallState;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Encounter adapter for RS-ENV-035 to RS-ENV-042 and the existing reaction replay. */
final class EncounterFalls {
  private static final String DESCENT_SETTING = "fallDescentPerRound";
  private static final int FEATHER_DESCENT_FEET = 60;

  private EncounterFalls() {}

  static void begin(
      Context context, UUID target, int entered, int feet, Integer dice, String cause) {
    if (context.geometry == EncounterGeometry.UNMAPPED) {
      CombatEnvironment.land(context, target, entered, feet, dice, cause);
      return;
    }
    var fall = Fall.pending(context.nextDamageInstance(), target, feet, cause, dice);
    start(context, List.of(new LandingInput(fall, entered)));
  }

  static void beginHazardFalls(Context context, List<Fall> falls) {
    if (context.geometry == EncounterGeometry.UNMAPPED) {
      for (var fall : falls)
        CombatEnvironment.land(
            context,
            fall.creature(),
            fall.distanceFeet(),
            fall.distanceFeet(),
            fall.overrideDice(),
            fall.cause());
      return;
    }
    start(
        context, falls.stream().map(fall -> new LandingInput(fall, fall.distanceFeet())).toList());
  }

  private record LandingInput(Fall fall, int enteredFeet) {}

  private static void start(Context context, List<LandingInput> falls) {
    if (falls.isEmpty()) return;
    context.preflight(List.of(DESCENT_SETTING));
    var targets = new ArrayList<UUID>();
    for (var input : falls) {
      var fall = input.fall();
      var target = fall.creature();
      var position = context.creature(target).entry().position();
      if (position == null || context.activeFall(target) != null)
        throw CombatSpellcasting.invalid("targetId", "INCORRECT");
      var event = new Event(fall, position, input.enteredFeet(), null);
      context.stageFall(event);
      context.dm("FallBegan", details(event));
      targets.add(target);
    }
    for (UUID target : targets) {
      var event = context.activeFall(target);
      advance(context, event);
    }
  }

  static void endTurn(Context context, UUID target) {
    if (context.geometry == EncounterGeometry.UNMAPPED) return;
    var event = context.activeFall(target);
    if (event == null) return;
    context.preflight(List.of(DESCENT_SETTING));
    advance(context, event);
  }

  private static void advance(Context context, Event event) {
    UUID target = event.fall().creature();
    if (FallReactions.cancelled(context, target)) {
      var cancelled = event.withFall(event.fall().cancel());
      context.saveFall(cancelled);
      context.dm("FallCancelled", details(cancelled));
      context.result("fall", details(cancelled));
      return;
    }
    FallReactions.offerFeatherFall(context, target);
    event = context.activeFall(target);
    var fall = event.fall();
    boolean protectedNow = event.protectedAt(context.seconds);
    int descent = context.setting(DESCENT_SETTING, Long.class).intValue();
    if (descent > 0 && protectedNow) descent = FEATHER_DESCENT_FEET;
    var progressed =
        fall.state() == FallState.PENDING ? fall.begin(descent) : fall.endOfTurn(descent);
    var next = event.withFall(progressed);
    context.saveFall(next);
    if (progressed.landed()) {
      CombatEnvironment.land(
          context,
          target,
          event.enteredFeet(),
          progressed.distanceFeet(),
          progressed.overrideDice(),
          progressed.cause(),
          protectedNow,
          progressed.id());
    } else {
      context.dm("FallDescended", details(next));
      context.result("fall", details(next));
    }
  }

  private static Map<String, Object> details(Event event) {
    var fall = event.fall();
    return Map.of(
        "fallId",
        fall.id(),
        "targetId",
        fall.creature(),
        "state",
        fall.state(),
        "distanceFeet",
        event.enteredFeet(),
        "roundedFeet",
        fall.distanceFeet(),
        "remainingFeet",
        fall.remainingFeet(),
        "cause",
        fall.cause(),
        "start",
        event.start());
  }
}
