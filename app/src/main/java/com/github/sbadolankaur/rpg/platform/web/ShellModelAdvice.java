package com.github.sbadolankaur.rpg.platform.web;

import com.github.sbadolankaur.rpg.platform.security.AppUserPrincipal;
import java.security.Principal;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/**
 * Puts the signed-in person's name in every view model, for the account menu in the page header.
 */
@ControllerAdvice
class ShellModelAdvice {
  @ModelAttribute("instanceAdministrator")
  boolean instanceAdministrator(Principal principal) {
    return principal instanceof Authentication authentication
        && authentication.getPrincipal() instanceof AppUserPrincipal user
        && user.isInstanceAdmin()
        && !user.mustChangePassword();
  }

  @ModelAttribute("viewerName")
  String viewerName(Principal principal) {
    return principal == null ? null : principal.getName();
  }
}
