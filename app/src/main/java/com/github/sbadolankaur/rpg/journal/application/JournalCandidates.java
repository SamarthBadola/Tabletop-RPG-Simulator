package com.github.sbadolankaur.rpg.journal.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Audience;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Change;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Kind;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Reply;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.journal.application.JournalCandidate.Review;
import com.github.sbadolankaur.rpg.journal.persistence.JournalCandidateStore;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class JournalCandidates {
  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final JournalCandidateStore candidates;
  private final Journal journal;

  JournalCandidates(
      Campaigns campaigns,
      CampaignCommands commands,
      JournalCandidateStore candidates,
      Journal journal) {
    this.campaigns = campaigns;
    this.commands = commands;
    this.candidates = candidates;
    this.journal = journal;
  }

  @Transactional(readOnly = true)
  public List<JournalCandidate> pending(UUID campaign, UUID dm) {
    campaigns.requireDm(campaign, dm);
    return candidates.pending(campaign);
  }

  public Reply decide(UUID campaign, UUID dm, Envelope envelope, UUID id, Review review) {
    return commands.run(
        campaign,
        dm,
        envelope,
        Kind.JOURNAL_CANDIDATE_DECIDE,
        new CandidateDecision(id, review),
        clock -> {
          long sequence = id.getLeastSignificantBits();
          if (id.getMostSignificantBits() != 0 || sequence < 1)
            throw new CampaignException(CampaignException.Code.NOT_FOUND);
          var candidate =
              candidates
                  .find(campaign, sequence)
                  .orElseThrow(() -> new CampaignException(CampaignException.Code.NOT_FOUND));
          if (candidates.resolved(campaign, sequence))
            throw CampaignException.ruleRefusal(
                new CampaignException.FieldError("candidateId", "INCORRECT"));

          UUID entry =
              review
                  .entryFor(candidate)
                  .map(
                      draft -> {
                        journal.requirePlayers(campaign, draft.audience());
                        return journal.publish(campaign, draft, candidate.gameTime());
                      })
                  .orElse(null);
          candidates.resolve(campaign, sequence, review.decision(), entry);

          var result = new LinkedHashMap<String, Object>();
          result.put("candidateId", id);
          result.put("decision", review.decision().name());
          if (entry != null) result.put("entryId", entry);
          return Change.at(clock, "JournalCandidateDecided", Audience.DM, result, result);
        });
  }

  private record CandidateDecision(UUID candidateId, Review review) {}
}
