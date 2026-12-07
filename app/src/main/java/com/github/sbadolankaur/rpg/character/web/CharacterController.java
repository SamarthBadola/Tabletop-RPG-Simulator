package com.github.sbadolankaur.rpg.character.web;

import com.github.sbadolankaur.rpg.asset.application.CharacterPortraits;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignView.Role;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.web.CampaignWeb;
import com.github.sbadolankaur.rpg.campaign.web.CommandForm;
import com.github.sbadolankaur.rpg.character.application.CharacterSpellChoices;
import com.github.sbadolankaur.rpg.character.application.Characters;
import com.github.sbadolankaur.rpg.character.application.Characters.Advancement;
import com.github.sbadolankaur.rpg.character.application.Characters.Creation;
import com.github.sbadolankaur.rpg.character.application.Characters.Edit;
import com.github.sbadolankaur.rpg.character.application.Characters.Step;
import com.github.sbadolankaur.rpg.engine.character.AbilityGeneration;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.identity.application.AccountDirectory;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.security.Principal;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

@Controller
@RequestMapping("/campaigns/{id}/characters")
class CharacterController {
  private final Characters characters;
  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final AccountDirectory accounts;
  private final CharacterPortraits portraits;

  CharacterController(
      Characters characters,
      Campaigns campaigns,
      CampaignCommands commands,
      AccountDirectory accounts,
      CharacterPortraits portraits) {
    this.characters = characters;
    this.campaigns = campaigns;
    this.commands = commands;
    this.accounts = accounts;
    this.portraits = portraits;
  }

  @GetMapping
  String list(@PathVariable UUID id, Principal principal, Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    var member = campaigns.requireMember(id, actor);
    model.addAttribute("campaign", member);
    model.addAttribute("characters", characters.list(id, actor));
    model.addAttribute("dm", member.role() == Role.DM);
    return "demo-characters";
  }

  @GetMapping("/new")
  String start(@PathVariable UUID id, Principal principal, Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    return creation(
        id,
        actor,
        new Fields(new org.springframework.util.LinkedMultiValueMap<>()).creation(),
        Step.SPECIES,
        model,
        null,
        0);
  }

  @PostMapping
  Object create(
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> parameters,
      @RequestParam(name = "file", required = false) MultipartFile file,
      Principal principal,
      HttpServletRequest request,
      HttpServletResponse response,
      Model model)
      throws IOException {
    UUID actor = CampaignWeb.actor(accounts, principal);
    campaigns.requireMember(id, actor);
    var input = new Fields(parameters);
    var form = input.creation();
    Step step = input.enumValue(Step.class, "step");
    if (step == null) throw invalid();
    boolean htmx = CampaignWeb.htmx(request);
    int reached = reached(parameters);
    String nav = input.optional("nav");

    try {
      // A class that takes no fighting style must not carry one over from an earlier pick.
      if (step.ordinal() >= Step.CLASS.ordinal()
          && form.classKey() != null
          && form.fightingStyleKey() != null
          && characters.wizard(id, actor, form).styles().isEmpty()) {
        form = form.withFightingStyle(null);
      }
      // The Previous arrow and the Back button keep every answer. The Next arrow moves on only to a
      // step that was already reached, so it never skips the check that the Next button makes.
      if (input.flag("back") || "previous".equals(nav)) {
        if (step == Step.SPECIES) throw invalid();
        String page =
            creation(id, actor, form, Step.values()[step.ordinal() - 1], model, null, reached);
        return htmx ? page + " :: wizard" : page;
      }
      if ("next".equals(nav)) {
        if (step == Step.REVIEW || step.ordinal() + 1 > reached) throw invalid();
        String page =
            creation(id, actor, form, Step.values()[step.ordinal() + 1], model, null, reached);
        return htmx ? page + " :: wizard" : page;
      }
      if (input.flag("rollSet")) {
        if (step != Step.ABILITIES) throw invalid();
        characters.validateCreation(id, actor, form, Step.CLASS);
        var command = input.command();
        var result = characters.roll(id, actor, command.envelope(), form);
        var rolled =
            result.data().path("scores").valueStream().map(value -> value.intValue()).toList();
        String page = creation(id, actor, form, Step.ABILITIES, model, rolled, reached);
        return htmx ? page + " :: wizard" : page;
      }
      if (step == Step.REVIEW) {
        var result =
            characters.create(
                id,
                actor,
                input.command().envelope(),
                form,
                file == null || file.isEmpty() ? null : file.getBytes());
        return CampaignWeb.go(
            request, path(id, UUID.fromString(result.data().path("characterId").asString())));
      }
      characters.validateCreation(id, actor, form, step);
      Step next = Step.values()[step.ordinal() + 1];
      String page = creation(id, actor, form, next, model, null, Math.max(reached, next.ordinal()));
      return htmx ? page + " :: wizard" : page;
    } catch (CampaignException failure) {
      if (failure.code() == Code.ASSET_INVALID
          && (htmx
              || (request.getHeader("Accept") != null
                  && request.getHeader("Accept").contains("text/html")))) {
        model.addAttribute("formError", "Use a PNG, JPEG or WebP image under 5 MB.");
        model.addAttribute("formErrorField", "file");
        if (!htmx) response.setStatus(HttpStatus.UNPROCESSABLE_ENTITY.value());
        String page = creation(id, actor, form, step, model, null, reached);
        return htmx ? page + " :: wizard" : page;
      }
      if (!retryable(failure, request)) throw failure;
      return retry(id, actor, form, step, failure, htmx, response, model, reached);
    }
  }

