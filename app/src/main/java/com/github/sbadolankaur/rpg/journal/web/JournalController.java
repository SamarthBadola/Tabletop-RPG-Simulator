package com.github.sbadolankaur.rpg.journal.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.campaign.application.CampaignView.Role;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.web.CampaignWeb;
import com.github.sbadolankaur.rpg.campaign.web.CommandForm;
import com.github.sbadolankaur.rpg.identity.application.AccountDirectory;
import com.github.sbadolankaur.rpg.journal.application.Journal;
import com.github.sbadolankaur.rpg.journal.application.JournalAudience;
import com.github.sbadolankaur.rpg.journal.application.JournalCandidate;
import com.github.sbadolankaur.rpg.journal.application.JournalCandidates;
import com.github.sbadolankaur.rpg.journal.application.JournalEntry;
import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@RequestMapping("/campaigns/{campaign}/journal")
class JournalController {
  private final Journal journal;
  private final com.github.sbadolankaur.rpg.journal.application.HandoutView handouts;
  private final JournalCandidates candidates;
  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final AccountDirectory accounts;

  JournalController(
      Journal journal,
      com.github.sbadolankaur.rpg.journal.application.HandoutView handouts,
      JournalCandidates candidates,
      Campaigns campaigns,
      CampaignCommands commands,
      AccountDirectory accounts) {
    this.journal = journal;
    this.handouts = handouts;
    this.candidates = candidates;
    this.campaigns = campaigns;
    this.commands = commands;
    this.accounts = accounts;
  }

  @GetMapping
  String read(
      @PathVariable UUID campaign,
      @RequestParam(required = false) String before,
      @RequestParam(defaultValue = "50") int limit,
      @RequestParam(required = false) String kind,
      @RequestParam(required = false) String status,
      Principal principal,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    populate(campaign, actor, before, limit, kind, status, model);
    return "campaign-journal";
  }

  @PostMapping({"/entries", "/entries/{entryId}/edits"})
  Object save(
      @PathVariable UUID campaign,
      @PathVariable(required = false) UUID entryId,
      @ModelAttribute EntryForm form,
      BindingResult errors,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    campaigns.requireDm(campaign, actor);
    inputErrors(errors);
    var draft =
        new JournalEntry.Draft(
            choice("kind", form.kind(), JournalEntry.Kind.class),
            form.title(),
            form.body(),
            form.gameTime(),
            JournalAudience.fromForm(form.audience(), form.playerIds()),
            choice("status", form.status(), JournalEntry.Status.class));
    journal.save(
        campaign,
        actor,
        new CommandForm(form.actionId(), form.expectedVersion()).envelope(),
        entryId,
        draft);
    populate(campaign, actor, null, 50, null, null, model);
    return CampaignWeb.region(
        request, "campaign-journal :: journal-list", "/campaigns/" + campaign + "/journal");
  }

  @PostMapping("/candidates/{candidateId}/decisions")
  Object decideCandidate(
      @PathVariable UUID campaign,
      @PathVariable UUID candidateId,
      @ModelAttribute CandidateForm form,
      BindingResult errors,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    campaigns.requireDm(campaign, actor);
    inputErrors(errors);
    var review =
        new JournalCandidate.Review(
            choice("decision", form.decision(), JournalCandidate.Decision.class),
            JournalAudience.fromForm(form.audience(), form.playerIds()));
    candidates.decide(
        campaign,
        actor,
        new CommandForm(form.actionId(), form.expectedVersion()).envelope(),
        candidateId,
        review);
    populate(campaign, actor, null, 50, null, null, model);
    return CampaignWeb.region(
        request, "campaign-journal :: journal-list", "/campaigns/" + campaign + "/journal");
  }

  private void populate(
      UUID campaign,
      UUID actor,
      String before,
      int limit,
      String kind,
      String status,
      Model model) {
    var member = campaigns.requireMember(campaign, actor);
    boolean dm = member.role() == Role.DM;
    model.addAttribute("campaign", member);
    model.addAttribute("dm", dm);
    model.addAttribute("handouts", handouts.handouts(campaign, actor));
    model.addAttribute(
        "page",
        journal.page(
            campaign,
            actor,
            before,
            choice("kind", kind, JournalEntry.Kind.class),
            choice("status", status, JournalEntry.Status.class),
            limit));
    model.addAttribute("kind", kind);
    model.addAttribute("status", status);
    model.addAttribute("limit", limit);
    if (dm) {
      model.addAttribute("candidates", candidates.pending(campaign, actor));
      model.addAttribute("players", journal.players(campaign, actor));
      model.addAttribute("version", commands.readClock(campaign, actor).version());
      model.addAttribute("ids", commands);
    }
  }

  static <E extends Enum<E>> E choice(String field, String value, Class<E> kind) {
    if (value == null || value.isBlank()) return null;
    try {
      return Enum.valueOf(kind, value.toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException failed) {
      throw new CampaignException(new FieldError(field, "UNKNOWN_VALUE"));
    }
  }

  static void inputErrors(BindingResult errors) {
    if (errors.hasFieldErrors()) {
      throw new CampaignException(new FieldError(errors.getFieldError().getField(), "INCORRECT"));
    }
  }

  record CandidateForm(
      UUID actionId,
      Long expectedVersion,
      String decision,
      String audience,
      List<UUID> playerIds) {}

  record EntryForm(
      UUID actionId,
      Long expectedVersion,
      String kind,
      String title,
      String body,
      Long gameTime,
      String audience,
      List<UUID> playerIds,
      String status) {}
}
