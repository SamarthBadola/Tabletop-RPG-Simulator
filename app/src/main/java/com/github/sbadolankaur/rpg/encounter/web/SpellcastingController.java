package com.github.sbadolankaur.rpg.encounter.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.web.CampaignWeb;
import com.github.sbadolankaur.rpg.campaign.web.CommandForm;
import com.github.sbadolankaur.rpg.encounter.application.CampaignSpellcasting;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import com.github.sbadolankaur.rpg.identity.application.AccountDirectory;
import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@RequestMapping("/campaigns/{campaign}")
class SpellcastingController {
  private final CampaignSpellcasting spells;
  private final CampaignCommands commands;
  private final Campaigns campaigns;
  private final AccountDirectory accounts;

  SpellcastingController(
      CampaignSpellcasting spells,
      CampaignCommands commands,
      Campaigns campaigns,
      AccountDirectory accounts) {
    this.spells = spells;
    this.commands = commands;
    this.campaigns = campaigns;
    this.accounts = accounts;
  }

  @GetMapping("/rules/spells")
  String reference(
      @PathVariable UUID campaign,
      @RequestParam(defaultValue = "") String q,
      Principal principal,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    campaigns.requireDm(campaign, actor);
    String query = q.strip().toLowerCase(Locale.ROOT);
    if (query.length() > 100) throw invalid("q", "OUT_OF_RANGE");
    var entries =
        campaigns.contentFor(campaign, actor).index().values().stream()
            .filter(
                definition ->
                    definition.kind().equals("spell")
                        && definition.name().toLowerCase(Locale.ROOT).contains(query))
            .map(SpellDefinition::new)
            .sorted(
                Comparator.comparingInt(SpellDefinition::level)
                    .thenComparing(SpellDefinition::name))
            .toList();
    model.addAttribute("spells", entries);
    model.addAttribute("query", q);
    model.addAttribute("campaignId", campaign);
    return "demo-spell-reference";
  }

  @GetMapping("/characters/{characterId}/spells")
  String spellbook(
      @PathVariable UUID campaign,
      @PathVariable UUID characterId,
      Principal principal,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    model.addAttribute("spells", spells.options(campaign, actor, characterId));
    model.addAttribute("campaignId", campaign);
    model.addAttribute("characterId", characterId);
    model.addAttribute("version", commands.readClock(campaign, actor).version());
    model.addAttribute("prepareActionId", commands.newActionId());
    model.addAttribute("ritualActionId", commands.newActionId());
    model.addAttribute("timedActionId", commands.newActionId());
    return "demo-character-spells";
  }

  @PostMapping("/characters/{characterId}/spell-preparations")
  Object prepare(
      @PathVariable UUID campaign,
      @PathVariable UUID characterId,
      CommandForm command,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    campaigns.requireDm(campaign, actor);
    spells.prepare(
        campaign,
        actor,
        characterId,
        command.envelope(),
        fields.getOrDefault("spellKeys", List.of()),
        flag(fields, "waiveTime"));
    return CampaignWeb.go(request, spellbookPath(campaign, characterId));
  }

  @PostMapping("/characters/{characterId}/ritual-casts")
  Object ritual(
      @PathVariable UUID campaign,
      @PathVariable UUID characterId,
      CommandForm command,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request) {
    return outsideCast(campaign, characterId, command, fields, principal, request, true);
  }

  @PostMapping("/characters/{characterId}/spell-casts")
  Object castLong(
      @PathVariable UUID campaign,
      @PathVariable UUID characterId,
      CommandForm command,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request) {
    return outsideCast(campaign, characterId, command, fields, principal, request, false);
  }

  private Object outsideCast(
      UUID campaign,
      UUID character,
      CommandForm command,
      MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      boolean ritual) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    campaigns.requireDm(campaign, actor);
    if (ritual && fields.containsKey("slotLevel")) throw invalid("slotLevel", "INCORRECT");
    var spellsSelected = fields.getOrDefault("spellKey", List.of());
    if (spellsSelected.size() != 1) throw invalid("spellKey", "INCORRECT");
    var form = new EncounterController.Fields(fields);
    if (form.has("zoneItemId")) throw invalid("zoneItemId", "INCORRECT");
    if (!form.perTarget("targetCoverOverride", value -> value).isEmpty())
      throw invalid("targetCoverOverride", "INCORRECT");
    var cover =
        form.perTarget(
            "targetCover",
            value ->
                com.github.sbadolankaur.rpg.engine.combat.CombatRolls.Cover.valueOf(
                    value.toUpperCase(java.util.Locale.ROOT).replace('-', '_')));
    form.refusePoints("targetPoint", "directionPoint", "cubeCorner", "targetCell", "directionCell");
    spells.castOutside(
        campaign,
        actor,
        command.envelope(),
        new CampaignSpellcasting.OutsideCast(
            character,
            spellsSelected.getFirst(),
            form.ids("targetIds"),
            flag(fields, "interrupted"),
            ritual ? null : slot(fields),
            ritual,
            form.optional("conditionKey"),
            form.spellChoiceId("effectId"),
            form.spellChoiceId("materialItemId"),
            null,
            form.perTarget("targetDistanceFeet", Integer::parseInt),
            cover,
            form.spellChoiceId("identifyItemId")));
    return CampaignWeb.go(request, spellbookPath(campaign, character));
  }

  private static Integer slot(MultiValueMap<String, String> fields) {
    var submitted = fields.getOrDefault("slotLevel", List.of());
    if (submitted.isEmpty() || submitted.equals(List.of(""))) return null;
    if (submitted.size() != 1) throw invalid("slotLevel", "INCORRECT");
    try {
      return Integer.valueOf(submitted.getFirst());
    } catch (NumberFormatException invalidValue) {
      throw invalid("slotLevel", "INCORRECT");
    }
  }

  private static boolean flag(MultiValueMap<String, String> fields, String field) {
    if (!fields.containsKey(field)) return false;
    var value = fields.get(field);
    if (value.equals(List.of("true")) || value.equals(List.of("on"))) return true;
    if (value.equals(List.of("false"))) return false;
    throw invalid(field, "INCORRECT");
  }

  private static String spellbookPath(UUID campaign, UUID character) {
    return "/campaigns/" + campaign + "/characters/" + character + "/spells";
  }

  private static CampaignException invalid(String field, String code) {
    return new CampaignException(new FieldError(field, code));
  }
}
