package com.github.sbadolankaur.rpg.encounter.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.web.CampaignWeb;
import com.github.sbadolankaur.rpg.encounter.application.BattleMaps;
import com.github.sbadolankaur.rpg.encounter.persistence.BattleMapStore.Fog;
import com.github.sbadolankaur.rpg.encounter.persistence.BattleMapStore.Structure;
import com.github.sbadolankaur.rpg.encounter.web.EncounterController.Fields;
import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.identity.application.AccountDirectory;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@RequestMapping("/campaigns/{campaign}/maps")
class BattleMapController {
  private final BattleMaps maps;
  private final com.github.sbadolankaur.rpg.encounter.application.MapTriggers triggers;
  private final CampaignCommands commands;
  private final Campaigns campaigns;
  private final AccountDirectory accounts;
  private final EncounterController encounters;

  BattleMapController(
      BattleMaps maps,
      com.github.sbadolankaur.rpg.encounter.application.MapTriggers triggers,
      CampaignCommands commands,
      Campaigns campaigns,
      AccountDirectory accounts,
      EncounterController encounters) {
    this.maps = maps;
    this.triggers = triggers;
    this.commands = commands;
    this.campaigns = campaigns;
    this.accounts = accounts;
    this.encounters = encounters;
  }

  @PostMapping("/blank-grids")
  String blank(
      @PathVariable UUID campaign,
      @RequestParam MultiValueMap<String, String> values,
      Principal principal,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(values);
    var reply =
        maps.create(
            campaign,
            actor,
            form.envelope(),
            new BattleMaps.BlankGrid(
                form.optional("name"), integer(form, "columns"), integer(form, "rows")));
    UUID mapId = UUID.fromString(reply.data().path("mapId").asString());
    return fragment(campaign, actor, mapId, form.spellChoiceId("encounterId"), model, reply);
  }

  @PostMapping("/{mapId}/squares")
  String squares(
      @PathVariable UUID campaign,
      @PathVariable UUID mapId,
      @RequestParam MultiValueMap<String, String> values,
      Principal principal,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(values);
    var reply =
        maps.squares(
            campaign,
            actor,
            form.envelope(),
            mapId,
            new BattleMaps.Squares(
                cells(values, "erase"),
                cells(values, "obstacle"),
                cells(values, "difficult"),
                optionalCell(form, "structureCell"),
                structure(form),
                hidden(form),
                optionalCell(form, "fogCell"),
                fog(form)));
    return fragment(campaign, actor, mapId, form.spellChoiceId("encounterId"), model, reply);
  }

  @PostMapping("/{mapId}/triggers")
  String markTrigger(
      @PathVariable UUID campaign,
      @PathVariable UUID mapId,
      @RequestParam MultiValueMap<String, String> values,
      Principal principal,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(values);
    triggers.mark(
        campaign,
        actor,
        form.envelope(),
        mapId,
        new com.github.sbadolankaur.rpg.encounter.application.MapTriggers.Placement(
            cells(values, "cells"),
            form.optional("name"),
            form.spellChoiceId("soundId"),
            form.spellChoiceId("encounterId"),
            form.optional("note")));
    return triggerEditor(campaign, actor, mapId, model);
  }

  @PostMapping("/{mapId}/triggers/removals")
  String removeTrigger(
      @PathVariable UUID campaign,
      @PathVariable UUID mapId,
      @RequestParam MultiValueMap<String, String> values,
      Principal principal,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(values);
    triggers.remove(campaign, actor, form.envelope(), mapId, form.uuid("triggerId"));
    return triggerEditor(campaign, actor, mapId, model);
  }

  private String triggerEditor(UUID campaign, UUID dm, UUID map, Model model) {
    model.addAttribute("triggers", triggers.forMap(campaign, dm, map));
    model.addAttribute("campaignId", campaign);
    model.addAttribute("mapId", map);
    model.addAttribute("ids", commands);
    model.addAttribute("version", commands.readClock(campaign, dm).version());
    return "map-triggers :: map-editor";
  }

  private String fragment(
      UUID campaign,
      UUID actor,
      UUID mapId,
      UUID encounter,
      Model model,
      CampaignCommands.Reply reply) {
    if (encounter != null)
      encounters.populate(campaign, encounter, actor, model, Long.MAX_VALUE, 50);
    if (model.getAttribute("selectedMap") instanceof BattleMaps.View selected
        && !selected.grid().id().equals(mapId)) {
      model.addAttribute("mapTokens", List.of());
      model.addAttribute("mapGroundItems", List.of());
    }
    model.addAttribute("selectedMap", maps.view(campaign, actor, mapId));
    model.addAttribute("campaignId", campaign);
    model.addAttribute("mapsPath", "/campaigns/" + campaign + "/maps");
    model.addAttribute("campaignVersion", commands.readClock(campaign, actor).version());
    model.addAttribute("actionId", commands.newActionId());
    model.addAttribute("result", reply.data());
    return "fragments/battle-map :: map";
  }

  private UUID dm(UUID campaign, Principal principal) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    campaigns.requireDm(campaign, actor);
    return actor;
  }

  static Cell cell(Fields form, String field) {
    String value = form.optional(field);
    if (value != null) return parseCell(value, field);
    String column = form.optional(field + "[column]");
    String row = form.optional(field + "[row]");
    if (column == null && row == null) throw invalid(field, "REQUIRED");
    return parseCell(column + "," + row, field);
  }

  private static Cell optionalCell(Fields form, String field) {
    if (form.optional(field) == null
        && form.optional(field + "[column]") == null
        && form.optional(field + "[row]") == null) return null;
    return cell(form, field);
  }

  private static Structure structure(Fields form) {
    String value = form.optional("structure");
    if (value == null) return null;
    try {
      return Structure.valueOf(value);
    } catch (IllegalArgumentException malformed) {
      throw invalid("structure", "INCORRECT");
    }
  }

  private static Fog fog(Fields form) {
    String value = form.optional("fog");
    if (value == null) return null;
    try {
      return Fog.valueOf(value);
    } catch (IllegalArgumentException malformed) {
      throw invalid("fog", "INCORRECT");
    }
  }

  private static Boolean hidden(Fields form) {
    return switch (form.optional("hidden")) {
      case null -> null;
      case "true" -> true;
      case "false" -> false;
      default -> throw invalid("hidden", "INCORRECT");
    };
  }

  private static List<Cell> cells(MultiValueMap<String, String> values, String field) {
    return values.getOrDefault(field, List.of()).stream()
        .filter(value -> !value.isBlank())
        .map(value -> parseCell(value, field))
        .toList();
  }

  private static Cell parseCell(String text, String field) {
    var pair = text.split(",", -1);
    if (pair.length != 2) throw invalid(field, "INCORRECT");
    try {
      return new Cell(Integer.parseInt(pair[0].strip()), Integer.parseInt(pair[1].strip()));
    } catch (NumberFormatException malformed) {
      throw invalid(field, "INCORRECT");
    }
  }

  private static Integer integer(Fields fields, String field) {
    try {
      return fields.integer(field);
    } catch (CampaignException invalid) {
      throw invalid(field, "INCORRECT");
    }
  }

  private static CampaignException invalid(String field, String code) {
    return new CampaignException(new CampaignException.FieldError(field, code));
  }
}
