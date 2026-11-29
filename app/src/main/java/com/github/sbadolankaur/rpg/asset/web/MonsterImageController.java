package com.github.sbadolankaur.rpg.asset.web;

import com.github.sbadolankaur.rpg.asset.application.MonsterImages;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.web.CampaignWeb;
import com.github.sbadolankaur.rpg.engine.content.Definition;
import com.github.sbadolankaur.rpg.identity.application.AccountDirectory;
import java.io.IOException;
import java.security.Principal;
import java.util.Comparator;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;

/** The monsters tab of the rules reference and the monster image routes (API-AST-001 to 003). */
@Controller
class MonsterImageController {
  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final MonsterImages images;
  private final AccountDirectory accounts;

  MonsterImageController(
      Campaigns campaigns,
      CampaignCommands commands,
      MonsterImages images,
      AccountDirectory accounts) {
    this.campaigns = campaigns;
    this.commands = commands;
    this.images = images;
    this.accounts = accounts;
  }

  @GetMapping("/campaigns/{campaign}/rules/monsters")
  String reference(
      @PathVariable UUID campaign,
      @RequestParam(defaultValue = "") String q,
      Principal principal,
      Model model) {
    UUID actor = dm(campaign, principal);
    String query = q.strip().toLowerCase(Locale.ROOT);
    if (query.length() > 100) throw new CampaignException(new FieldError("q", "OUT_OF_RANGE"));
    var monsters =
        campaigns.contentFor(campaign, actor).index().values().stream()
            .filter(
                monster ->
                    monster.kind().equals("monster")
                        && monster.name().toLowerCase(Locale.ROOT).contains(query))
            .sorted(Comparator.comparing(Definition::name).thenComparing(Definition::key))
            .limit(100)
            .toList();
    model.addAttribute("monsters", monsters);
    model.addAttribute("query", q);
    model.addAttribute("campaignId", campaign);
    model.addAttribute("actionId", commands.newActionId());
    model.addAttribute("expectedVersion", commands.readClock(campaign, actor).version());
    return "demo-monster-reference";
  }

  @PostMapping("/campaigns/{campaign}/monsters/{contentKey}/images")
  String upload(
      @PathVariable UUID campaign,
      @PathVariable String contentKey,
      @RequestParam UUID actionId,
      @RequestParam long expectedVersion,
      @RequestParam("file") MultipartFile file,
      Principal principal,
      Model model)
      throws IOException {
    UUID actor = dm(campaign, principal);
    var reply =
        images.upload(
            campaign, actor, new Envelope(actionId, expectedVersion), contentKey, file.getBytes());
    model.addAttribute("monsterKey", contentKey);
    model.addAttribute("result", reply.data());
    model.addAttribute("campaignId", campaign);
    return "demo-monster-image";
  }

  @PostMapping("/campaigns/{campaign}/monsters/{contentKey}/images/removals")
  String remove(
      @PathVariable UUID campaign,
      @PathVariable String contentKey,
      @RequestParam UUID actionId,
      @RequestParam long expectedVersion,
      Principal principal,
      Model model) {
    UUID actor = dm(campaign, principal);
    images.remove(campaign, actor, new Envelope(actionId, expectedVersion), contentKey);
    model.addAttribute("monsterKey", contentKey);
    model.addAttribute("result", null);
    model.addAttribute("campaignId", campaign);
    return "demo-monster-image";
  }

  @GetMapping("/campaigns/{campaign}/assets/{assetId}")
  ResponseEntity<byte[]> asset(
      @PathVariable UUID campaign, @PathVariable String assetId, Principal principal) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    var served =
        images
            .serve(campaign, actor, assetId)
            .orElseThrow(() -> new CampaignException(Code.NOT_FOUND));
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(served.mediaType()))
        .header("X-Content-Type-Options", "nosniff")
        .cacheControl(CacheControl.maxAge(java.time.Duration.ofDays(1)).cachePrivate())
        .body(served.bytes());
  }

  @ExceptionHandler(MaxUploadSizeExceededException.class)
  void tooLarge() {
    throw new CampaignException(Code.ASSET_INVALID);
  }

  private UUID dm(UUID campaign, Principal principal) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    campaigns.requireDm(campaign, actor);
    return actor;
  }
}
