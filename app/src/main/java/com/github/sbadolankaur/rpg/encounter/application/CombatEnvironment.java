package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Phase;
import com.github.sbadolankaur.rpg.engine.affliction.Breath;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth;
import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import com.github.sbadolankaur.rpg.engine.fall.DmEnteredFallDistance;
import com.github.sbadolankaur.rpg.engine.fall.FallRequest;
import com.github.sbadolankaur.rpg.engine.fall.FallRules;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.engine.kernel.DurationKind;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class CombatEnvironment {
  private static final DmEnteredFallDistance DISTANCE = new DmEnteredFallDistance();

  private CombatEnvironment() {}

  static void changeBreath(Context context, Encounters.BreathChange request) {
    if (context.table.phase() != Phase.ACTIVE)
      throw new CampaignException(CampaignException.Code.NOT_YOUR_TURN);
    var target = CombatActions.target(context, request.targetId());
    var next =
        switch (request.breath()) {
          case HOLD -> target.entry().breath().startHolding(context.seconds);
          case CHOKE -> target.entry().breath().startChoking(target.abilities().get(Ability.CON));
          case BREATHE -> target.entry().breath().breathes();
        };
    setBreath(context, target.entry(), next);
    context.result("breath", next);
  }

  static void advanceBreath(Context context) {
    for (var entry : List.copyOf(context.entries.values())) {
      if (!Encounters.present(entry) || entry.breath().state() != Breath.State.HOLDING) continue;
      var target = context.creature(entry.id());
      if (target.vitals().health().state() == CombatHealth.State.DEAD) continue;
      setBreath(
          context,
          entry,
          entry.breath().advanceClock(context.seconds, target.abilities().get(Ability.CON)));
    }
  }

  static void startTurn(Context context, UUID id) {
    var entry = context.entries.get(id);
    var step = entry.breath().startOfTurn();
    setBreath(context, entry, step.breath());
    if (step.droppedToZero()) {
      var target = context.creature(id);
      var health = target.vitals().health();
      if (health.state() == CombatHealth.State.ALIVE || health.state() == CombatHealth.State.STABLE)
        context.health(target, CombatHealth.of(0, health.maximum(), health.temporary()));
    }
  }

  private static void setBreath(Context context, EncounterState.Entry entry, Breath breath) {
    if (entry.breath().equals(breath)) return;
    context.update(entry.breath(breath));
    context.dm("BreathChanged", Map.of("combatantId", entry.id(), "breath", breath));
  }

  static CombatHealth limitRecovery(Breath breath, CombatHealth before, CombatHealth next) {
    if (!breath.suffocating()
        || before.state() != CombatHealth.State.DYING
        || next.state() != CombatHealth.State.ALIVE && next.state() != CombatHealth.State.STABLE)
      return next;
    return new CombatHealth(
        0,
        next.maximum(),
        next.temporary(),
        CombatHealth.State.DYING,
        before.successes(),
        before.failures());
  }

  static void fall(Context context, Encounters.FallInput request, String cause) {
    if (context.table.phase() != Phase.ACTIVE) {
      throw new CampaignException(CampaignException.Code.NOT_YOUR_TURN);
    }
    CombatActions.target(context, request.targetId());
    int feet =
        FallRules.roundedDistance(
            DISTANCE, new FallRequest(request.targetId(), request.distanceFeet()));
    EncounterFalls.begin(
        context, request.targetId(), request.distanceFeet(), feet, request.overrideDice(), cause);
  }

  static void land(
      Context context,
      UUID targetId,
      int enteredFeet,
      int feet,
      Integer overrideDice,
      String cause) {
    land(context, targetId, enteredFeet, feet, overrideDice, cause, false, null);
  }

  static void land(
      Context context,
      UUID targetId,
      int enteredFeet,
      int feet,
      Integer overrideDice,
      String cause,
      boolean protectedFromDamage,
      UUID fallId) {
    var target = context.creature(targetId);
    boolean immune = CombatActions.defense(target, "immunity", "bludgeoning", true);
    var landing = FallRules.landing(feet, overrideDice, protectedFromDamage, immune);
    int damage = 0;
    if (landing.damage() != null) {
      damage =
          CombatSpellcasting.formula(
              context, "Falling damage", targetId, landing.damage(), Map.of());
      CombatSpellcasting.environmentalDamage(context, targetId, "bludgeoning", damage);
    }
    if (landing.prone()) {
      CombatEffects.add(
          context,
          context.creature(targetId),
          new ConditionInstance(
              "srd-5.1:prone",
              context.rootActionId,
              new ConditionInstance.End(DurationKind.UNTIL_DISPELLED, null, null, null)));
    }
    var details = new LinkedHashMap<String, Object>();
    details.put("targetId", targetId);
    details.put("cause", cause);
    details.put("distanceFeet", enteredFeet);
    details.put("roundedFeet", feet);
    if (fallId != null) {
      details.put("fallId", fallId);
      details.put("state", "LANDED");
      details.put("remainingFeet", 0);
    }
    if (overrideDice != null) details.put("overrideDice", overrideDice);
    details.put("damageDice", landing.avoidsDamage() ? 0 : landing.dice());
    details.put("rolledDamage", damage);
    details.put("prone", landing.prone());
    context.dm("FallResolved", details);
    context.result("fall", details);
  }
}
