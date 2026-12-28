package com.github.sbadolankaur.rpg.campaign.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.application.Checkpoints;
import com.github.sbadolankaur.rpg.identity.application.AccountDirectory;
import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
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
@RequestMapping("/campaigns/{campaign}/checkpoints")
class CheckpointController {
  private final Checkpoints checkpoints;
  private final CampaignCommands commands;
  private final Campaigns campaigns;
  private final AccountDirectory accounts;

  CheckpointController(
      Checkpoints checkpoints,
      CampaignCommands commands,
      Campaigns campaigns,
      AccountDirectory accounts) {
    this.checkpoints = checkpoints;
    this.commands = commands;
    this.campaigns = campaigns;
    this.accounts = accounts;
  }

  @GetMapping
  String list(@PathVariable UUID campaign, Principal principal, Model model) {
    populate(campaign, CampaignWeb.actor(accounts, principal), model);
    return "campaign-checkpoints";
  }

  @PostMapping
  Object save(
      @PathVariable UUID campaign,
      @ModelAttribute ManualForm form,
      BindingResult errors,
      Principal principal,
      Model model,
      HttpServletRequest request) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    campaigns.requireDm(campaign, actor);
    validate(errors);
    checkpoints.save(
        campaign,
        actor,
        new CommandForm(form.actionId(), form.expectedVersion()).envelope(),
        new Checkpoints.Manual(
            form.label() == null || form.label().isBlank() ? null : form.label(),
            form.slot(),
            form.replaceCheckpointId()));
    populate(campaign, actor, model);
    return CampaignWeb.region(
        request, "campaign-checkpoints :: checkpoints", "/campaigns/" + campaign + "/checkpoints");
  }

  @PostMapping("/{checkpointId}/restorations")
  Object restore(
      @PathVariable UUID campaign,
      @PathVariable UUID checkpointId,
      @ModelAttribute RestoreForm form,
      BindingResult errors,
      Principal principal,
      HttpServletRequest request) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    campaigns.requireDm(campaign, actor);
    validate(errors);
    var reply =
        checkpoints.restore(
            campaign,
            actor,
            new CommandForm(form.actionId(), form.expectedVersion()).envelope(),
            checkpointId,
            form.confirmName());
    return CampaignWeb.go(
        request,
        "/campaigns/"
            + campaign
            + "?checkpointId="
            + reply.data().path("beforeRestoreId").asString());
  }

  private void populate(UUID campaign, UUID actor, Model model) {
    var page = checkpoints.list(campaign, actor);
    model.addAttribute("campaign", page.campaign());
    model.addAttribute("checkpoints", page.checkpoints());
    model.addAttribute("version", page.version());
    model.addAttribute("ids", commands);
  }

  private static void validate(BindingResult errors) {
    if (errors.hasFieldErrors())
      throw new CampaignException(new FieldError(errors.getFieldError().getField(), "INCORRECT"));
  }

  record ManualForm(
      UUID actionId, Long expectedVersion, String label, Integer slot, UUID replaceCheckpointId) {}

  record RestoreForm(UUID actionId, Long expectedVersion, String confirmName) {}
}