  /** A browser that sent a wrong choice gets the same step back, with its choices filled in. */
  private static boolean retryable(CampaignException failure, HttpServletRequest request) {
    String accept = request.getHeader("Accept");
    return failure.code() == Code.VALIDATION_FAILED
        && (CampaignWeb.htmx(request) || accept != null && accept.contains("text/html"));
  }

  private String retry(
      UUID id,
      UUID actor,
      Creation form,
      Step step,
      CampaignException failure,
      boolean htmx,
      HttpServletResponse response,
      Model model,
      int reached) {
    var error = failure.fields().isEmpty() ? null : failure.fields().getFirst();
    Step shown = CreationMessages.stepOf(error == null ? null : error.field(), step);
    var view = characters.wizard(id, actor, form);
    model.addAttribute("formError", CreationMessages.of(error, view, form));
    model.addAttribute("formErrorField", error == null ? null : error.field());
    // htmx only swaps a successful response, so the fragment travels with 200.
    if (!htmx) response.setStatus(HttpStatus.UNPROCESSABLE_ENTITY.value());
    String page = creation(id, actor, form, shown, model, null, reached);
    return htmx ? page + " :: wizard" : page;
  }

  /** The furthest step the person has reached, as the index of the step. A missing value is 0. */
  private static int reached(MultiValueMap<String, String> parameters) {
    String raw = parameters.getFirst("reached");
    try {
      return raw == null
          ? 0
          : Math.max(0, Math.min(Step.values().length - 1, Integer.parseInt(raw.strip())));
    } catch (NumberFormatException error) {
      return 0;
    }
  }

  private String creation(
      UUID id,
      UUID actor,
      Creation form,
      Step stage,
      Model model,
      List<Integer> rolled,
      int reached) {
    var view = characters.wizard(id, actor, form);
    if (stage == Step.CLASS && form.classKey() == null && view.classes().size() == 1) {
      form =
          new Creation(
              form.speciesKey(),
              view.classes().getFirst().key(),
              null,
              form.abilityMethod(),
              form.abilityScores(),
              null,
              List.of(),
              List.of(),
              List.of(),
              List.of(),
              null,
              List.of(),
              CharacterSpellChoices.Form.EMPTY);
      view = characters.wizard(id, actor, form);
    }
    model.addAttribute("wizard", view);
    model.addAttribute("form", form);
    model.addAttribute("creationStep", stage.name().toLowerCase(Locale.ROOT));
    model.addAttribute("reached", Math.max(reached, stage.ordinal()));
    model.addAttribute("abilityNames", Ability.values());
    model.addAttribute("rolls", rolled == null ? view.rolled() : rolled);
    model.addAttribute(
        "languages",
        List.of(
            "dwarvish",
            "elvish",
            "giant",
            "gnomish",
            "goblin",
            "halfling",
            "orc",
            "abyssal",
            "celestial",
            "draconic",
            "deep_speech",
            "infernal",
            "primordial",
            "sylvan",
            "undercommon"));
    model.addAttribute("campaignId", id);
    envelope(id, actor, model);
    return "demo-character-create";
  }

