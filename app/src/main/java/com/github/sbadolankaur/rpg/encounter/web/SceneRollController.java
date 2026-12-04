package com.github.sbadolankaur.rpg.encounter.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Reply;
import com.github.sbadolankaur.rpg.campaign.web.CampaignWeb;
import com.github.sbadolankaur.rpg.encounter.application.Encounters;
import com.github.sbadolankaur.rpg.encounter.application.SceneHazards;
import com.github.sbadolankaur.rpg.encounter.application.SceneRolls;
import com.github.sbadolankaur.rpg.encounter.web.EncounterController.Fields;
import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.engine.vision.SightPerception;
import com.github.sbadolankaur.rpg.identity.application.AccountDirectory;
import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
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
@RequestMapping("/campaigns/{campaign}/scenes/{scene}")
class SceneRollController {
  private final SceneRolls rolls;
  private final SceneHazards hazards;
  private final CampaignCommands commands;
  private final AccountDirectory accounts;

  SceneRollController(
      SceneRolls rolls,
      SceneHazards hazards,
      CampaignCommands commands,
      AccountDirectory accounts) {
    this.rolls = rolls;
    this.hazards = hazards;
    this.commands = commands;
    this.accounts = accounts;
  }

  @GetMapping
  String view(
      @PathVariable UUID campaign, @PathVariable UUID scene, Principal principal, Model model) {
    populate(campaign, scene, CampaignWeb.actor(accounts, principal), model);
    return "demo-scene-tests";
  }

  @GetMapping("/reaction")
  String reaction(
      @PathVariable UUID campaign,
      @PathVariable UUID scene,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    populate(campaign, scene, CampaignWeb.actor(accounts, principal), model);
    return CampaignWeb.htmx(request) ? "demo-encounter :: reaction" : "demo-scene-tests";
  }

  @PostMapping("/{route:ability-checks|saving-throws}")
  Object start(
      @PathVariable UUID campaign,
      @PathVariable UUID scene,
      @PathVariable String route,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    var form = new Fields(fields);
    boolean save = "saving-throws".equals(route);
    var test =
        new SceneRolls.Test(
            form.ability(),
            form.optional("skillKey"),
            form.integer("dc"),
            save,
            form.ids(save ? "targetIds" : "subjectIds"),
            optionalSightBased(form.optional("sightBased")),
            optionalLightModifier(form.optional("lightModifier")),
            form.spellChoiceId("perceivedCharacterId"));
    return updated(
        campaign,
        scene,
        actor,
        request,
        model,
        rolls.start(campaign, scene, actor, form.envelope(), test));
  }

  @PostMapping("/light-overrides")
  Object lightOverride(
      @PathVariable UUID campaign,
      @PathVariable UUID scene,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    var form = new Fields(fields);
    var override =
        new SceneRolls.LightOverride(form.spellChoiceId("characterId"), form.optional("light"));
    return updated(
        campaign,
        scene,
        actor,
        request,
        model,
        rolls.lightOverride(campaign, scene, actor, form.envelope(), override));
  }

  @PostMapping("/hazards")
  Object placeHazard(
      @PathVariable UUID campaign,
      @PathVariable UUID scene,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    var form = new Fields(fields);

    return updated(
        campaign,
        scene,
        actor,
        request,
        model,
        hazards.place(
            campaign,
            scene,
            actor,
            form.envelope(),
            form.optional("hazardKey"),
            form.spellChoiceId("mapId"),
            hazardCells(fields, "triggerCells"),
            hazardCells(fields, "areaCells"),
            trapCell(fields, "originCell"),
            trapCell(fields, "directionCell")));
  }

  private static Cell trapCell(MultiValueMap<String, String> fields, String name) {
    if (fields.getOrDefault(name + "[column]", List.of()).size() > 1
        || fields.getOrDefault(name + "[row]", List.of()).size() > 1)
      throw invalid(name, "INCORRECT");
    return hazardCells(fields, name).stream().findFirst().orElse(null);
  }

  private static List<Cell> hazardCells(MultiValueMap<String, String> fields, String name) {
    if (fields.containsKey(name)) throw invalid(name, "INCORRECT");
    var columns = fields.getOrDefault(name + "[column]", List.of());
    var rows = fields.getOrDefault(name + "[row]", List.of());
    if (columns.size() != rows.size()) throw invalid(name, "INCORRECT");
    if (columns.size() > SceneHazards.MAX_PLACEMENT_CELLS) throw invalid(name, "OUT_OF_RANGE");
    var cells = new ArrayList<Cell>();
    for (int i = 0; i < columns.size(); i++) {
      String column = columns.get(i).strip();
      String row = rows.get(i).strip();
      if (column.isEmpty() && row.isEmpty()) continue;
      try {
        cells.add(new Cell(Integer.parseInt(column), Integer.parseInt(row)));
      } catch (NumberFormatException malformed) {
        throw invalid(name, "INCORRECT");
      }
    }
    return List.copyOf(cells);
  }

  @PostMapping("/trap-ends")
  Object endTrap(
      @PathVariable UUID campaign,
      @PathVariable UUID scene,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    var form = new Fields(fields);
    return updated(
        campaign,
        scene,
        actor,
        request,
        model,
        hazards.endTrap(campaign, scene, actor, form.envelope(), form.spellChoiceId("hazardId")));
  }

