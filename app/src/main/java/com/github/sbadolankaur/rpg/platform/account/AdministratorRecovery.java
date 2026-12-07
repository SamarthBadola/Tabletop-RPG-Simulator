package com.github.sbadolankaur.rpg.platform.account;

import com.github.sbadolankaur.rpg.RpgApplication;
import com.github.sbadolankaur.rpg.identity.application.PasswordPolicy;
import java.io.Console;
import java.util.Arrays;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

public final class AdministratorRecovery {
  private AdministratorRecovery() {}

  public static void run() {
    Console console = System.console();
    if (console == null) {
      throw new IllegalStateException("Administrator recovery requires an interactive terminal.");
    }
    char[] first = console.readPassword("New administrator password: ");
    char[] repeated = null;
    try {
      if (first == null) {
        throw new IllegalArgumentException("Administrator recovery was cancelled.");
      }
      String password = new String(first);
      if (!PasswordPolicy.hasValidLength(password) || PasswordPolicy.isCommon(password)) {
        throw new IllegalArgumentException("Use an uncommon password of 10 to 128 characters.");
      }
      repeated = console.readPassword("Repeat the new password: ");
      if (!Arrays.equals(first, repeated)) {
        throw new IllegalArgumentException("The passwords do not match.");
      }
      try (var context =
          new SpringApplicationBuilder(RpgApplication.class).web(WebApplicationType.NONE).run()) {
        context.getBean(AccountAdministration.class).recoverAdministrator(password);
      }
      console.printf("Administrator password changed. Previous sessions ended.%n");
    } finally {
      if (first != null) Arrays.fill(first, '\0');
      if (repeated != null) Arrays.fill(repeated, '\0');
    }
  }
}
