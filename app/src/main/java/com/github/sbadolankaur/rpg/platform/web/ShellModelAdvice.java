package com.github.sbadolankaur.rpg.platform.web;

import java.security.Principal;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/**
 * Puts the signed-in person's name in every view model, for the account menu in the page header.
 */
@ControllerAdvice
class ShellModelAdvice {
  @ModelAttribute("viewerName")
  String viewerName(Principal principal) {
    return principal == null ? null : principal.getName();
  }
}
