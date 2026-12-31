package com.github.sbadolankaur.rpg.encounter.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Reply;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignSettings;
import com.github.sbadolankaur.rpg.campaign.application.CampaignView.Role;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.web.CampaignWeb;
import com.github.sbadolankaur.rpg.encounter.application.AmmunitionRecoveries;
import com.github.sbadolankaur.rpg.encounter.application.BattleMaps;
import com.github.sbadolankaur.rpg.encounter.application.CampaignSpellcasting;
import com.github.sbadolankaur.rpg.encounter.application.CombatActions;
import com.github.sbadolankaur.rpg.encounter.application.CombatAfflictions;
import com.github.sbadolankaur.rpg.encounter.application.CombatFeatures;
import com.github.sbadolankaur.rpg.encounter.application.CombatOverrides;
import com.github.sbadolankaur.rpg.encounter.application.CombatPoisons;
import com.github.sbadolankaur.rpg.encounter.application.CombatSpellcasting;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState;
import com.github.sbadolankaur.rpg.encounter.application.Encounters;
import com.github.sbadolankaur.rpg.encounter.application.HazardInteractions;
import com.github.sbadolankaur.rpg.encounter.application.MappedEncounters;
import com.github.sbadolankaur.rpg.encounter.application.PlayerCombatLog;
import com.github.sbadolankaur.rpg.encounter.application.PlayerReactions;
import com.github.sbadolankaur.rpg.encounter.application.PlayerViewFilter;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth.DeathMode;
import com.github.sbadolankaur.rpg.engine.combat.CombatRolls.Cover;
import com.github.sbadolankaur.rpg.engine.dice.RollMode;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.engine.kernel.DurationKind;
import com.github.sbadolankaur.rpg.identity.application.AccountDirectory;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.security.Principal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@RequestMapping("/campaigns/{campaign}/encounters")
class EncounterController {
  private final Campaigns campaigns;
  private final com.github.sbadolankaur.rpg.campaign.application.ReminderPreview reminders;
  private final com.github.sbadolankaur.rpg.campaign.application.CampaignAmbience ambience;
  private final CampaignCommands campaignCommands;
  private final CampaignSettings settings;
  private final EncounterCommands commands;
  private final Encounters encounters;
  private final CombatActions combat;
  private final AmmunitionRecoveries ammunition;
  private final CombatSpellcasting spells;
  private final CampaignSpellcasting spellbook;
  private final CombatOverrides overrides;
  private final AccountDirectory accounts;
  private final PlayerReactions playerReactions;
  private final PlayerCombatLog playerLog;
  private final BattleMaps maps;
  private final MappedEncounters mapped;
  private final PlayerViewFilter playerViews;
  private final boolean livePlayerView;

  EncounterController(
      Campaigns campaigns,
      com.github.sbadolankaur.rpg.campaign.application.ReminderPreview reminders,
      com.github.sbadolankaur.rpg.campaign.application.CampaignAmbience ambience,
      CampaignCommands campaignCommands,
      CampaignSettings settings,
      EncounterCommands commands,
      Encounters encounters,
      CombatActions combat,
      AmmunitionRecoveries ammunition,
      CombatSpellcasting spells,
      CampaignSpellcasting spellbook,
      CombatOverrides overrides,
      AccountDirectory accounts,
      PlayerReactions playerReactions,
      PlayerCombatLog playerLog,
      BattleMaps maps,
      MappedEncounters mapped,
      PlayerViewFilter playerViews,
      @Value("${features.player-live-view:false}") boolean livePlayerView) {
    this.campaigns = campaigns;
    this.reminders = reminders;
    this.ambience = ambience;
    this.campaignCommands = campaignCommands;
    this.settings = settings;
    this.commands = commands;
    this.encounters = encounters;
    this.combat = combat;
    this.ammunition = ammunition;
    this.spells = spells;
    this.spellbook = spellbook;
    this.overrides = overrides;
    this.accounts = accounts;
    this.playerReactions = playerReactions;
    this.playerLog = playerLog;
    this.maps = maps;
    this.mapped = mapped;
    this.playerViews = playerViews;
    this.livePlayerView = livePlayerView;
  }

  @GetMapping
  String list(@PathVariable UUID campaign, Principal principal, Model model) {
    UUID actor = dm(campaign, principal);
    model.addAttribute("encounters", encounters.list(campaign, actor));
    model.addAttribute("campaignId", campaign);
    envelope(model, campaignCommands.readClock(campaign, actor).version());
    return "demo-encounters";
  }

  @PostMapping
  Object create(
      @PathVariable UUID campaign,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    var result =
        commands.create(
            campaign,
            actor,
            form.envelope(),
            form.optional("name"),
            form.flag("inLair"),
            form.spellChoiceId("mapId"),
            form.optional("soundId"),
            form.optional("endSoundId"));
    return CampaignWeb.go(
        request, path(campaign, UUID.fromString(result.data().path("encounterId").asString())));
  }

  @GetMapping("/{id}")
  String view(
      @PathVariable UUID campaign, @PathVariable UUID id, Principal principal, Model model) {
    String playerView = playerView(campaign, id, principal, model);
    if (playerView != null) {
      model.addAttribute(
          "playerLog",
          playerLog.page(campaign, id, CampaignWeb.actor(accounts, principal), null, 50));
      return playerView;
    }
    populate(campaign, id, dm(campaign, principal), model, Long.MAX_VALUE, 50);
    return "demo-encounter";
  }

  @GetMapping("/{id}/map")
  String map(@PathVariable UUID campaign, @PathVariable UUID id, Principal principal, Model model) {
    String playerView = playerView(campaign, id, principal, model);
    if (playerView != null) return playerView + " :: map";
    populate(campaign, id, dm(campaign, principal), model, Long.MAX_VALUE, 50);
    return "fragments/battle-map :: map";
  }

