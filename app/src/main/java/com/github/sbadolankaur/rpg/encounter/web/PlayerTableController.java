package com.github.sbadolankaur.rpg.encounter.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignPlay;
import com.github.sbadolankaur.rpg.campaign.application.CampaignView.Role;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.application.PlayerRestView;
import com.github.sbadolankaur.rpg.campaign.web.CampaignWeb;
import com.github.sbadolankaur.rpg.encounter.application.PlayerCombatLog;
import com.github.sbadolankaur.rpg.encounter.application.PlayerReactions;
import com.github.sbadolankaur.rpg.encounter.application.PlayerViewFilter;
import com.github.sbadolankaur.rpg.identity.application.AccountDirectory;
import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@Controller
@ConditionalOnProperty("features.player-live-view")
class PlayerTableController {
  private final PlayerViewFilter views;
  private final Campaigns campaigns;
  private final AccountDirectory accounts;
  private final PlayerReactions playerReactions;
  private final PlayerCombatLog playerLog;
  private final CampaignPlay play;
  private final CampaignCommands commands;
  private final PlayerRestView rests;

  PlayerTableController(
      PlayerViewFilter views,
      Campaigns campaigns,
      AccountDirectory accounts,
      PlayerReactions playerReactions,
      PlayerCombatLog playerLog,
      CampaignPlay play,
      CampaignCommands commands,
      PlayerRestView rests) {
    this.views = views;
    this.campaigns = campaigns;
    this.accounts = accounts;
    this.playerReactions = playerReactions;
    this.playerLog = playerLog;
    this.play = play;
    this.commands = commands;
    this.rests = rests;
  }

  @GetMapping("/campaigns/{campaign}/table")
  String table(
      @PathVariable UUID campaign, Principal principal, HttpServletRequest request, Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    var membership = campaigns.requireMember(campaign, actor);
    model.addAttribute("campaignId", campaign);
    model.addAttribute("playerReaction", playerReactions.current(campaign, actor));
    model.addAttribute("dm", membership.role() == Role.DM);
    var table = views.current(campaign, actor);
    model.addAttribute("table", table);
    if (membership.role() == Role.PLAYER && table.encounterId() != null) {
      model.addAttribute(
          "playerLog", playerLog.page(campaign, table.encounterId(), actor, null, 50));
    }
    model.addAttribute("restInvitations", rests.invitations(campaign, actor));
    model.addAttribute("restProgress", rests.progress(campaign, actor));
    model.addAttribute("restResults", rests.results(campaign, actor));
    model.addAttribute("restWaiting", rests.waiting(campaign, actor));
    var place = play.sharedPlace(campaign, actor);
    model.addAttribute("place", place.orElse(null));
    model.addAttribute("gameTimeSeconds", commands.readClock(campaign, actor).gameSeconds());
    if (membership.role() == Role.DM && place.isEmpty()) {
      model.addAttribute("lastPlace", play.lastPlace(campaign, actor).orElse(null));
    }
    return CampaignWeb.htmx(request) ? "player-table :: table" : "player-table";
  }
}
