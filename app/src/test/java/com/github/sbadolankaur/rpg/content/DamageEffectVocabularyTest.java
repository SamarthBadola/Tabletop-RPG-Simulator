package com.github.sbadolankaur.rpg.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The `damage` effect type: registered with its parameters, and checked like every other name. */
class DamageEffectVocabularyTest {
  private static final String MONSTER = "monsters/ankheg.json";
  private final PackLoader loader = new PackLoader();

  private static Map<String, byte[]> bundled() throws Exception {
    return new HashMap<>(PackInput.readFolder(Path.of("src/main/resources/content/srd-5.1")));
  }

  private static String text(Map<String, byte[]> files) {
    return new String(files.get(MONSTER), StandardCharsets.UTF_8);
  }

  private void assertRejected(Map<String, byte[]> files, String rule) {
    assertThatThrownBy(() -> loader.load(files, true, List.of()))
        .isInstanceOfSatisfying(
            ContentInvalid.class,
            error -> {
              assertThat(error.findings()).extracting(ContentFinding::file).contains(MONSTER);
              if (rule != null) {
                assertThat(error.findings()).extracting(ContentFinding::rule).contains(rule);
              }
            });
  }

  @Test
  void theRegistryExportsTheDamageEffectWithItsParameters() {
    var export = ContentVocabulary.export();
    assertThat(export).contains("\"effect-damage\"");
    assertThat(export).contains("\"required\" : [ \"type\", \"roll\", \"damageType\" ]");
  }

  @Test
  void everyDamageEffectOfTheBundledMonstersPassesTheRegistry() throws Exception {
    assertThatCode(() -> loader.load(bundled(), true, List.of())).doesNotThrowAnyException();
  }

  @Test
  void aMisspeltEffectTypeIsStillAnUnknownName() throws Exception {
    var files = bundled();
    var json = text(files);
    var broken = json.replaceFirst("\"type\": \"damage\"", "\"type\": \"damge\"");
    assertThat(broken).isNotEqualTo(json);
    files.put(MONSTER, broken.getBytes(StandardCharsets.UTF_8));
    assertRejected(files, "CS-VOC-004");
  }

  @Test
  void aDamageEffectWithAParameterItDoesNotDeclareIsRejected() throws Exception {
    var files = bundled();
    var json = text(files);
    var broken =
        json.replaceFirst("\"type\": \"damage\",", "\"type\": \"damage\", \"extra\": true,");
    assertThat(broken).isNotEqualTo(json);
    files.put(MONSTER, broken.getBytes(StandardCharsets.UTF_8));
    assertRejected(files, null);
  }

  @Test
  void aDamageTypeOutsideTheRegisteredListIsRejected() throws Exception {
    var files = bundled();
    var json = text(files);
    var broken =
        json.replaceFirst(
            "(\"type\": \"damage\",\\s*\"roll\": \"[^\"]+\",\\s*\"damageType\": \")acid\"",
            "$1plasma\"");
    assertThat(broken).isNotEqualTo(json);
    files.put(MONSTER, broken.getBytes(StandardCharsets.UTF_8));
    assertRejected(files, null);
  }
}