  @GetMapping("/{id}/{region:turn-order|acting-panel|log|clock|reaction}")
  String region(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @PathVariable String region,
      @RequestParam(required = false) String before,
      @RequestParam(defaultValue = "50") int limit,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    String playerView = playerView(campaign, id, principal, model);
    if (playerView != null) {
      if ("reaction".equals(region)) return "player-reaction :: reaction";
      if ("log".equals(region)) {
        model.addAttribute(
            "playerLog",
            playerLog.page(campaign, id, CampaignWeb.actor(accounts, principal), before, limit));
        return CampaignWeb.htmx(request) ? "player-table :: log" : "player-combat-log";
      }
      if (!Set.of("turn-order", "acting-panel").contains(region)) {
        throw new CampaignException(Code.NOT_FOUND);
      }
      return CampaignWeb.htmx(request) ? playerView + " :: " + region : playerView;
    }
    long cursor;
    try {
      cursor = before == null ? Long.MAX_VALUE : Long.parseLong(before);
    } catch (NumberFormatException error) {
      throw new CampaignException(new CampaignException.FieldError("before", "INCORRECT"));
    }
    populate(campaign, id, dm(campaign, principal), model, cursor, limit);
    return CampaignWeb.htmx(request) ? "demo-encounter :: " + region : "demo-encounter";
  }

  private String playerView(UUID campaign, UUID encounter, Principal principal, Model model) {
    if (!livePlayerView) return null;
    UUID actor = CampaignWeb.actor(accounts, principal);
    if (campaigns.requireMember(campaign, actor).role() == Role.DM) return null;
    model.addAttribute("campaignId", campaign);
    model.addAttribute("dm", false);
    model.addAttribute("playerReaction", playerReactions.current(campaign, actor));
    model.addAttribute("table", playerViews.encounter(campaign, encounter, actor));
    return "player-table";
  }

  @PostMapping("/{id}/map-assignments")
  String assignMap(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    var reply =
        mapped.assign(
            campaign,
            id,
            actor,
            form.envelope(),
            new MappedEncounters.Assignment(form.spellChoiceId("mapId")));
    return mapFragment(campaign, id, actor, model, reply);
  }

  @PostMapping("/{id}/placement/tokens")
  String placeToken(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    var reply =
        mapped.place(
            campaign,
            id,
            actor,
            form.envelope(),
            new MappedEncounters.Placement(
                form.spellChoiceId("combatantId"), BattleMapController.cell(form, "cell")));
    return mapFragment(campaign, id, actor, model, reply);
  }

  @PostMapping("/{id}/placement/tokens/{combatantId}/removals")
  String removeToken(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @PathVariable UUID combatantId,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      Model model) {
    UUID actor = dm(campaign, principal);
    var reply =
        mapped.place(
            campaign,
            id,
            actor,
            new Fields(fields).envelope(),
            new MappedEncounters.Placement(combatantId, null));
    return mapFragment(campaign, id, actor, model, reply);
  }

