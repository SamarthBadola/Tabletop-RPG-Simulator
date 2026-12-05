package com.github.sbadolankaur.rpg.platform.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.identity.domain.AppUser;
import com.github.sbadolankaur.rpg.platform.account.AccountAdministration;
import com.github.sbadolankaur.rpg.platform.security.AppUserPrincipal;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@RequestMapping("/admin/users")
class AdministrationController {
  private final AccountAdministration administration;

  AdministrationController(AccountAdministration administration) {
    this.administration = administration;
  }

  @GetMapping
  String list(
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "25") int size,
      HttpSession session,
      Model model) {
    if (q.length() > 64 || page < 1 || size < 1 || size > 100) {
      String field = q.length() > 64 ? "q" : page < 1 ? "page" : "size";
      throw new CampaignException(new FieldError(field, "OUT_OF_RANGE"));
    }
    addPage(q, page, size, session, model);
    return "admin-users";
  }

  @PostMapping("/{userId}/deactivations")
  String deactivate(
      @AuthenticationPrincipal AppUserPrincipal admin,
      @PathVariable UUID userId,
      @RequestHeader(name = "HX-Request", defaultValue = "false") boolean fragment,
      Model model) {
    AppUser user = administration.deactivate(admin.getId(), userId);
    if (!fragment) {
      return "redirect:/admin/users";
    }
    addRow(user, Map.of(), model);
    return "admin-users :: user-row";
  }

  @PostMapping("/{userId}/password-resets")
  String reset(
      @AuthenticationPrincipal AppUserPrincipal admin,
      @PathVariable UUID userId,
      @RequestParam(required = false) UUID formToken,
      @RequestHeader(name = "HX-Request", defaultValue = "false") boolean fragment,
      HttpSession session,
      HttpServletResponse response,
      Model model) {
    response.setHeader("Cache-Control", "no-store");
    if (formToken == null) {
      throw new CampaignException(new FieldError("formToken", "REQUIRED"));
    }
    var result = administration.reset(admin.getId(), userId, session.getId(), formToken);
    model.addAttribute("reset", result);
    if (admin.getId().equals(userId)) {
      session.invalidate();
      return "admin-users :: password-reset";
    }
    if (fragment) {
      model.addAttribute("inlineReset", true);
      addRow(result.user(), Map.of(userId, administration.issueResetToken(session.getId())), model);
      return "admin-users :: user-row";
    }
    addPage("", 1, 25, session, model);
    return "admin-users";
  }

  private void addPage(String query, int page, int size, HttpSession session, Model model) {
    var users = administration.list(query, page, size);
    var tokens =
        users.stream()
            .filter(AppUser::isActive)
            .collect(
                Collectors.toMap(
                    AppUser::getId, user -> administration.issueResetToken(session.getId())));
    model.addAttribute("users", users);
    model.addAttribute("tokens", tokens);
    model.addAttribute("query", query);
    model.addAttribute("page", page);
    model.addAttribute("size", size);
  }

  private static void addRow(AppUser user, Map<UUID, UUID> tokens, Model model) {
    model.addAttribute("user", user);
    model.addAttribute("tokens", tokens);
  }
}