  @GetMapping("/{characterId}")
  String sheet(
      @PathVariable UUID id, @PathVariable UUID characterId, Principal principal, Model model) {
    return sheet(id, CampaignWeb.actor(accounts, principal), characterId, model);
  }

  private String sheet(UUID id, UUID actor, UUID characterId, Model model) {
    model.addAttribute("sheet", characters.sheet(id, actor, characterId));
    model.addAttribute("portrait", portraits.view(id, actor, characterId));
    model.addAttribute("afflictions", characters.afflictions(id, actor, characterId));
    model.addAttribute("campaignId", id);
    envelope(id, actor, model);
    return "demo-character-sheet";
  }

  @PostMapping("/{characterId}/portraits")
  String uploadPortrait(
      @PathVariable UUID id,
      @PathVariable UUID characterId,
      @ModelAttribute CommandForm form,
      @RequestParam MultipartFile file,
      Principal principal,
      HttpServletRequest request,
      HttpServletResponse response,
      Model model)
      throws IOException {
    UUID actor = CampaignWeb.actor(accounts, principal);
    try {
      portraits.upload(id, actor, characterId, form.envelope(), file.getBytes());
      model.addAttribute("portraitNotice", "Portrait saved.");
    } catch (CampaignException failure) {
      if (failure.code() != Code.ASSET_INVALID || !wantsPage(request)) throw failure;
      model.addAttribute("portraitError", "Use a PNG, JPEG or WebP image under 5 MB.");
      if (!CampaignWeb.htmx(request)) response.setStatus(HttpStatus.UNPROCESSABLE_ENTITY.value());
    }
    return portrait(id, actor, characterId, request, model);
  }

  @PostMapping("/{characterId}/portraits/removals")
  String removePortrait(
      @PathVariable UUID id,
      @PathVariable UUID characterId,
      @ModelAttribute CommandForm form,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    portraits.remove(id, actor, characterId, form.envelope());
    model.addAttribute("portraitNotice", "Portrait removed.");
    return portrait(id, actor, characterId, request, model);
  }

  /**
   * A person at a browser sees the refusal beside the field. A script or a test gets the problem.
   */
  private static boolean wantsPage(HttpServletRequest request) {
    String accept = request.getHeader("Accept");
    return CampaignWeb.htmx(request) || (accept != null && accept.contains("text/html"));
  }

  /** The panel and the hero for a script request, and the whole sheet for a plain one. */
  private String portrait(
      UUID id, UUID actor, UUID characterId, HttpServletRequest request, Model model) {
    String page = sheet(id, actor, characterId, model);
    return CampaignWeb.htmx(request) ? "fragments/portrait :: update" : page;
  }

  @PostMapping("/{characterId}/edits")
  Object edit(
      @PathVariable UUID id,
      @PathVariable UUID characterId,
      Principal principal,
      @RequestParam MultiValueMap<String, String> parameters,
      HttpServletRequest request,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    characters.sheet(
        id, actor, characterId); // Authorize before interpreting another character's inputs.
    var input = new Fields(parameters);
    characters.edit(id, actor, characterId, input.command().envelope(), input.edit());
    sheet(id, actor, characterId, model);
    return CampaignWeb.region(request, "demo-character-sheet :: sheet", path(id, characterId));
  }

  @PostMapping("/{characterId}/level-grants")
  Object grant(
      @PathVariable UUID id,
      @PathVariable UUID characterId,
      Principal principal,
      @RequestParam MultiValueMap<String, String> parameters,
      HttpServletRequest request,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    campaigns.requireDm(id, actor);
    var input = new Fields(parameters);
    characters.grant(
        id, actor, characterId, input.command().envelope(), input.optional("classKey"));
    sheet(id, actor, characterId, model);
    return CampaignWeb.region(request, "demo-character-sheet :: sheet", path(id, characterId));
  }

  @GetMapping("/{characterId}/level-ups")
  String levelForm(
      @PathVariable UUID id, @PathVariable UUID characterId, Principal principal, Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    return level(
        id,
        actor,
        characterId,
        "class",
        new Advancement(
            null,
            null,
            null,
            Map.of(),
            null,
            false,
            null,
            List.of(),
            List.of(),
            CharacterSpellChoices.Form.EMPTY),
        model,
        0);
  }

