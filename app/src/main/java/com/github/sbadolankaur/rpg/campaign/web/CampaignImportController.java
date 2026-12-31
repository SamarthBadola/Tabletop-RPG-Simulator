package com.github.sbadolankaur.rpg.campaign.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.campaign.application.CampaignImports;
import com.github.sbadolankaur.rpg.campaign.application.FormTokens;
import com.github.sbadolankaur.rpg.campaign.application.ImportLimiter;
import com.github.sbadolankaur.rpg.identity.application.AccountDirectory;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Principal;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

@Controller
class CampaignImportController {
  private final CampaignImports imports;
  private final ImportLimiter limiter;
  private final FormTokens tokens;
  private final AccountDirectory accounts;

  CampaignImportController(
      CampaignImports imports,
      ImportLimiter limiter,
      FormTokens tokens,
      AccountDirectory accounts) {
    this.imports = imports;
    this.limiter = limiter;
    this.tokens = tokens;
    this.accounts = accounts;
  }

  @GetMapping("/imports")
  String form(Principal principal, HttpSession session, Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    model.addAttribute(
        "formToken", tokens.issue(CampaignWeb.formSession(session), previewPurpose(actor)));
    return "campaign-import";
  }

  @PostMapping("/imports")
  Object submit(
      @RequestParam("file") MultipartFile file,
      @RequestParam UUID formToken,
      @RequestParam(required = false) String name,
      Principal principal,
      HttpSession session,
      HttpServletRequest request,
      Model model)
      throws IOException {
    UUID actor = CampaignWeb.actor(accounts, principal);
    if (file.getSize() > CampaignImports.MAX_BYTES)
      throw new CampaignException(Code.CONTENT_INVALID, Map.of("rule", "size"));
    String title = name == null ? "" : name.strip();
    if (title.codePointCount(0, title.length()) > 80)
      throw new CampaignException(new FieldError("name", "OUT_OF_RANGE"));
    try (var archive = ArchiveUpload.open(request, file)) {
      return submit(
          actor,
          formToken,
          title,
          request,
          session,
          model,
          archive.path(),
          archive.digest(),
          Math.toIntExact(file.getSize()));
    }
  }

  private Object submit(
      UUID actor,
      UUID formToken,
      String title,
      HttpServletRequest request,
      HttpSession session,
      Model model,
      Path archive,
      String archiveHash,
      int compressedBytes) {
    String formSession = CampaignWeb.formSession(session);
    String input = archiveHash + ":" + title;
    String confirmation =
        "campaign-import-confirm:" + actor + ":" + digest(input.getBytes(StandardCharsets.UTF_8));
    if (tokens.isFor(formSession, confirmation, formToken)) {
      String target =
          tokens.createOnce(
              formSession,
              confirmation,
              formToken,
              input,
              () ->
                  limiter.confirmFile(
                      () -> "/campaigns/" + imports.create(actor, title, archive) + "/players"));
      return CampaignWeb.go(request, target);
    }
    var issued =
        tokens.execute(
            formSession,
            previewPurpose(actor),
            formToken,
            input,
            () ->
                limiter.importFile(
                    actor,
                    () -> {
                      var review = imports.review(archive, compressedBytes);
                      UUID next = tokens.issue(formSession, confirmation);
                      return new FormTokens.Created<>(next.toString(), review);
                    }));
    model.addAttribute("formToken", UUID.fromString(issued.location()));
    model.addAttribute(
        "review",
        issued.replay()
            ? limiter.importFile(actor, () -> imports.review(archive, compressedBytes))
            : issued.firstResponseValue());
    model.addAttribute("requestedName", title);
    return "campaign-import";
  }

  private static String previewPurpose(UUID actor) {
    return "campaign-import-preview:" + actor;
  }

  private static String digest(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }
}
