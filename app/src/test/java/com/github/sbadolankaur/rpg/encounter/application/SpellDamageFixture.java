package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import java.util.UUID;

public final class SpellDamageFixture {
  private SpellDamageFixture() {}

  // WE-4 puts two independent damage sources in a single command.
  public static void arrowAndFireBreath(
      EncounterCommands commands,
      UUID campaign,
      UUID encounter,
      UUID dm,
      Envelope envelope,
      UUID target) {
    commands.run(
        campaign,
        encounter,
        dm,
        envelope,
        "we4-damage",
        target,
        true,
        context -> {
          context.rootActionId = envelope.actionId();
          CombatSpellcasting.damage(context, target, "piercing", 7);
          CombatSpellcasting.damage(context, target, "fire", 26);
        });
  }
}