  @PostMapping("/hazard-checks")
  Object checkHazard(
      @PathVariable UUID campaign,
      @PathVariable UUID scene,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    var form = new Fields(fields);
    return updated(
        campaign,
        scene,
        actor,
        request,
        model,
        rolls.checkHazard(
            campaign, scene, actor, form.envelope(), EncounterController.hazardCheck(form)));
  }

  @PostMapping("/hazard-triggers")
  Object triggerHazard(
      @PathVariable UUID campaign,
      @PathVariable UUID scene,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    var form = new Fields(fields);
    var hazard =
        new Encounters.HazardInput(
            form.spellChoiceId("hazardId"),
            form.ids("targetIds"),
            Boolean.TRUE.equals(form.optionalFlag("confirmTrigger")));
    return updated(
        campaign,
        scene,
        actor,
        request,
        model,
        rolls.triggerHazard(campaign, scene, actor, form.envelope(), hazard));
  }

  @PostMapping("/poison-exposures")
  Object exposePoison(
      @PathVariable UUID campaign,
      @PathVariable UUID scene,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    var form = new Fields(fields);
    return updated(
        campaign,
        scene,
        actor,
        request,
        model,
        rolls.exposePoison(
            campaign, scene, actor, form.envelope(), EncounterController.poison(form)));
  }

  @PostMapping("/affliction-changes")
  Object changeAffliction(
      @PathVariable UUID campaign,
      @PathVariable UUID scene,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    var form = new Fields(fields);
    return updated(
        campaign,
        scene,
        actor,
        request,
        model,
        rolls.changeAffliction(
            campaign, scene, actor, form.envelope(), EncounterController.afflictionChange(form)));
  }

  @PostMapping("/afflictions")
  Object applyAffliction(
      @PathVariable UUID campaign,
      @PathVariable UUID scene,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    var form = new Fields(fields);
    return updated(
        campaign,
        scene,
        actor,
        request,
        model,
        rolls.applyAffliction(
            campaign, scene, actor, form.envelope(), EncounterController.affliction(form)));
  }

  @PostMapping("/spells")
  Object cast(
      @PathVariable UUID campaign,
      @PathVariable UUID scene,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    var form = new Fields(fields);
    if (form.has("actorId")) throw invalid("actorId", "INCORRECT");
    form.refusePoints("targetPoint", "directionPoint", "cubeCorner", "targetCell", "directionCell");
    UUID caster = form.spellChoiceId("casterId");
    if (caster == null) throw invalid("casterId", "REQUIRED");
    return updated(
        campaign,
        scene,
        actor,
        request,
        model,
        rolls.cast(
            campaign,
            scene,
            actor,
            form.envelope(),
            EncounterController.spellCast(form, null, caster)));
  }

  Object updated(
      UUID campaign, UUID scene, UUID actor, HttpServletRequest request, Model model, Reply reply) {
    if (CampaignWeb.htmx(request)) {
      populate(campaign, scene, actor, model);
      model.addAttribute("result", reply.data());
      model.addAttribute("replay", reply.replay());
    }
    return CampaignWeb.region(request, "demo-scene-tests :: workspace", path(campaign, scene));
  }

  private void populate(UUID campaign, UUID scene, UUID actor, Model model) {
    var view = rolls.view(campaign, scene, actor);
    model.addAttribute("view", view);
    model.addAttribute("hazards", hazards.panel(campaign, scene, actor));
    model.addAttribute("commandPath", path(campaign, scene));
    model.addAttribute("abilities", Ability.values());
    model.addAttribute("reaction", view.reaction());
    model.addAttribute("actionId", commands.newActionId());
    model.addAttribute("expectedVersion", view.version());
    if (view.reaction() != null) {
      model.addAttribute(
          "reactionPath", "/campaigns/" + campaign + "/reactions/" + view.reaction().id());
      model.addAttribute(
          "reactionDecider",
          view.subjects().stream()
              .filter(subject -> subject.id().equals(view.reaction().prompt().decider()))
              .map(SceneRolls.Participant::name)
              .findFirst()
              .orElse("Creature"));
    }
  }

  private static Boolean optionalSightBased(String raw) {
    if (raw == null) return null;
    if ("true".equals(raw) || "false".equals(raw)) return Boolean.valueOf(raw);
    throw invalid("sightBased", "INCORRECT");
  }

  private static SightPerception.DmModifier optionalLightModifier(String raw) {
    if (raw == null) return null;
    try {
      return SightPerception.DmModifier.valueOf(raw);
    } catch (IllegalArgumentException bad) {
      throw invalid("lightModifier", "INCORRECT");
    }
  }

  private static com.github.sbadolankaur.rpg.campaign.application.CampaignException invalid(
      String field, String code) {
    return new com.github.sbadolankaur.rpg.campaign.application.CampaignException(
        new com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError(
            field, code));
  }

  private static String path(UUID campaign, UUID scene) {
    return "/campaigns/" + campaign + "/scenes/" + scene;
  }
}
