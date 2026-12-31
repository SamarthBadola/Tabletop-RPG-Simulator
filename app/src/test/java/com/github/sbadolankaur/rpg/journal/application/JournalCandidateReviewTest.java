package com.github.sbadolankaur.rpg.journal.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.journal.application.JournalCandidate.Decision;
import com.github.sbadolankaur.rpg.journal.application.JournalCandidate.Origin;
import com.github.sbadolankaur.rpg.journal.application.JournalCandidate.Review;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JournalCandidateReviewTest {
  private final JournalCandidate source = new JournalCandidate(79, Origin.CreatureDied, 1234);
  private final JournalAudience dmOnly = JournalAudience.fromForm(null, List.of());

  @Test
  void keepDefaultsToPrivateAndPreservesTheSourceTime() {
    assertThat(new Review(Decision.KEEP, dmOnly).entryFor(source))
        .contains(
            new JournalEntry.Draft(
                JournalEntry.Kind.ENTRY,
                "Creature death",
                "A creature died during play.",
                1234L,
                dmOnly,
                null));
  }

  @Test
  void keepUsesExplicitNamedAudience() {
    var audience = JournalAudience.fromForm("named-players", List.of(new UUID(1, 2)));
    assertThat(new Review(Decision.KEEP, audience).entryFor(source))
        .contains(
            new JournalEntry.Draft(
                JournalEntry.Kind.ENTRY,
                "Creature death",
                "A creature died during play.",
                1234L,
                audience,
                null));
  }

  @Test
  void dismissCannotShareOrProduceAnEntry() {
    assertThat(new Review(Decision.DISMISS, dmOnly).entryFor(source)).isEmpty();
    var everyone = JournalAudience.fromForm("all-players", List.of());
    assertThatThrownBy(() -> new Review(Decision.DISMISS, everyone))
        .isInstanceOf(CampaignException.class);
  }

  @Test
  void candidateIdUsesItsOriginalLogSequence() {
    assertThat(source.id()).isEqualTo(new UUID(0, 79));
    assertThat(source.origin().title()).isEqualTo("Creature death");
  }

  @Test
  void decisionIsRequired() {
    assertThatThrownBy(() -> new Review(null, dmOnly)).isInstanceOf(CampaignException.class);
  }
}
