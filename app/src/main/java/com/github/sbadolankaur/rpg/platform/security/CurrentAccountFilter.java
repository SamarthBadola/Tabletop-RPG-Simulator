package com.github.sbadolankaur.rpg.platform.security;

import com.github.sbadolankaur.rpg.platform.account.AccountSettings;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

final class CurrentAccountFilter extends OncePerRequestFilter {
  private final AccountSettings accounts;

  CurrentAccountFilter(AccountSettings accounts) {
    this.accounts = accounts;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws IOException, ServletException {
    var context = SecurityContextHolder.getContext();
    var authentication = context.getAuthentication();
    if (authentication == null
        || !(authentication.getPrincipal() instanceof AppUserPrincipal principal)) {
      chain.doFilter(request, response);
      return;
    }

    var current = accounts.currentPrincipal(principal);
    if (current.isEmpty()) {
      var session = request.getSession(false);
      if (session != null) {
        session.invalidate();
      }
      SecurityContextHolder.clearContext();
      chain.doFilter(request, response);
      return;
    }
    AppUserPrincipal user = current.orElseThrow();
    var auth = UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities());
    auth.setDetails(authentication.getDetails());
    var refreshed = SecurityContextHolder.createEmptyContext();
    refreshed.setAuthentication(auth);
    SecurityContextHolder.setContext(refreshed);
    // Do not persist a reloaded security context over one concurrently changed by a password reset.
    var session = request.getSession(false);
    if (session != null && session.getAttribute("accountDeviceRecorded") == null) {
      accounts.recordDevice(session.getId(), request.getHeader("User-Agent"));
      session.setAttribute("accountDeviceRecorded", true);
    }
    String path = request.getRequestURI().substring(request.getContextPath().length());
    if (user.mustChangePassword() && !allowedWhileChangingPassword(path, request.getMethod())) {
      response.setStatus(HttpServletResponse.SC_SEE_OTHER);
      response.setHeader("Location", request.getContextPath() + "/account");
      return;
    }
    chain.doFilter(request, response);
  }

  private static boolean allowedWhileChangingPassword(String path, String method) {
    return ("/account".equals(path) && "GET".equals(method))
        || ("/account/password".equals(path) && "POST".equals(method))
        || "/logout".equals(path)
        || "/health".equals(path)
        || path.startsWith("/css/")
        || path.startsWith("/js/")
        || path.startsWith("/vendor/")
        || path.startsWith("/fonts/")
        || "/favicon.ico".equals(path);
  }
}