  @PostMapping("/{characterId}/level-ups")
  Object advance(
      @PathVariable UUID id,
      @PathVariable UUID characterId,
      Principal principal,
      @RequestParam MultiValueMap<String, String> parameters,
      HttpServletRequest request,
      HttpServletResponse response,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    var input = new Fields(parameters);
    characters.sheet(id, actor, characterId);
    Advancement form = input.advancement();
    String stage = input.optional("step");
    if (stage == null) throw invalid();
    int index = LEVEL_STEPS.indexOf(stage);
    if (index < 0) throw invalid();
    int reached = levelReached(parameters);
    String nav = input.optional("nav");
    boolean htmx = CampaignWeb.htmx(request);
    try {
      // The Previous arrow and Back keep every answer. The Next arrow moves on only to a step that
      // was
      // already reached, so it never skips the check that the Next button makes.
      if (input.flag("back") || "previous".equals(nav)) {
        if (index == 0) throw invalid();
        String page =
            level(id, actor, characterId, LEVEL_STEPS.get(index - 1), form, model, reached);
        return htmx ? page + " :: wizard" : page;
      }
      if ("next".equals(nav)) {
        if (index == LEVEL_STEPS.size() - 1 || index + 1 > reached) throw invalid();
        String page =
            level(id, actor, characterId, LEVEL_STEPS.get(index + 1), form, model, reached);
        return htmx ? page + " :: wizard" : page;
      }
      if (stage.equals("review")) {
        characters.advance(id, actor, characterId, input.command().envelope(), form);
        sheet(id, actor, characterId, model);
        return CampaignWeb.region(request, "demo-character-sheet :: sheet", path(id, characterId));
      }
      String page =
          level(
              id,
              actor,
              characterId,
              LEVEL_STEPS.get(index + 1),
              form,
              model,
              Math.max(reached, index + 1));
      return htmx ? page + " :: wizard" : page;
    } catch (CampaignException failure) {
      if (!retryable(failure, request)) throw failure;
      var error = failure.fields().isEmpty() ? null : failure.fields().getFirst();
      model.addAttribute("formError", levelMessage(error));
      if (!htmx) response.setStatus(HttpStatus.UNPROCESSABLE_ENTITY.value());
      String page = level(id, actor, characterId, stage, form, model, reached);
      return htmx ? page + " :: wizard" : page;
    }
  }

  private static final List<String> LEVEL_STEPS =
      List.of("class", "hit-points", "ability-scores", "review");

  private static int levelReached(MultiValueMap<String, String> parameters) {
    String raw = parameters.getFirst("reached");
    try {
      return raw == null
          ? 0
          : Math.max(0, Math.min(LEVEL_STEPS.size() - 1, Integer.parseInt(raw.strip())));
    } catch (NumberFormatException error) {
      return 0;
    }
  }

  private static String levelMessage(CampaignException.FieldError error) {
    if (error != null && "abilityImprovements".equals(error.field())) {
      return "Choose an ability score improvement or a feat to continue.";
    }
    return CreationMessages.GENERIC;
  }

  private String level(
      UUID campaign,
      UUID actor,
      UUID character,
      String stage,
      Advancement form,
      Model model,
      int reached) {
    var plan = characters.levelPlan(campaign, actor, character, form);
    if (stage.equals("review")
        && plan.improvementRequired()
        && form.improvements().isEmpty()
        && form.featKey() == null) {
      throw new CampaignException(
          new CampaignException.FieldError("abilityImprovements", "REQUIRED"));
    }
    model.addAttribute("plan", plan);
    model.addAttribute("sheet", characters.sheet(campaign, actor, character));
    model.addAttribute("form", form);
    model.addAttribute("levelStep", stage);
    model.addAttribute("reached", Math.max(reached, LEVEL_STEPS.indexOf(stage)));
    model.addAttribute(
        "improvementRows",
        form.improvements().entrySet().stream()
            .sorted(java.util.Map.Entry.comparingByKey())
            .toList());
    model.addAttribute("campaignId", campaign);
    model.addAttribute("characterId", character);
    model.addAttribute("abilityNames", Ability.values());
    envelope(campaign, actor, model);
    return "demo-character-level";
  }

  private void envelope(UUID id, UUID actor, Model model) {
    model.addAttribute("actionId", commands.newActionId());
    model.addAttribute("expectedVersion", commands.readClock(id, actor).version());
  }

