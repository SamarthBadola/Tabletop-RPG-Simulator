package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Audience;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Change;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Reply;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.campaign.application.CampaignSettings;
import com.github.sbadolankaur.rpg.campaign.application.CampaignTimeEffects;
import com.github.sbadolankaur.rpg.character.application.Characters;
import com.github.sbadolankaur.rpg.character.persistence.CharacterStore;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Phase;
import com.github.sbadolankaur.rpg.encounter.persistence.EncounterStore;
import com.github.sbadolankaur.rpg.encounter.persistence.EncounterStore.AmmunitionStack;
import com.github.sbadolankaur.rpg.engine.equipment.Ammunition;
import com.github.sbadolankaur.rpg.engine.equipment.AmmunitionRecovery;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class AmmunitionRecoveries {
  private final CampaignCommands commands;
  private final CampaignSettings settings;
  private final CampaignTimeEffects time;
  private final EncounterStore encounters;
  private final CharacterStore characters;
  private final Characters sheets;

  AmmunitionRecoveries(
      CampaignCommands commands,
      CampaignSettings settings,
      CampaignTimeEffects time,
      EncounterStore encounters,
      CharacterStore characters,
      Characters sheets) {
    this.commands = commands;
    this.settings = settings;
    this.time = time;
    this.encounters = encounters;
    this.characters = characters;
    this.sheets = sheets;
  }

  public List<AmmunitionStack> available(UUID campaign, UUID encounter, UUID dm) {
    if (rule(campaign, dm) == AmmunitionRecovery.NONE) return List.of();
    return encounters.expendedAmmunition(campaign, encounter);
  }

  public Reply recover(
      UUID campaign, UUID encounter, UUID dm, Envelope envelope, UUID character, UUID item) {
    return commands.run(
        campaign,
        dm,
        envelope,
        CampaignCommands.Kind.AMMUNITION_RECOVERY,
        new Search(encounter, character, item),
        clock -> {
          var table =
              encounters
                  .find(campaign, encounter, true)
                  .orElseThrow(() -> new CampaignException(Code.NOT_FOUND));
          if (table.phase() != Phase.FINISHED
              || encounters.list(campaign).stream()
                  .anyMatch(
                      other -> other.phase() == Phase.ACTIVE || other.phase() == Phase.INITIATIVE))
            throw new CampaignException(Code.ENCOUNTER_ACTIVE);
          if (encounters.entries(encounter).stream()
              .noneMatch(
                  entry -> character.equals(entry.character()) && entry.initiative() != null))
            throw new CampaignException(new FieldError("characterId", "INCORRECT"));

          var recovery = rule(campaign, dm);
          var stack =
              encounters.expendedAmmunition(campaign, encounter).stream()
                  .filter(entry -> character.equals(entry.character()) && item.equals(entry.item()))
                  .findFirst()
                  .orElseThrow(AmmunitionRecoveries::noRecovery);
          int quantity = Ammunition.recovered(stack.spent(), recovery);
          if (quantity == 0) throw noRecovery();
          sheets.requireCarryCapacity(campaign, dm, character, stack.key(), quantity);
          if (!characters.restoreAmmunition(character, item, stack.key(), quantity))
            throw new CampaignException(new FieldError("itemId", "INCORRECT"));
          var advance = time.advance(campaign, dm, clock.gameSeconds(), 60);
          var data =
              Map.of(
                  "encounterId",
                  encounter,
                  "characterId",
                  character,
                  "itemId",
                  item,
                  "itemKey",
                  stack.key(),
                  "quantity",
                  quantity);
          var reads = new HashMap<String, Object>(advance.settingsRead());
          reads.put("ammunitionRecovery", recovery.name());
          return new Change(
              advance.gameSeconds(),
              "AmmunitionRecovered",
              Audience.DM,
              data,
              data,
              reads,
              advance.events());
        });
  }

  private AmmunitionRecovery rule(UUID campaign, UUID dm) {
    return AmmunitionRecovery.valueOf(
        settings.effective(campaign, dm).get("ammunitionRecovery", String.class));
  }

  private static CampaignException noRecovery() {
    return CampaignException.ruleRefusal(new FieldError("itemId", "INCORRECT"));
  }

  private record Search(UUID encounter, UUID character, UUID item) {}
}
