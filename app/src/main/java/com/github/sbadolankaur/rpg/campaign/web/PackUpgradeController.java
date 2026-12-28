package com.github.sbadolankaur.rpg.campaign.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignPackUpgrades;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.application.FormTokens;
import com.github.sbadolankaur.rpg.content.PackLifecycle;
import com.github.sbadolankaur.rpg.identity.application.AccountDirectory;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Principal;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.ModelAndView;

@Controller
@RequestMapping("/campaigns/{id}/packs")
class PackUpgradeController {
  private final CampaignPackUpgrades upgrades;
  private final CampaignCommands commands;
  private final Campaigns campaigns;
  private final FormTokens tokens;
  private final AccountDirectory accounts;

  PackUpgradeController(
      CampaignPackUpgrades upgrades,
      CampaignCommands commands,
      Campaigns campaigns,
      FormTokens tokens,
      AccountDirectory accounts) {
    this.upgrades = upgrades;
    this.commands = commands;
    this.campaigns = campaigns;
    this.tokens = tokens;
    this.accounts = accounts;
  }

  @GetMapping
  String list(@PathVariable UUID id, Principal principal, HttpSession session, Model model) {
    populate(id, CampaignWeb.actor(accounts, principal), session, model);
    return "pack-lifecycle";
  }

  @GetMapping("/{packId}")
  String detail(
      @PathVariable UUID id,
      @PathVariable UUID packId,
      Principal principal,
      HttpServletRequest request,
      HttpSession session,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    model.addAttribute("packDetail", upgrades.detail(id, actor, packId));
    if (CampaignWeb.htmx(request)) return "demo-pack-upgrade :: pack-detail";
    populate(id, actor, session, model);
    return "pack-lifecycle";
  }

  @PostMapping
  String upload(
      @PathVariable UUID id,
      @RequestParam("file") MultipartFile file,
      @RequestParam UUID formToken,
      Principal principal,
      HttpServletRequest request,
      HttpSession session,
      Model model)
      throws IOException {
    UUID actor = CampaignWeb.actor(accounts, principal);
    campaigns.requireDm(id, actor);
    if (file.getSize() > upgrades.maximumUpload())
      throw new CampaignException(Code.CONTENT_INVALID, Map.of("rule", "size"));
    byte[] bytes = file.getBytes();
    String hash = archiveHash(bytes);
    FormTokens.Submission<Void> saved;
    try {
      saved =
          tokens.execute(
              CampaignWeb.formSession(session),
              uploadPurpose(id, actor),
              formToken,
              hash,
              () -> {
                String pack = upgrades.upload(id, actor, bytes).toString();
                upgrades.recordUpload(id, actor, hash, "INSTALLED", Map.of("packId", pack));
                return new FormTokens.Created<>(pack, null);
              });
    } catch (CampaignException refused) {
      upgrades.recordUpload(
          id,
          actor,
          hash,
          "REFUSED",
          Map.of("code", refused.code().name(), "details", refused.details()));
      throw refused;
    }
    if (saved.replay())
      upgrades.recordUpload(id, actor, hash, "REPLAYED", Map.of("packId", saved.location()));
    populate(id, actor, session, model);
    lifecycleReview(
        id, actor, UUID.fromString(saved.location()), PackLifecycle.Action.ENABLE, model);
    return reviewPage(request);
  }

  @PostMapping("/{packId}/reviews")
  String review(
      @PathVariable UUID id,
      @PathVariable UUID packId,
      @RequestParam String action,
      @RequestParam(required = false) String targetVersion,
      Principal principal,
      HttpServletRequest request,
      HttpSession session,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    populate(id, actor, session, model);
    if ("upgrade".equals(action)) {
      if (targetVersion == null || targetVersion.isBlank())
        throw new CampaignException(new CampaignException.FieldError("targetVersion", "REQUIRED"));
      model.addAttribute("review", upgrades.review(id, actor, packId, targetVersion));
      return CampaignWeb.htmx(request) ? "demo-pack-upgrade :: pack-review" : "pack-lifecycle";
    }
    PackLifecycle.Action choice =
        switch (action) {
          case "enable" -> PackLifecycle.Action.ENABLE;
          case "disable" -> PackLifecycle.Action.DISABLE;
          case "delete" -> PackLifecycle.Action.DELETE;
          default ->
              throw new CampaignException(
                  new CampaignException.FieldError("action", "UNKNOWN_VALUE"));
        };
    lifecycleReview(id, actor, packId, choice, model);
    return reviewPage(request);
  }

