package com.github.sbadolankaur.rpg.rest.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignView.Role;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.application.ReminderPreview;
import com.github.sbadolankaur.rpg.campaign.web.CampaignWeb;
import com.github.sbadolankaur.rpg.identity.application.AccountDirectory;
import com.github.sbadolankaur.rpg.rest.application.CampaignRests;
import com.github.sbadolankaur.rpg.rest.application.CampaignRests.RestDecision;
import com.github.sbadolankaur.rpg.rest.application.RestInput;
import com.github.sbadolankaur.rpg.rest.application.RestPlans;
import java.security.Principal;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@ConditionalOnProperty("features.player-live-view")
@RequestMapping("/campaigns/{campaign}/rests")
class RestPlanningController {
  private final RestPlans plans;
  private final CampaignRests rests;
  private final AccountDirectory accounts;
  private final Campaigns campaigns;
  private final ReminderPreview reminders;

  RestPlanningController(
      RestPlans plans,
      CampaignRests rests,
      AccountDirectory accounts,
      Campaigns campaigns,
      ReminderPreview reminders) {
    this.plans = plans;
    this.rests = rests;
    this.accounts = accounts;
    this.campaigns = campaigns;
    this.reminders = reminders;
  }

  @PostMapping("/openings")
  String open(
      @PathVariable UUID campaign,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    var form = new RestForm(fields);
    var reply = plans.open(campaign, actor, form.envelope(), form.id("restId"), form.input());
    return status(campaign, actor, reply, model);
  }

  @PostMapping("/{restId}/plans")
  String plan(
      @PathVariable UUID campaign,
      @PathVariable UUID restId,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    var form = new RestForm(fields);
    UUID character = form.id("characterId");
    if (character == null) throw RestInput.invalid("characterId", "REQUIRED");
    plans.plan(campaign, actor, form.envelope(), restId, character, form.playerPlan(character));
    model.addAttribute("campaignId", campaign);
    model.addAttribute("restInvitations", plans.invitations(campaign, actor));
    return "live-rest :: my-rest";
  }

  @PostMapping("/{restId}/decisions")
  Object decide(
      @PathVariable UUID campaign,
      @PathVariable UUID restId,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      Model model,
      jakarta.servlet.http.HttpServletRequest request) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    var form = new RestForm(fields);
    UUID character = form.id("characterId");
    UUID decisionId = form.id("decisionId");
    if (character == null) throw RestInput.invalid("characterId", "REQUIRED");
    if (decisionId == null) throw RestInput.invalid("decisionId", "REQUIRED");
    String answer = form.single("decision", "decision");
    if (!"roll".equals(answer) && !"stop".equals(answer))
      throw RestInput.invalid("decision", answer == null ? "REQUIRED" : "INCORRECT");
    var reply =
        rests.decide(
            campaign,
            actor,
            form.envelope(),
            new RestDecision(
                restId, character, decisionId, "roll".equals(answer), form.flag("confirm")));
    model.addAttribute("campaignId", campaign);
    if (CampaignWeb.htmx(request)
        && campaigns.requireMember(campaign, actor).role() == Role.DM
        && !reply.data().path("pending").asBoolean()) {
      model.addAttribute("campaign", campaigns.requireDm(campaign, actor));
      model.addAttribute("result", reply.data());
      model.addAttribute("version", reply.version());
      model.addAttribute("storyPrompt", reminders.next(campaign, actor).orElse(null));
      model.addAttribute("reminderCampaignId", campaign);
      return org.springframework.web.servlet.view.FragmentsRendering.with(
              "demo-rests :: rest-result")
          .fragment("fragments/story-prompt :: prompt")
          .build();
    }
    model.addAttribute("restProgress", plans.progress(campaign, actor));
    model.addAttribute("restResults", plans.results(campaign, actor));
    model.addAttribute("restWaiting", plans.waiting(campaign, actor));
    return CampaignWeb.region(request, "live-rest :: my-rest", "/campaigns/" + campaign + "/table");
  }

  @PostMapping("/{restId}/cancellations")
  String cancel(
      @PathVariable UUID campaign,
      @PathVariable UUID restId,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    var reply = plans.cancel(campaign, actor, new RestForm(fields).envelope(), restId);
    return status(campaign, actor, reply, model);
  }

  private String status(
      UUID campaign,
      UUID actor,
      com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Reply reply,
      Model model) {
    model.addAttribute("campaignId", campaign);
    model.addAttribute("restStatus", plans.status(campaign, actor));
    model.addAttribute("closed", reply.data().path("closed").asBoolean(false));
    return "live-rest :: rest-status";
  }
}
