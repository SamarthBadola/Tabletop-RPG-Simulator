package com.github.sbadolankaur.rpg.campaign.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignExports;
import com.github.sbadolankaur.rpg.identity.application.AccountDirectory;
import java.nio.file.Files;
import java.security.Principal;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@Controller
class CampaignExportController {
  private final CampaignExports exports;
  private final AccountDirectory accounts;

  CampaignExportController(CampaignExports exports, AccountDirectory accounts) {
    this.exports = exports;
    this.accounts = accounts;
  }

  @PostMapping("/campaigns/{campaign}/exports")
  ResponseEntity<StreamingResponseBody> export(@PathVariable UUID campaign, Principal principal) {
    var file = exports.create(campaign, CampaignWeb.actor(accounts, principal));
    return ResponseEntity.ok()
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename(file.filename()).build().toString())
        .contentType(MediaType.parseMediaType("application/zip"))
        .contentLength(file.size())
        .body(
            out -> {
              try (file) {
                Files.copy(file.path(), out);
              }
            });
  }
}
