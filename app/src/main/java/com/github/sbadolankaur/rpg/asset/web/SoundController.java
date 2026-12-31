package com.github.sbadolankaur.rpg.asset.web;

import com.github.sbadolankaur.rpg.asset.application.SoundLibrary;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.web.CampaignWeb;
import com.github.sbadolankaur.rpg.campaign.web.CommandForm;
import com.github.sbadolankaur.rpg.identity.application.AccountDirectory;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.security.Principal;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

@Controller
@RequestMapping("/campaigns/{campaign}/sounds")
class SoundController {
  private final SoundLibrary sounds;
  private final com.github.sbadolankaur.rpg.campaign.application.CampaignPlay play;
  private final com.github.sbadolankaur.rpg.campaign.application.CampaignAmbience ambience;
  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final AccountDirectory accounts;

  SoundController(
      SoundLibrary sounds,
      com.github.sbadolankaur.rpg.campaign.application.CampaignPlay play,
      com.github.sbadolankaur.rpg.campaign.application.CampaignAmbience ambience,
      Campaigns campaigns,
      CampaignCommands commands,
      AccountDirectory accounts) {
    this.sounds = sounds;
    this.play = play;
    this.ambience = ambience;
    this.campaigns = campaigns;
    this.commands = commands;
    this.accounts = accounts;
  }

  @GetMapping
  String list(@PathVariable UUID campaign, Principal principal, Model model) {
    populate(campaign, CampaignWeb.actor(accounts, principal), model);
    return "sound-library";
  }

  @PostMapping
  Object upload(
      @PathVariable UUID campaign,
      @RequestParam("file") MultipartFile file,
      @RequestParam String name,
      @RequestParam String kind,
      @RequestParam(required = false) String playsOn,
      @RequestParam UUID actionId,
      @RequestParam long expectedVersion,
      Principal principal,
      HttpServletRequest request,
      Model model)
      throws IOException {
    UUID dm = CampaignWeb.actor(accounts, principal);
    campaigns.requireDm(campaign, dm);
    if (file.getSize() > sounds.maxBytes()) throw new CampaignException(Code.ASSET_INVALID);
    sounds.upload(
        campaign,
        dm,
        new CommandForm(actionId, expectedVersion).envelope(),
        name,
        kind,
        playsOn,
        file.getBytes());
    return updated(campaign, dm, request, model);
  }

  @PostMapping("/{soundId}/removals")
  Object remove(
      @PathVariable UUID campaign,
      @PathVariable UUID soundId,
      @RequestParam UUID actionId,
      @RequestParam long expectedVersion,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID dm = CampaignWeb.actor(accounts, principal);
    sounds.remove(campaign, dm, new CommandForm(actionId, expectedVersion).envelope(), soundId);
    return updated(campaign, dm, request, model);
  }

  @GetMapping("/{soundId}")
  ResponseEntity<Resource> listen(
      @PathVariable UUID campaign, @PathVariable UUID soundId, Principal principal) {
    var audio = sounds.audio(campaign, CampaignWeb.actor(accounts, principal), soundId);
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(audio.mediaType()))
        .eTag(audio.hash())
        .cacheControl(CacheControl.noCache().cachePrivate())
        .header("X-Content-Type-Options", "nosniff")
        .body(audio.resource());
  }

  private Object updated(UUID campaign, UUID dm, HttpServletRequest request, Model model) {
    populate(campaign, dm, model);
    return CampaignWeb.region(
        request, "sound-library :: sounds", "/campaigns/" + campaign + "/sounds");
  }

  private void populate(UUID campaign, UUID dm, Model model) {
    model.addAttribute("campaign", campaigns.requireDm(campaign, dm));
    model.addAttribute("tracks", sounds.list(campaign, dm));
    model.addAttribute("soundChoices", ambience.music(campaign, dm));
    model.addAttribute("scenes", play.scenes(campaign, dm));
    model.addAttribute("effectCues", sounds.recentEffects(campaign, dm));
    model.addAttribute("soundState", ambience.view(campaign, dm));
    model.addAttribute("soundCampaignId", campaign);
    model.addAttribute("ids", commands);
    model.addAttribute("version", commands.readClock(campaign, dm).version());
  }
}
