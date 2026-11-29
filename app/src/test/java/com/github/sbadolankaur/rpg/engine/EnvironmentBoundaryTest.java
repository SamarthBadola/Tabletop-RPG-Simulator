package com.github.sbadolankaur.rpg.engine;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** T-100: the environment packages stay pure. Packages that do not exist yet match nothing. */
class EnvironmentBoundaryTest {
  private static final String ENGINE = "com.github.sbadolankaur.rpg.engine";

  @Test
  void theEnvironmentPackagesDoNotReachTheFrameworkTheWebLayerOrPersistence() {
    var classes =
        new ClassFileImporter()
            .importPath(Path.of("target/classes/com/github/sbadolankaur/rpg/engine"));

    noClasses()
        .that()
        .resideInAnyPackage(
            ENGINE + ".light..",
            ENGINE + ".vision..",
            ENGINE + ".fall..",
            ENGINE + ".hazard..",
            ENGINE + ".affliction..",
            ENGINE + ".grid.geometry..",
            ENGINE + ".grid.pathfinder..",
            ENGINE + ".grid.movement..")
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage(
            "org.springframework..",
            "jakarta.persistence..",
            "..encounter..",
            "..campaign..",
            "..web..",
            "..persistence..",
            "..application..")
        .check(classes);
  }
}
