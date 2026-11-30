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

final class CombatEnvironment {
  private static final DmEnteredFallDistance DISTANCE = new DmEnteredFallDistance();

  private CombatEnvironment() {}

  static void fall(Context context, Encounters.FallInput request, String cause) {
    if (context.table.phase() != Phase.ACTIVE) {
      throw new CampaignException(CampaignException.Code.NOT_YOUR_TURN);
    }
    var target = CombatActions.target(context, request.targetId());
    int feet =
        FallRules.roundedDistance(
            DISTANCE, new FallRequest(request.targetId(), request.distanceFeet()));
    boolean immune = CombatActions.defense(target, "immunity", "bludgeoning", true);
    var landing = FallRules.landing(feet, request.overrideDice(), false, immune);
    int damage = 0;
    if (landing.damage() != null) {
      damage =
          CombatSpellcasting.formula(
              context, "Falling damage", request.targetId(), landing.damage(), Map.of());
      CombatSpellcasting.environmentalDamage(context, request.targetId(), "bludgeoning", damage);
    }
    if (landing.prone()) {
      CombatEffects.add(
          context,
          context.creature(request.targetId()),
          new ConditionInstance(
              "srd-5.1:prone",
              context.rootActionId,
              new ConditionInstance.End(DurationKind.UNTIL_DISPELLED, null, null, null)));
    }
    var details = new LinkedHashMap<String, Object>();
    details.put("targetId", request.targetId());
    details.put("cause", cause);
    details.put("distanceFeet", request.distanceFeet());
    details.put("roundedFeet", feet);
    if (request.overrideDice() != null) details.put("overrideDice", request.overrideDice());
    details.put("damageDice", landing.avoidsDamage() ? 0 : landing.dice());
    details.put("rolledDamage", damage);
    details.put("prone", landing.prone());
    context.dm("FallResolved", details);
    context.result("fall", details);
  }
}
