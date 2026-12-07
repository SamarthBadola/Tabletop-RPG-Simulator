package com.github.sbadolankaur.rpg.platform.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.platform.account.AccountSettings;
import com.github.sbadolankaur.rpg.platform.security.AppUserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
class AccountController {
  private static final long WINDOW_NANOS = Duration.ofHours(1).toNanos();
  private final AccountSettings accounts;
  private final Map<UUID, AttemptWindow> attempts = new HashMap<>();

  AccountController(AccountSettings accounts) {
    this.accounts = accounts;
  }

  @GetMapping("/account")
  String account(@AuthenticationPrincipal AppUserPrincipal user, HttpSession session, Model model) {
    model.addAttribute("account", accounts.account(user.getId()));
    model.addAttribute("mustChange", user.mustChangePassword());
    if (!user.mustChangePassword()) {
      addSessions(user, session, model);
    }
    return "account";
  }

  @PostMapping("/account/password")
  String password(
      @AuthenticationPrincipal AppUserPrincipal user,
      @RequestParam(required = false) String currentPassword,
      @RequestParam(required = false) String newPassword,
      HttpServletRequest request,
      HttpServletResponse response,
      @RequestHeader(name = "HX-Request", defaultValue = "false") boolean fragment,
      Model model) {
    countAttempt(user.getId());
    var change =
        accounts.changePassword(user, request.getSession().getId(), currentPassword, newPassword);
    request.changeSessionId();
    var context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(
        UsernamePasswordAuthenticationToken.authenticated(
            change.principal(), null, change.principal().getAuthorities()));
    SecurityContextHolder.setContext(context);
    new HttpSessionSecurityContextRepository().saveContext(context, request, response);
    if (user.mustChangePassword()) {
      response.setStatus(303);
      response.setHeader("Location", request.getContextPath() + "/campaigns");
      return null;
    }
    model.addAttribute("sessionsEnded", change.sessionsEnded());
    return fragment
        ? "account :: account-password"
        : account(change.principal(), request.getSession(), model);
  }

  @PostMapping("/account/sessions/{sessionId}/revocations")
  String revoke(
      @AuthenticationPrincipal AppUserPrincipal user,
      @PathVariable UUID sessionId,
      @RequestHeader(name = "HX-Request", defaultValue = "false") boolean fragment,
      HttpSession session,
      HttpServletResponse response,
      Model model) {
    if (accounts.revokeSession(user.getUsername(), sessionId, session.getId())) {
      session.invalidate();
      SecurityContextHolder.clearContext();
      response.setStatus(303);
      response.setHeader("Location", "/login");
      return null;
    }
    if (!fragment) {
      return "redirect:/account";
    }
    addSessions(user, session, model);
    return "account :: sessions";
  }

  @PostMapping("/account/preferences")
  String preferences(
      @AuthenticationPrincipal AppUserPrincipal user,
      @RequestParam(defaultValue = "false") boolean shortcuts,
      @RequestParam String theme,
      @RequestParam(required = false) Boolean effects,
      @RequestHeader(name = "HX-Request", defaultValue = "false") boolean fragment,
      Model model) {
    model.addAttribute("account", accounts.preferences(user, shortcuts, theme, effects));
    return fragment ? "account :: preferences" : "redirect:/account";
  }

  private void addSessions(AppUserPrincipal user, HttpSession session, Model model) {
    model.addAttribute("sessions", accounts.sessions(user.getUsername(), session.getId()));
  }

  private synchronized void countAttempt(UUID userId) {
    long now = System.nanoTime();
    attempts.values().removeIf(window -> window.until() - now <= 0);
    AttemptWindow current = attempts.get(userId);
    if (current != null && current.count() >= 5) {
      long wait = (current.until() - now + 999_999_999L) / 1_000_000_000L;
      throw new CampaignException(CampaignException.Code.RATE_LIMITED, wait);
    }
    if (current == null && attempts.size() >= 4096) {
      throw new CampaignException(CampaignException.Code.RATE_LIMITED, 3600);
    }
    attempts.put(
        userId,
        current == null
            ? new AttemptWindow(now + WINDOW_NANOS, 1)
            : new AttemptWindow(current.until(), current.count() + 1));
  }

  private record AttemptWindow(long until, int count) {}
}
