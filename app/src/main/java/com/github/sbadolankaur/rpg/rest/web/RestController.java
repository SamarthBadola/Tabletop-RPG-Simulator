package com.github.sbadolankaur.rpg.rest.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.web.CampaignWeb;
import com.github.sbadolankaur.rpg.campaign.web.CommandForm;
import com.github.sbadolankaur.rpg.engine.rest.RestResolver.Kind;
import com.github.sbadolankaur.rpg.engine.rest.RestResolver.Preview;
import com.github.sbadolankaur.rpg.engine.rest.RestResolver.PreviewRow;
import com.github.sbadolankaur.rpg.identity.application.AccountDirectory;
import com.github.sbadolankaur.rpg.rest.application.CampaignRests;
import com.github.sbadolankaur.rpg.rest.application.RestInput;
import com.github.sbadolankaur.rpg.rest.application.RestPlans;
import java.security.Principal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@RequestMapping("/campaigns/{id}/rests")
class RestController {
  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final CampaignRests rests;
  private final com.github.sbadolankaur.rpg.campaign.application.ReminderPreview reminders;
  private final AccountDirectory accounts;
  private final ObjectProvider<RestPlans> livePlans;

  RestController(
      Campaigns campaigns,
      CampaignCommands commands,
      CampaignRests rests,
      com.github.sbadolankaur.rpg.campaign.application.ReminderPreview reminders,
      AccountDirectory accounts,
      ObjectProvider<RestPlans> livePlans) {
    this.campaigns = campaigns;
    this.commands = commands;
    this.rests = rests;
    this.reminders = reminders;
    this.accounts = accounts;
    this.livePlans = livePlans;
  }

  @GetMapping("/new")
  String form(
      @PathVariable UUID id,
      @RequestParam(required = false) String kind,
      @RequestParam(defaultValue = "false") boolean revise,
      Principal principal,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    campaigns.requireDm(id, actor);
    var planner = livePlans.getIfAvailable();
    if (planner != null) {
      var progress = planner.progress(id, actor);
      if (progress != null) {
        model.addAttribute("campaignId", id);
        model.addAttribute("restProgress", progress);
        return "live-rest";
      }
      var review = planner.reviewInput(id, actor).orElse(null);
      if (review != null && revise) {
        var original = planner.original(id, actor);
        var selected = kind == null ? original.kind() : RestForm.kind(kind);
        var editable =
            selected == original.kind()
                ? original
                : new RestInput(
                    selected,
                    rests.minimumMinutes(id, actor, selected),
                    original.participantIds(),
                    Map.of(),
                    Map.of(),
                    false,
                    Map.of(),
                    Map.of(),
                    Map.of(),
                    List.of(),
                    List.of(),
                    Map.of());
        page(id, actor, editable, null, Map.of(), review.version(), model);
        model.addAttribute("reviseRestId", review.id());
        return "demo-rests";
      }
      if (review != null) {
        var preview = rests.preview(id, actor, review.input());
        page(
            id,
            actor,
            review.input(),
            preview.preview(),
            preview.studyItems(),
            review.version(),
            model);
        model.addAttribute("restReview", review);
        model.addAttribute("restPlanning", true);
        model.addAttribute("reminderCrossings", preview.reminderCrossings());
        return "live-rest-review";
      }
    }
    var initial = RestForm.kind(kind == null ? "short" : kind);
    var input =
        new RestInput(
            initial,
            rests.minimumMinutes(id, actor, initial),
            List.of(),
            Map.of(),
            Map.of(),
            false,
            Map.of(),
            Map.of(),
            Map.of(),
            List.of(),
            List.of(),
            Map.of());
    page(id, actor, input, null, Map.of(), commands.readClock(id, actor).version(), model);
    return "demo-rests";
  }

  @PostMapping("/previews")
  String preview(
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    campaigns.requireDm(id, actor);
    var form = new RestForm(fields);
    var input = form.input();
    var preview = rests.preview(id, actor, input);
    model.addAttribute("reviseRestId", form.id("restId"));
    model.addAttribute("reminderCrossings", preview.reminderCrossings());
    page(id, actor, input, preview.preview(), preview.studyItems(), preview.version(), model);
    boolean restPlanning = livePlans.getIfAvailable() != null;
    model.addAttribute("restPlanning", restPlanning);
    return restPlanning || !preview.reminderCrossings().isEmpty()
        ? "live-rest-review :: rest-preview"
        : "demo-rests :: rest-preview";
  }

  @PostMapping
  Object submit(
      @PathVariable UUID id,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    campaigns.requireDm(id, actor);
    var form = new RestForm(fields);
    var envelope =
        new CommandForm(
                RestForm.parse("actionId", form.single("actionId", "actionId"), UUID::fromString),
                RestForm.parse(
                    "expectedVersion",
                    form.single("expectedVersion", "expectedVersion"),
                    Long::valueOf))
            .envelope();
    var result =
        rests.submit(
            id, actor, envelope, form.input(), form.flag("confirmWarnings"), form.id("restId"));
    model.addAttribute("campaign", campaigns.requireDm(id, actor));
    if (result.data().path("pending").asBoolean(false)) {
      model.addAttribute("campaignId", id);
      model.addAttribute("restProgress", livePlans.getObject().progress(id, actor));
      return "live-rest :: my-rest";
    }
    model.addAttribute("result", result.data());
    model.addAttribute("version", result.version());
    var pending = reminders.next(id, actor);
    if (pending.isEmpty()) return "demo-rests :: rest-result";
    model.addAttribute("storyPrompt", pending.get());
    model.addAttribute("reminderCampaignId", id);
    return org.springframework.web.servlet.view.FragmentsRendering.with("demo-rests :: rest-result")
        .fragment("fragments/story-prompt :: prompt")
        .build();
  }

  private void page(
      UUID id,
      UUID actor,
      RestInput input,
      Preview preview,
      Map<UUID, CampaignRests.StudyItem> studyItems,
      long version,
      Model model) {
    model.addAttribute("campaign", campaigns.requireDm(id, actor));
    var characters = rests.characters(id, actor);
    model.addAttribute("characters", characters);
    long end =
        preview == null
            ? Math.addExact(
                commands.readClock(id, actor).gameSeconds(), input.durationMinutes() * 60L)
            : preview.end();
    model.addAttribute(
        "diseaseChoices",
        input.kind() == Kind.LONG && !input.interrupted()
            ? rests.diseaseChoices(id, actor, characters, end)
            : Map.of());
    model.addAttribute("input", input);
    model.addAttribute("longRest", input.kind() == Kind.LONG);
    model.addAttribute("preview", preview);
    model.addAttribute("studyItems", studyItems);
    var rows = new HashMap<UUID, PreviewRow>();
    if (preview != null) preview.participants().forEach(row -> rows.put(row.id(), row));
    model.addAttribute("rows", rows);
    model.addAttribute("version", version);
    model.addAttribute("ids", commands);
  }
}