  private static String path(UUID campaign, UUID id) {
    return "/campaigns/" + campaign + "/characters/" + id;
  }

  private static CampaignException invalid() {
    return new CampaignException(Code.VALIDATION_FAILED);
  }

  private record Fields(MultiValueMap<String, String> values) {
    String optional(String name) {
      String raw = values.getFirst(name);
      return raw == null || raw.isBlank() ? null : raw.strip();
    }

    List<String> many(String name) {
      List<String> raw =
          values.getOrDefault(name, List.of()).stream()
              .map(String::strip)
              .filter(value -> !value.isEmpty())
              .toList();
      if (raw.size() > 100 || raw.stream().anyMatch(value -> value.length() > 200)) throw invalid();
      return raw;
    }

    boolean flag(String key) {
      return "true".equalsIgnoreCase(optional(key)) || "on".equalsIgnoreCase(optional(key));
    }

    <T extends Enum<T>> T enumValue(Class<T> type, String key) {
      String raw = optional(key);
      if (raw == null) return null;
      try {
        return Enum.valueOf(type, raw.toUpperCase(Locale.ROOT));
      } catch (IllegalArgumentException error) {
        throw invalid();
      }
    }

    Integer integer(String key) {
      String raw = optional(key);
      return raw == null ? null : integerValue(raw);
    }

    private static int integerValue(String text) {
      try {
        return Integer.parseInt(text);
      } catch (NumberFormatException error) {
        throw invalid();
      }
    }

    private static UUID uuid(String raw) {
      try {
        return raw == null ? null : UUID.fromString(raw);
      } catch (IllegalArgumentException error) {
        throw invalid();
      }
    }

    CommandForm command() {
      String version = optional("expectedVersion");
      try {
        return new CommandForm(
            uuid(optional("actionId")), version == null ? null : Long.parseLong(version));
      } catch (NumberFormatException error) {
        throw invalid();
      }
    }

    Creation creation() {
      return new Creation(
          optional("speciesKey"),
          optional("classKey"),
          optional("fightingStyleKey"),
          enumValue(AbilityGeneration.class, "abilityMethod"),
          many("abilityScores").stream().map(Fields::integerValue).toList(),
          optional("backgroundKey"),
          many("skillChoices"),
          many("skillReplacements"),
          many("languageChoices"),
          many("equipmentChoices"),
          optional("name"),
          many("expertiseChoices"),
          spells());
    }

    private CharacterSpellChoices.Form spells() {
      return new CharacterSpellChoices.Form(
          many("cantripKeys"), many("learnedSpellKeys"), many("preparedSpellKeys"));
    }

    Advancement advancement() {
      var changes = new EnumMap<Ability, Integer>(Ability.class);
      for (int i = 0; i < 2; i++) {
        String base = "abilityImprovements[" + i + "].";
        Ability ability = enumValue(Ability.class, base + "ability");
        Integer amount = integer(base + "amount");
        if (ability == null && amount == null) continue;
        if (ability == null || amount == null || changes.putIfAbsent(ability, amount) != null)
          throw invalid();
      }
      return new Advancement(
          optional("classKey"),
          optional("subclassKey"),
          optional("hitPointMethod"),
          Map.copyOf(changes),
          optional("featKey"),
          flag("acknowledgeLoss"),
          optional("fightingStyleKey"),
          many("expertiseChoices"),
          many("bonusSkills"),
          spells());
    }

    Edit edit() {
      var slots = new LinkedHashMap<UUID, String>();
      for (String entry : many("equipment")) {
        String[] parts = entry.split("=", -1);
        if (parts.length != 2) throw invalid();
        if (parts[1].isEmpty()) continue;
        if (slots.putIfAbsent(uuid(parts[0]), parts[1]) != null) throw invalid();
      }
      return new Edit(
          optional("section"),
          optional("name"),
          integer("currentHp"),
          integer("temporaryHp"),
          Map.copyOf(slots),
          many("abilityScores").stream().map(Fields::integerValue).toList(),
          optional("conditionKey"),
          flag("addCondition"),
          optional("resourceKey"),
          integer("used"),
          optional("itemId") == null ? null : uuid(optional("itemId")),
          integer("cost"),
          flag("useElectrum"),
          optional("containerId") == null ? null : uuid(optional("containerId")),
          optional("slotOverrideNote"));
    }
  }
}
