package com.github.sbadolankaur.rpg;

import com.github.sbadolankaur.rpg.platform.account.AdministratorRecovery;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class RpgApplication {
  public static void main(String[] args) {
    if (args.length == 1 && "--recover-administrator".equals(args[0])) {
      AdministratorRecovery.run();
      return;
    }
    SpringApplication.run(RpgApplication.class, args);
  }
}
