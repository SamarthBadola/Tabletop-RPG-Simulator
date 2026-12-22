package com.github.sbadolankaur.rpg.encounter.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignView.Role;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.web.CampaignWeb;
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

  PlayerTableController(PlayerViewFilter views, Campaigns campaigns, AccountDirectory accounts) {
    this.views = views;
    this.campaigns = campaigns;
    this.accounts = accounts;
  }

  @GetMapping("/campaigns/{campaign}/table")
  String table(
      @PathVariable UUID campaign, Principal principal, HttpServletRequest request, Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    var membership = campaigns.requireMember(campaign, actor);
    model.addAttribute("campaignId", campaign);
    model.addAttribute("dm", membership.role() == Role.DM);
    model.addAttribute("table", views.current(campaign, actor));
    return CampaignWeb.htmx(request) ? "player-table :: table" : "player-table";
  }
}
