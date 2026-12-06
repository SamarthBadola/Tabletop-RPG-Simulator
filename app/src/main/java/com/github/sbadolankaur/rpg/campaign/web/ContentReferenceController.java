package com.github.sbadolankaur.rpg.campaign.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.campaign.application.CampaignView.Role;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.content.ContentKind;
import com.github.sbadolankaur.rpg.content.ContentViews;
import com.github.sbadolankaur.rpg.engine.content.Definition;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import com.github.sbadolankaur.rpg.identity.application.AccountDirectory;
import java.math.BigDecimal;
import java.math.MathContext;
import java.security.Principal;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@RequestMapping("/campaigns/{campaignId}/content/{type}")
class ContentReferenceController {
  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final AccountDirectory accounts;
  private final ContentViews visibility;

  ContentReferenceController(
      Campaigns campaigns,
      CampaignCommands commands,
      AccountDirectory accounts,
      ContentViews visibility) {
    this.campaigns = campaigns;
    this.commands = commands;
    this.accounts = accounts;
    this.visibility = visibility;
  }

  @GetMapping
  String list(
      @PathVariable UUID campaignId,
      @PathVariable String type,
      Principal principal,
      Model model,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "") String source,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "25") int size,
      @RequestParam(required = false) Integer level,
      @RequestParam(required = false) String school,
      @RequestParam(required = false) String crMin,
      @RequestParam(required = false) String crMax,
      @RequestParam(required = false) String category) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    ContentKind kind = kind(type);
    boolean dm = campaigns.requireMember(campaignId, actor).role() == Role.DM;
    checkAudience(kind, dm);
    if (q.length() > 100 || source.length() > 100 || page < 1 || size < 1 || size > 100) {
      String field =
          q.length() > 100 ? "q" : source.length() > 100 ? "source" : page < 1 ? "page" : "size";
      throw new CampaignException(new FieldError(field, "OUT_OF_RANGE"));
    }
    if (level != null && (level < 0 || level > 9)) {
      throw new CampaignException(new FieldError("level", "OUT_OF_RANGE"));
    }
    BigDecimal lowestCr = range(crMin, "crMin");
    BigDecimal highestCr = range(crMax, "crMax");
    if (lowestCr != null && highestCr != null && lowestCr.compareTo(highestCr) > 0) {
      throw new CampaignException(new FieldError("crMax", "OUT_OF_RANGE"));
    }
    String search = q.toLowerCase(Locale.ROOT);
    var matches =
        campaigns.contentFor(campaignId, actor).index().values().stream()
            .filter(entry -> entry.kind().equals(kind.id()) && visible(kind, entry, dm))
            .filter(entry -> entry.name().toLowerCase(Locale.ROOT).contains(search))
            .filter(entry -> source.isEmpty() || entry.packKey().equals(source))
            .filter(
                entry ->
                    kind != ContentKind.SPELL
                        || ((level == null
                                || level.longValue() == new SpellDefinition(entry).level())
                            && (school == null || school.equals(entry.fields().get("school")))))
            .filter(entry -> kind != ContentKind.MONSTER || withinCr(entry, lowestCr, highestCr))
            .filter(
                entry ->
                    kind != ContentKind.ITEM
                        || category == null
                        || category.equals(entry.fields().get("category")))
            .sorted(Comparator.comparing(Definition::name).thenComparing(Definition::key))
            .toList();
    model.addAttribute(
        "rows",
        matches.stream()
            .skip((long) (page - 1) * size)
            .limit(size)
            .map(entry -> reference(entry, dm))
            .toList());
    model.addAttribute("total", matches.size());
    model.addAttribute("page", page);
    model.addAttribute("size", size);
    model.addAttribute("query", q);
    model.addAttribute("source", source);
    model.addAttribute("level", level);
    model.addAttribute("school", school);
    model.addAttribute("crMin", crMin);
    model.addAttribute("crMax", crMax);
    model.addAttribute("category", category);
    model.addAttribute("type", type);
    model.addAttribute("campaignId", campaignId);
    return "content-reference";
  }

  @GetMapping("/{contentKey}")
  String detail(
      @PathVariable UUID campaignId,
      @PathVariable String type,
      @PathVariable String contentKey,
      Principal principal,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    ContentKind kind = kind(type);
    boolean dm = campaigns.requireMember(campaignId, actor).role() == Role.DM;
    checkAudience(kind, dm);
    Definition entry =
        campaigns.contentFor(campaignId, actor).find(kind.id(), contentKey).orElse(null);
    if (entry == null || !visible(kind, entry, dm)) {
      throw new CampaignException(Code.NOT_FOUND);
    }
    model.addAttribute("campaignId", campaignId);
    model.addAttribute("type", type);
    model.addAttribute("referenceDetail", true);
    if (dm && kind == ContentKind.MONSTER) {
      model.addAttribute("monsters", List.of(entry));
      model.addAttribute("actionId", commands.newActionId());
      model.addAttribute("expectedVersion", commands.readClock(campaignId, actor).version());
      return "demo-monster-reference";
    }
    if (dm && kind == ContentKind.ITEM) {
      model.addAttribute("items", List.of(entry));
      return "demo-item-reference";
    }
    model.addAttribute("entry", reference(entry, dm));
    return "content-reference";
  }

  private static ContentKind kind(String type) {
    return Arrays.stream(ContentKind.values())
        .filter(kind -> kind.folder().equals(type))
        .findFirst()
        .orElseThrow(() -> new CampaignException(Code.NOT_FOUND));
  }

  private static void checkAudience(ContentKind kind, boolean dm) {
    if (!dm
        && switch (kind) {
          case ITEM, MONSTER, AFFLICTION, POISON, AFFLICTION_TABLE, RESOURCE, RULE_TABLE -> true;
          default -> false;
        }) {
      throw new CampaignException(Code.NOT_FOUND);
    }
  }

  private static boolean visible(ContentKind kind, Definition entry, boolean dm) {
    return dm || kind != ContentKind.HAZARD || "visible".equals(entry.fields().get("visibility"));
  }

  private Reference reference(Definition entry, boolean dm) {
    var fields = dm ? entry.fields() : visibility.forPlayer(entry, false);
    String text = fields.get("text") instanceof String description ? description : "";
    String summary = text.lines().filter(line -> !line.isBlank()).findFirst().orElse("");
    if (summary.length() > 120) {
      summary = summary.substring(0, 117) + "â€¦";
    }
    String source =
        "srd-5.1".equals(entry.packKey()) ? "System Reference Document 5.1" : entry.packKey();
    return new Reference(entry.key(), entry.name(), source, summary, text, fields);
  }

  private static boolean withinCr(Definition entry, BigDecimal low, BigDecimal high) {
    if (low == null && high == null) return true;
    var challenge = (Map<?, ?>) entry.fields().get("challenge");
    BigDecimal cr = ratio(String.valueOf(challenge.get("cr")));
    return (low == null || cr.compareTo(low) >= 0) && (high == null || cr.compareTo(high) <= 0);
  }

  private static BigDecimal range(String input, String field) {
    if (input == null || input.isEmpty()) return null;
    if (!input.matches("[0-9]{1,2}([./][0-9]{1,4})?")) {
      throw new CampaignException(new FieldError(field, "INCORRECT"));
    }
    try {
      return ratio(input);
    } catch (ArithmeticException invalid) {
      throw new CampaignException(new FieldError(field, "INCORRECT"));
    }
  }

  private static BigDecimal ratio(String input) {
    String[] parts = input.split("/");
    BigDecimal value = new BigDecimal(parts[0]);
    return parts.length == 1
        ? value
        : value.divide(new BigDecimal(parts[1]), MathContext.DECIMAL128);
  }

  record Reference(
      String key,
      String name,
      String source,
      String summary,
      String text,
      Map<String, Object> fields) {}
}
