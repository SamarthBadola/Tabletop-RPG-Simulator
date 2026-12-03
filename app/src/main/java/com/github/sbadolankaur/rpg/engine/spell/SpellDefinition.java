package com.github.sbadolankaur.rpg.engine.spell;

import com.github.sbadolankaur.rpg.engine.content.ContentSet;
import com.github.sbadolankaur.rpg.engine.content.Definition;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

public record SpellDefinition(Definition definition) {
  public static Optional<SpellDefinition> find(ContentSet content, String key) {
    if (key == null || key.isBlank()) return Optional.empty();
    return content.find("spell", key).map(SpellDefinition::new);
  }

  public String key() {
    return definition.key();
  }

  public String name() {
    return definition.name();
  }

  public int level() {
    return number(definition.fields(), "level");
  }

  public int tier() {
    return number(definition.fields(), "tier");
  }

  public boolean ritual() {
    return Boolean.TRUE.equals(definition.fields().get("ritual"));
  }

  public List<String> classes() {
    if (!(definition.fields().get("classes") instanceof List<?> keys)) return List.of();
    return keys.stream().map(String.class::cast).toList();
  }

  public String castingKind() {
    return text(section("castingTime"), "kind");
  }

  public long castingSeconds() {
    return switch (castingKind()) {
      case "minutes" -> number(section("castingTime"), "amount") * 60L;
      case "hours" -> number(section("castingTime"), "amount") * 3_600L;
      default -> 6L;
    };
  }

  public boolean concentration() {
    return Boolean.TRUE.equals(section("duration").get("concentration"));
  }

  public boolean verbal() {
    return Boolean.TRUE.equals(section("components").get("verbal"));
  }

  public int rangeFeet() {
    var range = section("range");
    return switch (text(range, "kind")) {
      case "touch" -> 5;
      case "ranged" -> number(range, "feet");
      case "self" -> 0;
      default -> Integer.MAX_VALUE;
    };
  }

  public int maximumTargets(int slot) {
    var targeting = section("targeting");
    if (targeting.isEmpty()) return 30;
    return Math.min(
        30,
        number(targeting, "max") + Math.max(0, slot - level()) * number(targeting, "extraPerSlot"));
  }

  public enum ZoneAnchor {
    NONE,
    ITEM_REQUIRED,
    POINT_OR_ITEM
  }

  public ZoneAnchor zoneAnchor() {
    String anchor = text(definition.fields(), "zoneAnchor");
    return anchor.isEmpty() ? ZoneAnchor.NONE : ZoneAnchor.valueOf(anchor);
  }

  public boolean area() {
    return !section("area").isEmpty();
  }

  public SpellBook.Entry entry() {
    return new SpellBook.Entry(key(), level());
  }

  public Map<?, ?> section(String key) {
    return object(definition.fields().get(key));
  }

  public static Optional<ClassProfile> profile(ContentSet content, String key) {
    return content
        .find("class", key)
        .map(value -> object(value.fields().get("spellcasting")))
        .filter(value -> value.get("ability") instanceof String)
        .map(
            value ->
                new ClassProfile(
                    Ability.valueOf(text(value, "ability").toUpperCase(Locale.ROOT)),
                    "half".equals(text(value, "progression")),
                    "prepared".equals(text(value, "preparation")),
                    Boolean.TRUE.equals(value.get("ritualCasting"))));
  }

  public static Map<?, ?> object(Object value) {
    return value instanceof Map<?, ?> fields ? fields : Map.of();
  }

  public static String text(Map<?, ?> fields, String key) {
    return fields.get(key) instanceof String text ? text : "";
  }

  public static int number(Map<?, ?> fields, String key) {
    return fields.get(key) instanceof Number number ? Math.toIntExact(number.longValue()) : 0;
  }

  public record ClassProfile(
      Ability ability, boolean halfCaster, boolean prepared, boolean ritual) {}
}
