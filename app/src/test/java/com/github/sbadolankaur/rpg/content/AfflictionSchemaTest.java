package com.github.sbadolankaur.rpg.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import org.junit.jupiter.api.Test;

class AfflictionSchemaTest {
  @Test
  void afflictionRejectsUnknownModesAndTriggerPoints() throws Exception {
    var files =
        new HashMap<>(
            PackInput.readFolder(Path.of("src/test/resources/content-fixtures/step7-combat")));
    var loader = new PackLoader();
    assertThat(loader.load(files, false, List.of()).definitions())
        .anyMatch(def -> def.key().equals("step7-test:practice-paranoia"));
    for (var invalid :
        List.of(
            new Invalid("afflictions/practice-paranoia.json", "DISADVANTAGE", "ADVANTAGE"),
            new Invalid("afflictions/practice-paralysis.json", "AFTER_DAMAGE_TAKEN", "ON_CAST"))) {
      var changed = new HashMap<>(files);
      String fixture = new String(files.get(invalid.file()), StandardCharsets.UTF_8);
      changed.put(
          invalid.file(),
          fixture.replace(invalid.valid(), invalid.invalid()).getBytes(StandardCharsets.UTF_8));
      assertThatThrownBy(() -> loader.load(changed, false, List.of()))
          .isInstanceOfSatisfying(
              ContentInvalid.class,
              error ->
                  assertThat(error.findings())
                      .extracting(ContentFinding::file)
                      .contains(invalid.file()));
    }
  }

  @Test
  void bundledMadnessHasThreeTablesAndRejectsBadChoiceData() throws Exception {
    var files = BundledContent.resources();
    var loader = new PackLoader();
    var pack = loader.load(files, true, List.of());
    assertThat(
            pack.definitions().stream()
                .filter(definition -> definition.kind().equals("afflictionTable")))
        .hasSize(3);
    assertThat(
            pack.definitions().stream()
                .filter(definition -> definition.key().startsWith("srd-5.1:madness-")))
        .hasSize(34);
    String name = "afflictions/madness-long-sense-loss.json";
    String source = new String(files.get(name), StandardCharsets.UTF_8);
    for (String invalid :
        List.of(
            source.replace("75", "74"),
            source.replace("srd-5.1:deafened", "srd-5.1:not-an-installed-condition"))) {
      var changed = new HashMap<>(files);
      changed.put(name, invalid.getBytes(StandardCharsets.UTF_8));
      assertThatThrownBy(() -> loader.load(changed, true, List.of()))
          .isInstanceOfSatisfying(
              ContentInvalid.class,
              error ->
                  assertThat(error.findings()).extracting(ContentFinding::file).contains(name));
    }
  }

  @Test
  void bundledEnvironmentPacksRejectBadDelaysAttacksAndRecovery() throws Exception {
    var files = BundledContent.resources();
    var loader = new PackLoader();
    for (var invalid :
        List.of(
            new Invalid("poisons/midnight-tears.json", "next_midnight", "sunrise"),
            new Invalid("hazards/poison-darts.json", "\"count\": 4", "\"count\": 0"),
            new Invalid("hazards/poison-darts.json", "random_in_area", "all_in_area"),
            new Invalid(
                "afflictions/sewer-plague.json",
                "\"metric\": \"exhaustion\"",
                "\"metric\": \"health\""))) {
      var copy = new HashMap<>(files);
      String original = new String(files.get(invalid.file()), StandardCharsets.UTF_8);
      assertThat(original).contains(invalid.valid());
      copy.put(
          invalid.file(),
          original.replace(invalid.valid(), invalid.invalid()).getBytes(StandardCharsets.UTF_8));
      assertThatThrownBy(() -> loader.load(copy, true, List.of()))
          .isInstanceOfSatisfying(
              ContentInvalid.class,
              error ->
                  assertThat(error.findings())
                      .extracting(ContentFinding::file)
                      .contains(invalid.file()));
    }
  }

  private record Invalid(String file, String valid, String invalid) {}
}