  @PostMapping("/{id}/moves")
  Object mappedMove(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    var move =
        new MappedEncounters.Move(
            form.spellChoiceId("actorId"), BattleMapController.cell(form, "destination"));
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        mapped.move(campaign, id, actor, form.envelope(), move),
        "workspace");
  }

  @PostMapping("/{id}/moves/previews")
  String mapPreview(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    var move =
        new MappedEncounters.Move(
            form.spellChoiceId("actorId"), BattleMapController.cell(form, "destination"));
    model.addAttribute("movePreview", commands.mapPreview(campaign, id, actor, move));
    return "fragments/battle-map :: move-preview";
  }

  @GetMapping("/{id}/reach")
  String reach(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam UUID combatant,
      Principal principal,
      Model model) {
    UUID actor = dm(campaign, principal);
    populate(campaign, id, actor, model, Long.MAX_VALUE, 50);
    model.addAttribute("mapReach", mapped.reachable(campaign, id, actor, combatant));
    return "fragments/battle-map :: map";
  }

  private String mapFragment(UUID campaign, UUID encounter, UUID actor, Model model, Reply reply) {
    populate(campaign, encounter, actor, model, Long.MAX_VALUE, 50);
    model.addAttribute("result", reply.data());
    return "fragments/battle-map :: map";
  }

  @PostMapping("/{id}/combatants")
  Object add(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    var result =
        encounters.add(
            campaign,
            id,
            actor,
            form.envelope(),
            new Encounters.Join(
                form.uuid("characterId"),
                form.optional("monsterKey"),
                form.number("count", 1),
                form.choice("initiativeMode", RollMode.class, RollMode.NORMAL),
                form.integer("fixedInitiative"),
                "end-of-round".equals(form.optional("joinMode")),
                form.optional("conditionKey"),
                form.flag("surprised"),
                form.choice("deathMode", DeathMode.class, null),
                form.ids("obscuredFromIds"),
                form.ids("caughtOffGuardIds"),
                form.flag("created"),
                form.uuid("controllerId")));
    return updated(campaign, id, actor, request, model, result, "turn-order");
  }

  @PostMapping("/{id}/combatants/{combatant}/removals")
  Object remove(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @PathVariable UUID combatant,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        encounters.remove(campaign, id, actor, new Fields(fields).envelope(), combatant),
        "turn-order");
  }

  @PostMapping("/{id}/start")
  Object start(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        encounters.start(
            campaign, id, actor, form.envelope(), Set.copyOf(form.ids("surprisedIds"))),
        "workspace");
  }

  @PostMapping("/{id}/initiative-ties")
  Object ties(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        encounters.ties(
            campaign,
            id,
            actor,
            form.envelope(),
            new Encounters.Tie(form.ids("order"), form.flag("rollOff"))),
        "workspace");
  }

  @PostMapping("/{id}/monster-actions")
  Object monsterAction(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    var use =
        new com.github.sbadolankaur.rpg.encounter.application.MonsterActions.Use(
            form.uuid("actorId"),
            form.optional("actionName"),
            java.util.Objects.requireNonNullElse(fields.get("attackNames"), List.<String>of()),
            form.ids("targetIds"),
            form.optional("allyNearTarget") == null ? null : form.flag("allyNearTarget"),
            form.uuid("itemId"));
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        encounters.monsterAction(campaign, id, actor, form.envelope(), use),
        "workspace");
  }

  @PostMapping("/{id}/sunlight-settings")
  Object sunlight(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        encounters.sunlight(
            campaign,
            id,
            actor,
            form.envelope(),
            new Encounters.Sunlight(
                form.uuid("combatantId"),
                form.flag("inSunlight"),
                form.optionalFlag("useMapLight"))),
        "workspace");
  }

  @PostMapping("/{id}/form-changes")
  Object formChange(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        encounters.formChange(
            campaign,
            id,
            actor,
            form.envelope(),
            new Encounters.FormChange(form.uuid("actorId"), form.optional("form"))),
        "workspace");
  }

  @PostMapping("/{id}/underwater-settings")
  Object underwater(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    String state = form.optional("underwater");
    if (!List.of("true", "false").contains(state == null ? "" : state))
      throw new CampaignException(
          new CampaignException.FieldError("underwater", state == null ? "REQUIRED" : "INCORRECT"));
    var input =
        new Encounters.UnderwaterChange(
            form.spellChoiceId("targetId"), Boolean.parseBoolean(state));
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        encounters.underwater(campaign, id, actor, form.envelope(), input),
        "workspace");
  }

  @PostMapping("/{id}/sight-rulings")
  Object sightRuling(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        encounters.sightRuling(
            campaign,
            id,
            actor,
            form.envelope(),
            new Encounters.SightDecision(
                form.spellChoiceId("viewerId"),
                form.spellChoiceId("targetId"),
                form.optional("sight"),
                form.optionalFlag("tremorConfirmed"))),
        "workspace");
  }

  @PostMapping("/{id}/light-overrides")
  Object lightOverride(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    var raw = form.optional("light");
    if (raw == null)
      throw new CampaignException(new CampaignException.FieldError("light", "REQUIRED"));
    com.github.sbadolankaur.rpg.engine.light.LightLevel light;
    try {
      light =
          "AMBIENT".equals(raw)
              ? null
              : com.github.sbadolankaur.rpg.engine.light.LightLevel.valueOf(raw);
    } catch (IllegalArgumentException invalid) {
      throw new CampaignException(new CampaignException.FieldError("light", "INCORRECT"));
    }
    var result =
        encounters.lightOverride(
            campaign,
            id,
            actor,
            form.envelope(),
            new Encounters.LightOverride(form.spellChoiceId("targetId"), light));
    return updated(campaign, id, actor, request, model, result, "workspace");
  }

  @PostMapping("/{id}/breath-changes")
  Object changeBreath(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    var raw = form.optional("breath");
    Encounters.BreathAction breath = null;
    if (raw != null) {
      try {
        breath = Encounters.BreathAction.valueOf(raw);
      } catch (IllegalArgumentException invalid) {
        throw new CampaignException(new CampaignException.FieldError("breath", "INCORRECT"));
      }
    }
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        encounters.changeBreath(
            campaign,
            id,
            actor,
            form.envelope(),
            new Encounters.BreathChange(form.spellChoiceId("targetId"), breath)),
        "workspace");
  }

  @PostMapping("/{id}/poison-exposures")
  Object exposePoison(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        encounters.exposePoison(campaign, id, actor, form.envelope(), poison(form)),
        "workspace");
  }

  static CombatPoisons.Exposure poison(Fields form) {
    return new CombatPoisons.Exposure(
        form.spellChoiceId("targetId"), form.optional("poisonKey"), form.optional("source"));
  }

  @PostMapping("/{id}/affliction-changes")
  Object changeAffliction(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        encounters.changeAffliction(campaign, id, actor, form.envelope(), afflictionChange(form)),
        "workspace");
  }

  static CombatAfflictions.Change afflictionChange(Fields form) {
    return new CombatAfflictions.Change(
        form.spellChoiceId("targetId"),
        form.spellChoiceId("afflictionId"),
        form.choice("operation", CombatAfflictions.ChangeKind.class, null));
  }

  @PostMapping("/{id}/afflictions")
  Object applyAffliction(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        encounters.applyAffliction(campaign, id, actor, form.envelope(), affliction(form)),
        "workspace");
  }

  static CombatAfflictions.Start affliction(Fields form) {
    return new CombatAfflictions.Start(
        form.spellChoiceId("targetId"),
        form.optional("definitionKey"),
        form.optional("tableKey"),
        form.optional("source"),
        Fields.parse(form.optional("durationSeconds"), Long::valueOf),
        form.choice("saveAbility", Ability.class, null),
        form.integer("saveDc"),
        form.optional("note"));
  }

  @PostMapping("/{id}/hazard-checks")
  Object checkHazard(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        encounters.checkHazard(campaign, id, actor, form.envelope(), hazardCheck(form)),
        "workspace");
  }

  static HazardInteractions.Check hazardCheck(Fields form) {
    return new HazardInteractions.Check(
        form.spellChoiceId("hazardId"),
        form.spellChoiceId("observerId"),
        form.choice("operation", HazardInteractions.Operation.class, null),
        form.optional("skillKey"),
        form.flag("magicTrap"),
        form.integer("checkTotal"));
  }

  @PostMapping("/{id}/hazard-triggers")
  Object triggerHazard(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    var hazard =
        new Encounters.HazardInput(
            form.spellChoiceId("hazardId"),
            form.ids("targetIds"),
            Boolean.TRUE.equals(form.optionalFlag("confirmTrigger")));
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        encounters.triggerHazard(campaign, id, actor, form.envelope(), hazard),
        "workspace");
  }

  @PostMapping("/{id}/trap-ends")
  Object endTrap(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        encounters.endTrap(campaign, id, actor, form.envelope(), form.spellChoiceId("hazardId")),
        "workspace");
  }

  @PostMapping("/{id}/falls")
  Object fall(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    var fall =
        new Encounters.FallInput(
            form.spellChoiceId("targetId"),
            form.integer("distanceFeet"),
            form.integer("overrideDice"));
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        encounters.fall(campaign, id, actor, form.envelope(), fall),
        "workspace");
  }

  @PostMapping("/{id}/lair-actions")
  Object lairAction(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    var use =
        new com.github.sbadolankaur.rpg.encounter.application.MonsterLairs.Use(
            form.spellChoiceId("creatureId"), form.optional("optionName"), form.ids("targetIds"));
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        encounters.lairAction(campaign, id, actor, form.envelope(), use),
        "workspace");
  }

  @PostMapping("/{id}/end-turn")
  Object endTurn(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        encounters.endTurn(campaign, id, actor, form.envelope(), form.uuid("actorId")),
        "workspace");
  }

  @PostMapping("/{id}/death-saves")
  Object deathSave(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        encounters.deathSave(campaign, id, actor, form.envelope(), form.uuid("actorId")),
        "workspace");
  }

  @PostMapping("/{id}/end")
  Object finish(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        encounters.finish(campaign, id, actor, new Fields(fields).envelope()),
        "workspace");
  }

  @PostMapping("/{id}/attacks")
  Object attack(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    Cover cover = form.choice("cover", Cover.class, null);
    var result =
        combat.attack(
            campaign,
            id,
            actor,
            form.envelope(),
            new CombatActions.Attack(
                form.uuid("actorId"),
                form.uuid("targetId"),
                form.optional("attackKey"),
                form.number("distanceFeet", 5),
                cover == null ? Cover.NONE : cover,
                form.choice("rollMode", RollMode.class, RollMode.NORMAL),
                form.flag("knockOut"),
                form.flag("attackerObscured"),
                form.flag("targetObscured"),
                form.flag("nearbyHostile"),
                form.flag("fearSourceVisible"),
                form.flag("targetAbsent"),
                form.ids("protectingAllyIds"),
                form.integer("smiteSlotLevel"),
                form.optionalFlag("enemyNearTarget"),
                form.hasteAction(),
                cover == Cover.NONE ? Boolean.TRUE : null));
    return updated(campaign, id, actor, request, model, result, "workspace");
  }

  @PostMapping("/{id}/spells")
  Object cast(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        spells.cast(campaign, id, actor, form.envelope(), spellCast(form, null)),
        "workspace");
  }

  private static CombatSpellcasting.Cast spellCast(Fields form, String trigger) {
    return spellCast(form, trigger, form.uuid("actorId"));
  }

  static CombatSpellcasting.Cast spellCast(Fields form, String trigger, UUID caster) {
    if (form.has("hasteAction"))
      throw new CampaignException(new CampaignException.FieldError("hasteAction", "INCORRECT"));
    form.refusePoints("targetCell", "directionCell");
    var distances = form.perTarget("targetDistanceFeet", Integer::parseInt);
    var cover =
        form.perTarget(
            "targetCover",
            value -> Cover.valueOf(value.toUpperCase(Locale.ROOT).replace('-', '_')));
    return new CombatSpellcasting.Cast(
        caster,
        form.optional("spellKey"),
        form.integer("slotLevel"),
        form.ids("targetIds"),
        form.point("targetPoint"),
        distances,
        cover,
        form.optional("conditionKey"),
        form.spellChoiceId("effectId"),
        form.ids("sculptedTargetIds"),
        form.flag("nearbyHostile"),
        trigger,
        form.spellChoiceId("materialItemId"),
        form.spellChoiceId("itemId"),
        form.spellChoiceId("identifyItemId"),
        form.optional("creatureKey"),
        form.point("directionPoint"),
        form.point("cubeCorner"),
        form.spellChoiceId("zoneItemId"),
        form.perTarget(
            "targetCoverOverride",
            value -> Cover.valueOf(value.toUpperCase(Locale.ROOT).replace('-', '_'))),
        Map.of());
  }

  @PostMapping("/{id}/readied-spell-triggers")
  Object triggerReadiedSpell(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    var trigger =
        new CombatSpellcasting.TriggerReadied(form.uuid("actorId"), form.uuid("spellInstance"));
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        spells.triggerReadied(campaign, id, actor, form.envelope(), trigger),
        "workspace");
  }

  @PostMapping("/{id}/spell-completions")
  Object completeDelayedSpell(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    var completion =
        new CombatSpellcasting.CompleteDelayed(form.uuid("actorId"), form.uuid("spellInstance"));
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        spells.completeDelayed(campaign, id, actor, form.envelope(), completion),
        "workspace");
  }

  @PostMapping("/{id}/spell-roll-applications")
  Object applySpellRoll(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    var application =
        new CombatSpellcasting.ApplyRoll(
            form.uuid("rollId"),
            form.uuid("targetId"),
            form.integer("amount"),
            form.optional("damageType"));
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        spells.applyRoll(campaign, id, actor, form.envelope(), application),
        "workspace");
  }

  @PostMapping("/{id}/{operation:wake-ups|web-escapes|web-strikes}")
  Object spellSupport(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @PathVariable String operation,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID dm = dm(campaign, principal);
    var form = new Fields(fields);
    UUID target = form.uuid("targetId");
    boolean waking = operation.equals("wake-ups");
    boolean striking = operation.equals("web-strikes");
    if (!striking && waking != (target != null))
      throw new CampaignException(new CampaignException.FieldError("targetId", "INCORRECT"));
    return updated(
        campaign,
        id,
        dm,
        request,
        model,
        spells.support(
            campaign,
            id,
            dm,
            form.envelope(),
            striking
                ? new CombatSpellcasting.Support(
                    null,
                    null,
                    target,
                    form.integer("amount"),
                    form.optional("damageType"),
                    form.optionalFlag("underwater"))
                : new CombatSpellcasting.Support(form.uuid("actorId"), target)),
        "workspace");
  }

  @PostMapping("/{id}/feature-uses")
  Object featureUse(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    String featureKey = featureField(form, "featureKey", Function.identity());
    UUID acting = featureField(form, "actorId", UUID::fromString);
    var names =
        switch (featureKey) {
          case CombatFeatures.BARDIC_INSPIRATION -> Set.of("targetId");
          case CombatFeatures.LAY_ON_HANDS -> Set.of("targetId", "healPoints", "cureIds");
          case CombatFeatures.TURN_THE_UNHOLY -> Set.of("targetIds");
          default -> Set.<String>of();
        };
    var common = Set.of("_csrf", "actionId", "expectedVersion", "actorId", "featureKey");
    for (String key : fields.keySet()) {
      if (!common.contains(key) && !names.contains(key)) throw CombatFeatures.invalidInput(key);
    }
    UUID targetId =
        names.contains("targetId") ? featureField(form, "targetId", UUID::fromString) : null;
    Integer healPoints =
        names.contains("healPoints") ? featureField(form, "healPoints", Integer::valueOf) : null;
    List<UUID> cureIds = List.of();
    if (names.contains("cureIds")) {
      if (fields.getOrDefault("cureIds", List.of()).size() > 20)
        throw CombatFeatures.invalidInput("cureIds");
      try {
        cureIds = form.ids("cureIds");
      } catch (CampaignException bad) {
        throw CombatFeatures.invalidInput("cureIds");
      }
    }
    var targetIds = List.<UUID>of();
    if (names.contains("targetIds")) {
      try {
        targetIds = form.ids("targetIds");
      } catch (CampaignException bad) {
        throw CombatFeatures.invalidInput("targetIds");
      }
      if (targetIds.isEmpty()) throw CombatFeatures.invalidInput("targetIds");
    }
    var use = new CombatFeatures.Use(acting, featureKey, targetId, healPoints, cureIds, targetIds);
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        combat.featureUse(campaign, id, actor, form.envelope(), use),
        "workspace");
  }

  private static <T> T featureField(Fields form, String key, Function<String, T> parse) {
    try {
      String value = form.optional(key);
      if (value != null) return parse.apply(value);
    } catch (CampaignException | IllegalArgumentException bad) {
      throw CombatFeatures.invalidInput(key);
    }
    throw CombatFeatures.invalidInput(key);
  }

  @PostMapping("/{id}/manual-moves")
  Object manualMove(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    var move =
        new CombatActions.ManualMove(
            form.uuid("actorId"), form.number("distanceFeet", 0), form.ids("leavesReachOf"));
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        combat.manualMove(campaign, id, actor, form.envelope(), move),
        "workspace");
  }

  @PostMapping("/{id}/dashes")
  Object dash(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    return simple(campaign, id, fields, principal, request, model, CombatActions.Simple.DASH);
  }

  @PostMapping("/{id}/dodges")
  Object dodge(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    return simple(campaign, id, fields, principal, request, model, CombatActions.Simple.DODGE);
  }

  @PostMapping("/{id}/disengages")
  Object disengage(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    return simple(campaign, id, fields, principal, request, model, CombatActions.Simple.DISENGAGE);
  }

  @PostMapping("/{id}/hides")
  Object hide(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        combat.hide(
            campaign,
            id,
            actor,
            form.envelope(),
            new CombatActions.Hide(
                form.spellChoiceId("actorId"),
                form.observerIds(),
                form.optionalFlag("bonusAction"),
                form.hasteAction())),
        "workspace");
  }

  @PostMapping("/{id}/hiding-rulings")
  Object hidingRuling(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        combat.hidingRuling(
            campaign,
            id,
            actor,
            form.envelope(),
            new CombatActions.HidingRuling(
                form.spellChoiceId("actorId"), form.observerIds(), form.optionalFlag("hidden"))),
        "workspace");
  }

  @PostMapping("/{id}/stealth-ties")
  Object stealthTies(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        combat.stealthTies(
            campaign,
            id,
            actor,
            form.envelope(),
            new CombatActions.StealthTie(form.uuid("actorId"), form.ids("noticedIds"))),
        "workspace");
  }

  @PostMapping("/{id}/stands")
  Object stand(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    return simple(campaign, id, fields, principal, request, model, CombatActions.Simple.STAND);
  }

  @PostMapping("/{id}/drops-prone")
  Object prone(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    return simple(campaign, id, fields, principal, request, model, CombatActions.Simple.DROP_PRONE);
  }

  private Object simple(
      UUID campaign,
      UUID id,
      MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model,
      CombatActions.Simple action) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    if (action != CombatActions.Simple.DASH && action != CombatActions.Simple.DISENGAGE)
      form.refuseHasteAction();
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        combat.simple(
            campaign,
            id,
            actor,
            form.envelope(),
            form.uuid("actorId"),
            action,
            form.flag("bonusAction"),
            form.hasteAction()),
        "workspace");
  }

  @PostMapping("/{id}/helps")
  Object help(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    form.refuseHasteAction();
    UUID recipient = form.uuid("recipientId");
    UUID target = form.uuid("targetId");
    var kind = form.optional("helpKind");
    if (kind != null && !Set.of("attack", "ability-check").contains(kind)) throw invalid();
    if ("attack".equals(kind) && (recipient == null || target == null)) throw invalid();
    if (recipient == null) recipient = target;
    if ("ability-check".equals(kind) || form.uuid("recipientId") == null) target = null;
    var result =
        combat.help(
            campaign,
            id,
            actor,
            form.envelope(),
            new CombatActions.Help(
                form.uuid("actorId"), recipient, target, form.number("distanceFeet", 5)));
    return updated(campaign, id, actor, request, model, result, "workspace");
  }

  @PostMapping("/{id}/readies")
  Object ready(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    form.refuseHasteAction();
    if ("spell".equals(form.optional("actionKind"))) {
      String trigger = form.optional("trigger");
      if (trigger == null)
        throw new CampaignException(new CampaignException.FieldError("trigger", "INCORRECT"));
      return updated(
          campaign,
          id,
          actor,
          request,
          model,
          spells.cast(campaign, id, actor, form.envelope(), spellCast(form, trigger)),
          "workspace");
    }
    var result =
        combat.ready(
            campaign,
            id,
            actor,
            form.envelope(),
            new CombatActions.Ready(
                form.uuid("actorId"), form.optional("trigger"), form.optional("actionKind")));
    return updated(campaign, id, actor, request, model, result, "workspace");
  }

  @PostMapping("/{id}/object-uses")
  Object objectUse(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    var result =
        combat.objectUse(
            campaign,
            id,
            actor,
            form.envelope(),
            new CombatActions.ObjectUse(
                form.uuid("actorId"),
                java.util.Objects.toString(form.optional("note"), ""),
                form.flag("usesAction"),
                form.optionalFlag("bonusAction"),
                form.hasteAction(),
                form.optional("itemKey"),
                form.spellChoiceId("itemId"),
                form.uuid("targetId"),
                form.optional("equipmentSlot"),
                form.optionalFlag("extinguish"),
                form.integer("distanceFeet"),
                form.choice("groundAction", CombatActions.GroundAction.class, null),
                form.choice("lightAction", CombatActions.LightAction.class, null),
                form.choice(
                    "lightFacing",
                    com.github.sbadolankaur.rpg.engine.equipment.ItemLight.Facing.class,
                    null),
                form.spellChoiceId("fuelItemId")));
    return updated(campaign, id, actor, request, model, result, "workspace");
  }

  @PostMapping("/{id}/grapple-releases")
  Object releaseGrapple(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        combat.releaseGrapple(
            campaign,
            id,
            actor,
            form.envelope(),
            new CombatActions.Help(form.uuid("actorId"), form.uuid("targetId"), null, 0)),
        "workspace");
  }

  @PostMapping("/{id}/grapples")
  Object grapple(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    return contest(
        campaign, id, fields, principal, request, model, CombatActions.ContestKind.GRAPPLE);
  }

  @PostMapping("/{id}/shoves")
  Object shove(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    return contest(
        campaign,
        id,
        fields,
        principal,
        request,
        model,
        "push".equals(new Fields(fields).optional("shoveKind"))
            ? CombatActions.ContestKind.SHOVE_PUSH
            : CombatActions.ContestKind.SHOVE_PRONE);
  }

  @PostMapping("/{id}/grapple-escapes")
  Object escape(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    return contest(
        campaign, id, fields, principal, request, model, CombatActions.ContestKind.ESCAPE);
  }

  private Object contest(
      UUID campaign,
      UUID id,
      MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model,
      CombatActions.ContestKind kind) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    form.refuseHasteAction();
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        combat.contest(
            campaign,
            id,
            actor,
            form.envelope(),
            new CombatActions.Contest(
                form.uuid("actorId"),
                form.uuid("targetId"),
                form.number("distanceFeet", 5),
                kind,
                form.flag("acrobatics"))),
        "workspace");
  }

  @PostMapping("/{id}/stabilizations")
  Object stabilize(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    return updated(
        campaign,
        id,
        actor,
        request,
        model,
        combat.firstAid(
            campaign,
            id,
            actor,
            form.envelope(),
            new CombatActions.Help(
                form.uuid("actorId"), form.uuid("targetId"), null, form.number("distanceFeet", 5))),
        "workspace");
  }

  @PostMapping("/{id}/saving-throws")
  Object save(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    return check(campaign, id, fields, principal, request, model, true);
  }

  @PostMapping("/{id}/ability-checks")
  Object check(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    return check(campaign, id, fields, principal, request, model, false);
  }

  private Object check(
      UUID campaign,
      UUID id,
      MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model,
      boolean save) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    var result =
        combat.check(
            campaign,
            id,
            actor,
            form.envelope(),
            new CombatActions.Check(
                form.uuid("actorId"),
                form.ids(save ? "targetIds" : "subjectIds"),
                form.ability(),
                form.optional("skillKey"),
                form.integer("dc"),
                save,
                form.cover(),
                form.uuid("searchTargetId"),
                form.optional("noticedOnTie") == null ? null : form.flag("noticedOnTie"),
                form.flag("requiresSight"),
                form.flag("requiresHearing"),
                form.flag("fearSourceVisible"),
                form.optionalFlag("bonusAction"),
                form.optional("sense"),
                form.optional("lightModifier")));
    return updated(campaign, id, actor, request, model, result, "workspace");
  }

  @GetMapping("/{id}/overrides/new")
  String override(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    populate(campaign, id, actor, model, Long.MAX_VALUE, 50);
    model.addAttribute(
        "preview",
        overrides.preview(
            campaign,
            id,
            actor,
            form.choice("kind", CombatOverrides.Kind.class, null),
            form.uuid("combatantId"),
            form.uuid("entryId")));
    return CampaignWeb.htmx(request) ? "demo-encounter :: override-panel" : "demo-encounter";
  }

  @PostMapping("/{id}/overrides")
  Object apply(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      HttpServletResponse response,
      Model model) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(fields);
    String kind = form.optional("kind");
    if ("end-concentration".equals(kind) || "concentration-save".equals(kind)) {
      Integer dc = "concentration-save".equals(kind) ? form.number("dc", 10) : null;
      return updated(
          campaign,
          id,
          actor,
          request,
          model,
          spells.concentration(
              campaign,
              id,
              actor,
              form.envelope(),
              new CombatSpellcasting.Concentration(form.uuid("combatantId"), dc)),
          "workspace");
    }
    String visibility = form.optional("visibility");
    if (visibility != null && !Set.of("players", "quiet").contains(visibility)) throw invalid();
    var correction =
        new CombatOverrides.Correction(
            form.choice("kind", CombatOverrides.Kind.class, null),
            form.uuid("combatantId"),
            form.uuid("entryId"),
            form.integer("amount"),
            form.optional("conditionKey"),
            form.uuid("sourceId"),
            form.optional("resourceKey"),
            form.optional("reason"),
            "quiet".equals(visibility),
            form.choice("durationKind", DurationKind.class, null),
            form.integer("durationAmount"),
            form.uuid("durationCreatureId"));
    try {
      return updated(
          campaign,
          id,
          actor,
          request,
          model,
          overrides.apply(campaign, id, actor, form.envelope(), correction),
          "workspace");
    } catch (CampaignException failure) {
      var accept = request.getHeader("Accept");
      if (accept != null && accept.contains("json")
          || !failure
              .fields()
              .contains(new CampaignException.FieldError("visibility", "INCORRECT"))) throw failure;
      response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
      populate(campaign, id, actor, model, Long.MAX_VALUE, 50);
      model.addAttribute(
          "preview",
          overrides.preview(
              campaign, id, actor, correction.kind(), correction.target(), correction.entryId()));
      model.addAttribute("draftCorrection", correction);
      model.addAttribute(
          "correctionMessage",
          "A player can now see this value, so the correction will be shown to them.");
      return CampaignWeb.htmx(request) ? "demo-encounter :: override-panel" : "demo-encounter";
    }
  }

  @PostMapping("/{id}/ammunition-recoveries")
  Object recoverAmmunition(
      @PathVariable UUID campaign,
      @PathVariable UUID id,
      Principal principal,
      @RequestParam MultiValueMap<String, String> values,
      HttpServletRequest request) {
    UUID actor = dm(campaign, principal);
    var form = new Fields(values);
    UUID character = form.uuid("characterId");
    UUID item = form.uuid("itemId");
    if (character == null)
      throw new CampaignException(new CampaignException.FieldError("characterId", "REQUIRED"));
    if (item == null)
      throw new CampaignException(new CampaignException.FieldError("itemId", "REQUIRED"));
    ammunition.recover(campaign, id, actor, form.envelope(), character, item);
    return CampaignWeb.go(request, "/campaigns/" + campaign + "/encounters/" + id);
  }

  Object updated(
      UUID campaign,
      UUID id,
      UUID actor,
      HttpServletRequest request,
      Model model,
      Reply result,
      String fragment) {
    if (CampaignWeb.htmx(request)) {
      populate(campaign, id, actor, model, Long.MAX_VALUE, 50);
      var payload = result.data();
      if (result.replay() && payload.has("triggerCues")) {
        var replay = (tools.jackson.databind.node.ObjectNode) payload.deepCopy();
        replay.remove("triggerCues");
        payload = replay;
      }
      model.addAttribute("result", payload);
      model.addAttribute("replay", result.replay());
      boolean sound = result.data().path("soundStateChanged").asBoolean(false);
      boolean cue = !result.replay() && result.data().path("triggerCues").isArray();
      boolean recap = result.data().has("recap");
      if (!sound && !cue && !recap) return "demo-encounter :: " + fragment;
      var fragments =
          org.springframework.web.servlet.view.FragmentsRendering.with(
              "demo-encounter :: " + fragment);
      if (sound) {
        model.addAttribute("soundState", ambience.view(campaign, actor));
        model.addAttribute("soundCampaignId", campaign);
        fragments.fragment("fragments/sound-state :: state");
      }
      if (cue) {
        model.addAttribute("triggerCues", result.data().path("triggerCues"));
        fragments.fragment("map-triggers :: trigger-cue");
      }
      if (recap) {
        model.addAttribute("storyPrompt", reminders.next(campaign, actor).orElse(null));
        model.addAttribute("reminderCampaignId", campaign);
        fragments.fragment("fragments/story-prompt :: prompt");
      }
      return fragments.build();
    }
    return CampaignWeb.region(request, "demo-encounter :: " + fragment, path(campaign, id));
  }

  void populate(UUID campaign, UUID id, UUID actor, Model model, long before, int limit) {
    var view = encounters.view(campaign, id, actor, before, limit);
    var reaction = commands.reaction(campaign, id, actor);
    model.addAttribute("reaction", reaction);
    if (reaction != null) {
      model.addAttribute("reactionPath", "/campaigns/" + campaign + "/reactions/" + reaction.id());
      model.addAttribute(
          "reactionDecider",
          view.combatants().stream()
              .filter(creature -> creature.id().equals(reaction.prompt().decider()))
              .map(Encounters.Combatant::name)
              .findFirst()
              .orElse("Creature"));
    }
    model.addAttribute("fight", view);
    model.addAttribute("effectsEnabled", accounts.effectsEnabled(actor));
    model.addAttribute(
        "names",
        view.combatants().stream()
            .collect(
                java.util.stream.Collectors.toMap(
                    Encounters.Combatant::id,
                    Encounters.Combatant::name,
                    (first, second) -> first)));
    // Starting a fight needs a running session, so the page says so before the DM is refused.
    model.addAttribute(
        "sessionActive",
        campaigns.requireDm(campaign, actor).sessionState()
            == com.github.sbadolankaur.rpg.campaign.application.CampaignView.SessionState.ACTIVE);
    model.addAttribute(
        "automaticSight",
        view.table().mapId() != null
            && commands.mappedLightingEnabled()
            && "AUTOMATIC".equals(settings.effective(campaign, actor).value("lightingMode")));
    model.addAttribute("mapsPath", "/campaigns/" + campaign + "/maps");
    if (view.table().phase() == EncounterState.Phase.SETUP)
      model.addAttribute("battleMaps", maps.list(campaign, actor));
    if (view.table().mapId() != null) {
      var map = mapped.view(campaign, id, actor);
      model.addAttribute("selectedMap", map.map());
      model.addAttribute("mapTokens", map.tokens());
      model.addAttribute("mapGroundItems", map.groundItems());
      model.addAttribute("mapTraps", map.traps());
      model.addAttribute("mapItemLighting", map.itemLighting());
    }

    var acting =
        view.combatants().stream()
            .filter(row -> row.id().equals(view.table().acting()))
            .findFirst()
            .orElse(null);
    model.addAttribute("acting", acting);
    model.addAttribute(
        "hasteActionAvailable",
        acting != null
            && reaction == null
            && acting.conditions().contains("srd-5.1:hasted")
            && !view.table().budget().hasteActionSpent());
    model.addAttribute(
        "castOptions",
        acting == null || reaction != null
            ? List.of()
            : spellbook.castOptions(campaign, actor, id, acting.id()));
    model.addAttribute(
        "spellMaterials",
        acting == null
            ? List.of()
            : spellbook.encounterMaterials(campaign, actor, id, acting.id()));
    model.addAttribute(
        "smitePredeclare",
        acting != null
            && acting.features().contains("srd-5.1:divine-smite")
            && "BEFORE_ATTACK"
                .equals(settings.effective(campaign, actor).value("divineSmiteTiming")));
    model.addAttribute("campaignId", campaign);
    model.addAttribute("commandPath", path(campaign, id));
    model.addAttribute("livePlayerView", livePlayerView);
    model.addAttribute(
        "liveEncounter", livePlayerView && view.table().phase() != EncounterState.Phase.SETUP);
    var campaignClock = campaignCommands.readClock(campaign, actor);
    model.addAttribute("gameSeconds", campaignClock.gameSeconds());
    model.addAttribute("campaignVersion", campaignClock.version());
    model.addAttribute(
        "recoverableAmmunition",
        view.table().phase() == EncounterState.Phase.FINISHED
            ? ammunition.available(campaign, id, actor)
            : List.of());
    model.addAttribute(
        "equipmentOptions",
        acting == null ? List.of() : spellbook.encounterItems(campaign, actor, id, acting.id()));
    model.addAttribute("conditions", view.conditionNames());
    model.addAttribute("covers", Cover.values());
    model.addAttribute("abilities", Ability.values());
    model.addAttribute(
        "durations",
        java.util.Arrays.stream(DurationKind.values())
            .filter(kind -> kind != DurationKind.INSTANT)
            .toList());
    envelope(model, reaction == null ? view.table().version() : reaction.version());
  }

  private void envelope(Model model, long version) {
    model.addAttribute("actionId", campaignCommands.newActionId());
    model.addAttribute("expectedVersion", version);
  }

  private UUID dm(UUID campaign, Principal principal) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    campaigns.requireDm(campaign, actor);
    return actor;
  }

  private static String path(UUID campaign, UUID id) {
    return "/campaigns/" + campaign + "/encounters/" + id;
  }

  private static CampaignException invalid() {
    return new CampaignException(Code.VALIDATION_FAILED);
  }

  record Fields(MultiValueMap<String, String> values) {
    String optional(String key) {
      var list = values.get(key);
      if (list == null || list.isEmpty()) return null;
      if (list.size() != 1) throw invalid();
      return list.getFirst().isBlank() ? null : list.getFirst().strip();
    }

    void refuseHasteAction() {
      if (has("hasteAction"))
        throw new CampaignException(new CampaignException.FieldError("hasteAction", "INCORRECT"));
    }

    boolean has(String key) {
      return values.containsKey(key);
    }

    void refusePoints(String... names) {
      for (String key : names) {
        if (has(key) || has(key + "[column]") || has(key + "[row]"))
          throw new CampaignException(new CampaignException.FieldError(key, "INCORRECT"));
      }
    }

    String point(String key) {
      if (has(key)) throw new CampaignException(new CampaignException.FieldError(key, "INCORRECT"));
      String column = optional(key + "[column]");
      String row = optional(key + "[row]");
      if (column == null && row == null) return null;
      if (column == null || row == null)
        throw new CampaignException(new CampaignException.FieldError(key, "INCORRECT"));
      return column + "," + row;
    }

    UUID uuid(String key) {
      return parse(optional(key), UUID::fromString);
    }

    UUID spellChoiceId(String key) {
      try {
        return uuid(key);
      } catch (CampaignException failure) {
        throw new CampaignException(new CampaignException.FieldError(key, "INCORRECT"));
      }
    }

    List<UUID> observerIds() {
      try {
        return ids("observerIds");
      } catch (CampaignException failure) {
        throw new CampaignException(new CampaignException.FieldError("observerIds", "INCORRECT"));
      }
    }

    List<UUID> ids(String key) {
      return values.getOrDefault(key, List.of()).stream()
          .map(
              raw -> {
                if (raw.isBlank()) throw invalid();
                return parse(raw, UUID::fromString);
              })
          .toList();
    }

    Integer integer(String key) {
      return parse(optional(key), Integer::valueOf);
    }

    int number(String key, int defaultValue) {
      Integer value = integer(key);
      return value == null ? defaultValue : value;
    }

    <T extends Enum<T>> T choice(String key, Class<T> type, T defaultValue) {
      var token = optional(key);
      return token == null
          ? defaultValue
          : parse(token, raw -> Enum.valueOf(type, raw.toUpperCase(Locale.ROOT).replace('-', '_')));
    }

    Ability ability() {
      var value = optional("ability");
      return value == null || value.length() < 3
          ? null
          : parse(value.substring(0, 3), raw -> Ability.valueOf(raw.toUpperCase(Locale.ROOT)));
    }

    <T> java.util.Map<UUID, T> perTarget(String field, Function<String, T> parser) {
      var results = new java.util.TreeMap<UUID, T>();
      String prefix = field + "[";
      for (String key : values.keySet()) {
        if (!key.startsWith(prefix)) continue;
        try {
          if (!key.endsWith("]")) throw new IllegalArgumentException();
          UUID target = UUID.fromString(key.substring(prefix.length(), key.length() - 1));
          String raw = optional(key);
          if (raw != null && results.putIfAbsent(target, parser.apply(raw)) != null)
            throw new IllegalArgumentException();
        } catch (CampaignException | IllegalArgumentException invalidValue) {
          throw new CampaignException(new CampaignException.FieldError(field, "INCORRECT"));
        }
      }
      return results;
    }

    java.util.Map<UUID, Cover> cover() {
      var cover = new java.util.TreeMap<UUID, Cover>();
      for (String key : values.keySet()) {
        if (!key.startsWith("cover[")) continue;
        if (!key.endsWith("]")) throw invalid();
        UUID target = parse(key.substring(6, key.length() - 1), UUID::fromString);
        var value = choice(key, Cover.class, Cover.NONE);
        if (value != Cover.NONE && cover.putIfAbsent(target, value) != null) throw invalid();
      }
      return cover;
    }

    Boolean hasteAction() {
      if (!values.containsKey("hasteAction")) return null;
      if (List.of("true").equals(values.get("hasteAction"))) return true;
      if (List.of("false").equals(values.get("hasteAction"))) return false;
      throw new CampaignException(new CampaignException.FieldError("hasteAction", "INCORRECT"));
    }

    Boolean optionalFlag(String key) {
      String value = optional(key);
      if (value == null) return null;
      return switch (value) {
        case "true", "on" -> true;
        case "false" -> false;
        default -> throw new CampaignException(new CampaignException.FieldError(key, "INCORRECT"));
      };
    }

    boolean flag(String key) {
      String value = optional(key);
      return value != null && (value.equals("true") || value.equals("on"));
    }

    Envelope envelope() {
      var id = uuid("actionId");
      Long version = parse(optional("expectedVersion"), Long::valueOf);
      if (id == null || version == null || version < 0) throw invalid();
      return new Envelope(id, version);
    }

    private static <T> T parse(String raw, Function<String, T> parser) {
      if (raw == null) return null;
      try {
        return parser.apply(raw);
      } catch (IllegalArgumentException bad) {
        throw invalid();
      }
    }
  }
}
