package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Phase;
import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import com.github.sbadolankaur.rpg.engine.fall.DmEnteredFallDistance;
import com.github.sbadolankaur.rpg.engine.fall.FallRequest;
import com.github.sbadolankaur.rpg.engine.fall.FallRules;
import com.github.sbadolankaur.rpg.engine.kernel.DurationKind;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

final class CombatEnvironment {
  private static final DmEnteredFallDistance DISTANCE = new DmEnteredFallDistance();

  private CombatEnvironment() {}

  static void fall(Context context, Encounters.FallInput request, String cause) {
    if (context.table.phase() != Phase.ACTIVE) {
      throw new CampaignException(CampaignException.Code.NOT_YOUR_TURN);
    }
    CombatActions.target(context, request.targetId());
    int feet =
        FallRules.roundedDistance(
            DISTANCE, new FallRequest(request.targetId(), request.distanceFeet()));
    land(context, request.targetId(), request.distanceFeet(), feet, request.overrideDice(), cause);
  }

  static void land(
      Context context,
      UUID targetId,
      int enteredFeet,
      int feet,
      Integer overrideDice,
      String cause) {
    var target = context.creature(targetId);
    boolean immune = CombatActions.defense(target, "immunity", "bludgeoning", true);
    var landing = FallRules.landing(feet, overrideDice, false, immune);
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
    if (overrideDice != null) details.put("overrideDice", overrideDice);
    details.put("damageDice", landing.avoidsDamage() ? 0 : landing.dice());
    details.put("rolledDamage", damage);
    details.put("prone", landing.prone());
    context.dm("FallResolved", details);
    context.result("fall", details);
  }
}
