package com.github.sbadolankaur.rpg.campaign.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Audience;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Change;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Kind;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Reply;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.campaign.persistence.CheckpointStore;
import com.github.sbadolankaur.rpg.campaign.persistence.CheckpointStore.Summary;
import com.github.sbadolankaur.rpg.platform.live.EncounterNotifier;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class Checkpoints {
  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final CheckpointStore store;
  private final EncounterNotifier notifier;

  Checkpoints(
      Campaigns campaigns,
      CampaignCommands commands,
      CheckpointStore store,
      EncounterNotifier notifier) {
    this.campaigns = campaigns;
    this.commands = commands;
    this.store = store;
    this.notifier = notifier;
  }

  public Page list(UUID campaign, UUID actor) {
    var view = campaigns.requireDm(campaign, actor);
    return new Page(view, commands.readClock(campaign, actor).version(), store.list(campaign));
  }

  public Reply save(UUID campaign, UUID actor, Envelope envelope, Manual request) {
    return commands.run(
        campaign,
        actor,
        envelope,
        Kind.CHECKPOINT_SAVE,
        request,
        clock -> {
          int slot =
              request.slot() == null
                  ? store.freeSlot(campaign).orElseThrow(() -> invalid("slot", "REQUIRED"))
                  : request.slot();
          UUID occupying = store.occupying(campaign, slot).orElse(null);
          if (occupying != null && request.replaceCheckpointId() == null)
            throw invalid("replaceCheckpointId", "REQUIRED");
          if (!java.util.Objects.equals(request.replaceCheckpointId(), occupying))
            throw invalid("replaceCheckpointId", "INCORRECT");
          if (occupying != null) store.delete(campaign, occupying);
          UUID id = store.save(campaign, request.label(), "manual", slot, clock.gameSeconds());
          var data = Map.of("checkpointId", id, "slot", slot);
          return Change.at(clock, "CheckpointSaved", Audience.DM, data, data);
        });
  }

  public Reply restore(UUID campaign, UUID actor, Envelope envelope, UUID id, String confirmName) {
    return commands.run(
        campaign,
        actor,
        envelope,
        Kind.CHECKPOINT_RESTORE,
        new Restoration(id, confirmName),
        clock -> {
          var current = campaigns.requireDm(campaign, actor);
          if (confirmName == null || confirmName.isBlank())
            throw invalid("confirmName", "REQUIRED");
          if (!current.name().equals(confirmName)) throw invalid("confirmName", "INCORRECT");
          String snapshot =
              store.snapshot(campaign, id).orElseThrow(() -> new CampaignException(Code.NOT_FOUND));
          UUID before = store.save(campaign, null, "before-restore", null, clock.gameSeconds());
          long restoredSeconds = store.restore(campaign, snapshot);
          notifier.changed(EncounterNotifier.Scope.CAMPAIGN, campaign, "ALL", null);
          var data = Map.of("checkpointId", id, "beforeRestoreId", before);
          return new Change(restoredSeconds, "CheckpointRestored", Audience.DM, data, data);
        });
  }

  private static CampaignException invalid(String field, String code) {
    return new CampaignException(new FieldError(field, code));
  }

  public record Page(CampaignView campaign, long version, List<Summary> checkpoints) {}

  public record Manual(String label, Integer slot, UUID replaceCheckpointId) {
    public Manual {
      if (label != null) {
        label = label.strip();
        if (label.isEmpty() || label.codePointCount(0, label.length()) > 80)
          throw invalid("label", "OUT_OF_RANGE");
      }
      if (slot != null && (slot < 1 || slot > 10)) throw invalid("slot", "OUT_OF_RANGE");
      if (replaceCheckpointId != null && slot == null) throw invalid("slot", "REQUIRED");
    }
  }

  private record Restoration(UUID checkpointId, String confirmName) {}
}
