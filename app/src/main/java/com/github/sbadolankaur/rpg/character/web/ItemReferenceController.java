package com.github.sbadolankaur.rpg.character.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.web.CampaignWeb;
import com.github.sbadolankaur.rpg.engine.content.Definition;
import com.github.sbadolankaur.rpg.identity.application.AccountDirectory;
import java.security.Principal;
import java.util.Comparator;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
class ItemReferenceController {
  private final Campaigns campaigns;
  private final AccountDirectory accounts;

  ItemReferenceController(Campaigns campaigns, AccountDirectory accounts) {
    this.campaigns = campaigns;
    this.accounts = accounts;
  }

  @GetMapping("/campaigns/{campaign}/rules/items")
  String reference(
      @PathVariable UUID campaign,
      @RequestParam(defaultValue = "") String q,
      Principal principal,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    campaigns.requireDm(campaign, actor);
    String query = q.strip().toLowerCase(Locale.ROOT);
    if (query.length() > 100) throw new CampaignException(new FieldError("q", "OUT_OF_RANGE"));
    var items =
        campaigns.contentFor(campaign, actor).index().values().stream()
            .filter(
                item ->
                    item.kind().equals("item")
                        && item.name().toLowerCase(Locale.ROOT).contains(query))
            .sorted(Comparator.comparing(Definition::name).thenComparing(Definition::key))
            .toList();
    model.addAttribute("items", items);
    model.addAttribute("query", q);
    model.addAttribute("campaignId", campaign);
    return "demo-item-reference";
  }
}
