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

/** The `condition` effect type that a poison uses to apply the poisoned condition. */
class ConditionEffectVocabularyTest {
  private static final String MONSTER = "monsters/ankheg.json";
  private static final String DAMAGE_EFFECT =
      "\\{\\s*\"type\": \"damage\",\\s*\"roll\": \"[^\"]+\",\\s*\"damageType\": \"[a-z]+\"\\s*\\}";
  private final PackLoader loader = new PackLoader();

  private static Map<String, byte[]> withEffect(String replacement) throws Exception {
    var files = new HashMap<>(PackInput.readFolder(Path.of("src/main/resources/content/srd-5.1")));
    var json = new String(files.get(MONSTER), StandardCharsets.UTF_8);
    var changed = json.replaceFirst(DAMAGE_EFFECT, replacement);
    assertThat(changed).isNotEqualTo(json);
    files.put(MONSTER, changed.getBytes(StandardCharsets.UTF_8));
    return files;
  }

  private void assertRejected(String replacement) throws Exception {
    var files = withEffect(replacement);
    assertThatThrownBy(() -> loader.load(files, true, List.of()))
        .isInstanceOfSatisfying(
            ContentInvalid.class,
            error ->
                assertThat(error.findings()).extracting(ContentFinding::file).contains(MONSTER));
  }

  @Test
  void theRegistryExportsTheConditionEffectWithItsParameters() {
    var export = ContentVocabulary.export();
    assertThat(export).contains("\"effect-condition\"");
    assertThat(export).contains("\"required\" : [ \"type\", \"condition\" ]");
  }

  @Test
  void aConditionEffectNamingAConditionPassesTheRegistry() throws Exception {
    var files = withEffect("{\"type\":\"condition\",\"condition\":\"srd-5.1:poisoned\"}");
    assertThatCode(() -> loader.load(files, true, List.of())).doesNotThrowAnyException();
  }

  @Test
  void aConditionEffectNeedsANonEmptyConditionAndNothingElse() throws Exception {
    assertRejected("{\"type\":\"condition\"}");
    assertRejected("{\"type\":\"condition\",\"condition\":\"\"}");
    assertRejected("{\"type\":\"condition\",\"condition\":\"srd-5.1:poisoned\",\"extra\":1}");
  }
}
