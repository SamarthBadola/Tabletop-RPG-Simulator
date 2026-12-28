package com.github.sbadolankaur.rpg.asset.web;

import com.github.sbadolankaur.rpg.asset.application.SceneImages;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.web.CampaignWeb;
import com.github.sbadolankaur.rpg.campaign.web.CommandForm;
import com.github.sbadolankaur.rpg.identity.application.AccountDirectory;
import com.github.sbadolankaur.rpg.journal.application.JournalAudience;
import java.io.IOException;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

@Controller
@RequestMapping("/campaigns/{campaign}")
class SceneImageController {
  private final SceneImages images;
  private final Campaigns campaigns;
  private final AccountDirectory accounts;

  SceneImageController(SceneImages images, Campaigns campaigns, AccountDirectory accounts) {
    this.images = images;
    this.campaigns = campaigns;
    this.accounts = accounts;
  }

  @PostMapping("/scenes/{sceneId}/images")
  String preview(
      @PathVariable UUID campaign,
      @PathVariable UUID sceneId,
      @RequestParam("file") MultipartFile file,
      @RequestParam UUID actionId,
      @RequestParam long expectedVersion,
      Principal principal,
      Model model)
      throws IOException {
    UUID actor = dm(campaign, principal);
    var result =
        images.preview(
            campaign,
            actor,
            new CommandForm(actionId, expectedVersion).envelope(),
            sceneId,
            bytes(file));
    model.addAttribute("campaignId", campaign);
    model.addAttribute("result", result.data());
    return "shared-image :: result";
  }

  @PostMapping("/handouts")
  String handout(
      @PathVariable UUID campaign,
      @RequestParam("file") MultipartFile file,
      @RequestParam String title,
      @RequestParam(required = false) String audience,
      @RequestParam(required = false) List<UUID> playerIds,
      @RequestParam UUID actionId,
      @RequestParam long expectedVersion,
      Principal principal,
      Model model)
      throws IOException {
    UUID actor = dm(campaign, principal);
    var result =
        images.handout(
            campaign,
            actor,
            new CommandForm(actionId, expectedVersion).envelope(),
            title,
            JournalAudience.fromForm(audience, playerIds),
            bytes(file));
    model.addAttribute("campaignId", campaign);
    model.addAttribute("result", result.data());
    return "shared-image :: result";
  }

  private UUID dm(UUID campaign, Principal principal) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    campaigns.requireDm(campaign, actor);
    return actor;
  }

  private byte[] bytes(MultipartFile file) throws IOException {
    if (file.getSize() > images.maxBytes()) throw new CampaignException(Code.ASSET_INVALID);
    return file.getBytes();
  }
}
