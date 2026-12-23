package com.github.sbadolankaur.rpg.journal.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.web.CampaignWeb;
import com.github.sbadolankaur.rpg.campaign.web.CommandForm;
import com.github.sbadolankaur.rpg.identity.application.AccountDirectory;
import com.github.sbadolankaur.rpg.journal.application.Journal;
import com.github.sbadolankaur.rpg.journal.application.JournalAudience;
import com.github.sbadolankaur.rpg.journal.application.StoryReminder;
import com.github.sbadolankaur.rpg.journal.application.StoryReminders;
import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

@Controller
@RequestMapping("/campaigns/{campaign}/reminders")
class ReminderController {
  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final Journal journal;
  private final StoryReminders reminders;
  private final AccountDirectory accounts;

  ReminderController(
      Campaigns campaigns,
      CampaignCommands commands,
      Journal journal,
      StoryReminders reminders,
      AccountDirectory accounts) {
    this.campaigns = campaigns;
    this.commands = commands;
    this.journal = journal;
    this.reminders = reminders;
    this.accounts = accounts;
  }

  @GetMapping
  String read(@PathVariable UUID campaign, Principal principal, Model model) {
    populate(campaign, CampaignWeb.actor(accounts, principal), model);
    return "story-reminders";
  }

  @PostMapping
  Object create(
      @PathVariable UUID campaign,
      @ModelAttribute ReminderForm form,
      BindingResult errors,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    campaigns.requireDm(campaign, actor);
    JournalController.inputErrors(errors);
    var draft =
        new StoryReminder.Draft(
            JournalController.choice(
                "trigger",
                form.trigger() == null ? null : form.trigger().replace('-', '_'),
                StoryReminder.Trigger.class),
            form.sceneId(),
            form.gameTime(),
            form.note(),
            form.publicText(),
            JournalAudience.fromForm(form.audience(), form.playerIds()));
    reminders.create(
        campaign,
        actor,
        new CommandForm(form.actionId(), form.expectedVersion()).envelope(),
        draft);
    return updated(campaign, actor, request, model);
  }

  @PostMapping("/{reminderId}/decisions")
  Object decide(
      @PathVariable UUID campaign,
      @PathVariable UUID reminderId,
      @ModelAttribute DecisionForm form,
      BindingResult errors,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    campaigns.requireDm(campaign, actor);
    JournalController.inputErrors(errors);
    reminders.decide(
        campaign,
        actor,
        new CommandForm(form.actionId(), form.expectedVersion()).envelope(),
        reminderId,
        JournalController.choice("decision", form.decision(), StoryReminder.Decision.class));
    return updated(campaign, actor, request, model);
  }

  private Object updated(UUID campaign, UUID actor, HttpServletRequest request, Model model) {
    populate(campaign, actor, model);
    return CampaignWeb.region(
        request, "story-reminders :: reminders", "/campaigns/" + campaign + "/reminders");
  }

  private void populate(UUID campaign, UUID actor, Model model) {
    model.addAttribute("campaign", campaigns.requireDm(campaign, actor));
    var view = reminders.view(campaign, actor);
    model.addAttribute("view", view);
    model.addAttribute("players", journal.players(campaign, actor));
    model.addAttribute("version", view.version());
    model.addAttribute("ids", commands);
  }

  record ReminderForm(
      UUID actionId,
      Long expectedVersion,
      String trigger,
      UUID sceneId,
      Long gameTime,
      String note,
      String publicText,
      String audience,
      List<UUID> playerIds) {}

  record DecisionForm(UUID actionId, Long expectedVersion, String decision) {}
}