  @PostMapping("/{packId}/{operation:enablements|disablements|deletions}")
  Object applyLifecycle(
      @PathVariable UUID id,
      @PathVariable UUID packId,
      @PathVariable String operation,
      @ModelAttribute CommandForm form,
      @RequestParam String reviewHash,
      @RequestParam(required = false) List<String> confirmGroups,
      @RequestParam(required = false) String confirmName,
      Principal principal,
      HttpServletRequest request,
      HttpSession session,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    var action =
        switch (operation) {
          case "enablements" -> PackLifecycle.Action.ENABLE;
          case "disablements" -> PackLifecycle.Action.DISABLE;
          case "deletions" -> PackLifecycle.Action.DELETE;
          default -> throw new CampaignException(Code.NOT_FOUND);
        };
    try {
      upgrades.applyLifecycle(
          id,
          actor,
          packId,
          form.envelope(),
          action,
          reviewHash,
          confirmed(confirmGroups),
          confirmName);
    } catch (CampaignException failed) {
      if (failed.code() != Code.PACK_REVIEW_STALE || !CampaignWeb.htmx(request)) throw failed;
      populate(id, actor, session, model);
      lifecycleReview(id, actor, packId, action, model);
      var refreshed = new ModelAndView("pack-lifecycle :: pack-review", model.asMap());
      refreshed.setStatus(HttpStatus.CONFLICT);
      return refreshed;
    }
    populate(id, actor, session, model);
    return CampaignWeb.region(
        request, "pack-lifecycle :: pack-list", "/campaigns/" + id + "/packs");
  }

  @PostMapping("/{packId}/upgrades")
  Object apply(
      @PathVariable UUID id,
      @PathVariable UUID packId,
      @ModelAttribute CommandForm form,
      @RequestParam String targetVersion,
      @RequestParam String reviewHash,
      @RequestParam(required = false) List<String> confirmGroups,
      Principal principal,
      HttpServletRequest request,
      HttpSession session,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    upgrades.apply(
        id, actor, packId, form.envelope(), targetVersion, reviewHash, confirmed(confirmGroups));
    populate(id, actor, session, model);
    return CampaignWeb.region(
        request, "pack-lifecycle :: pack-list", "/campaigns/" + id + "/packs");
  }

  private static Set<String> confirmed(List<String> groups) {
    return groups == null ? Set.of() : Set.copyOf(groups);
  }

  private void lifecycleReview(
      UUID campaign, UUID actor, UUID pack, PackLifecycle.Action action, Model model) {
    model.addAttribute("lifecycleReview", upgrades.reviewLifecycle(campaign, actor, pack, action));
    model.addAttribute(
        "lifecycleEndpoint",
        switch (action) {
          case ENABLE -> "enablements";
          case DISABLE -> "disablements";
          case DELETE -> "deletions";
        });
  }

  private static String reviewPage(HttpServletRequest request) {
    return CampaignWeb.htmx(request) ? "pack-lifecycle :: pack-review" : "pack-lifecycle";
  }

  private void populate(UUID id, UUID actor, HttpSession session, Model model) {
    model.addAttribute("availablePacks", upgrades.available(id, actor));
    model.addAttribute("versions", upgrades.list(id, actor));
    model.addAttribute("campaignId", id);
    model.addAttribute("currentVersion", upgrades.currentVersion());
    model.addAttribute("actionId", commands.newActionId());
    model.addAttribute("expectedVersion", commands.readClock(id, actor).version());
    model.addAttribute(
        "packUploadToken",
        tokens.issue(CampaignWeb.formSession(session), uploadPurpose(id, actor)));
  }

  private static String uploadPurpose(UUID campaign, UUID actor) {
    return "pack-upload:" + campaign + ":" + actor;
  }

  private static String archiveHash(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }
}
