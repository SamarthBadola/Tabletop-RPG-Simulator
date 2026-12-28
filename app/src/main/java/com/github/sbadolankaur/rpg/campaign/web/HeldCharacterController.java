package com.github.sbadolankaur.rpg.campaign.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.HeldCharacters;
import com.github.sbadolankaur.rpg.identity.application.AccountDirectory;
import java.security.Principal;
import java.util.UUID;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
class HeldCharacterController {
  private final HeldCharacters held;
  private final CampaignCommands commands;
  private final AccountDirectory accounts;

  HeldCharacterController(
      HeldCharacters held, CampaignCommands commands, AccountDirectory accounts) {
    this.held = held;
    this.commands = commands;
    this.accounts = accounts;
  }

  @PostMapping("/campaigns/{campaign}/characters/{characterId}/discards")
  String discard(
      @PathVariable UUID campaign,
      @PathVariable UUID characterId,
      @RequestParam(required = false) String confirmName,
      @ModelAttribute CommandForm form,
      Principal principal,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    held.discard(campaign, actor, form.envelope(), characterId, confirmName);
    model.addAttribute("campaignId", campaign);
    model.addAttribute("heldCharacters", held.list(campaign, actor));
    model.addAttribute("ids", commands);
    model.addAttribute("version", commands.readClock(campaign, actor).version());
    return "held-players :: held-characters";
  }
}
