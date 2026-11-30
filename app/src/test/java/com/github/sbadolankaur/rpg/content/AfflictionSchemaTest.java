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

  private record Invalid(String file, String valid, String invalid) {}
}
