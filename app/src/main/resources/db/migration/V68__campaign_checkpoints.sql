SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

ALTER TABLE game_clock ADD COLUMN restore_version_floor BIGINT NOT NULL DEFAULT 0;

CREATE TABLE campaign_checkpoint (
    campaign_id UUID NOT NULL REFERENCES campaign (id) ON DELETE CASCADE,
    id UUID NOT NULL,
    label TEXT CHECK (char_length(label) BETWEEN 1 AND 80),
    reason TEXT NOT NULL CHECK (reason IN ('before-encounter', 'session-end', 'before-restore', 'manual')),
    slot BIGINT CHECK (slot BETWEEN 1 AND 10),
    game_seconds BIGINT NOT NULL CHECK (game_seconds >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    snapshot JSONB NOT NULL CHECK (jsonb_typeof(snapshot) = 'object'),
    PRIMARY KEY (campaign_id, id),
    UNIQUE (campaign_id, slot),
    CHECK ((reason = 'manual') = (slot IS NOT NULL))
);

CREATE INDEX campaign_checkpoint_automatic_idx
    ON campaign_checkpoint (campaign_id, created_at DESC, id DESC) WHERE slot IS NULL;

CREATE TABLE campaign_checkpoint_pack (
    campaign_id UUID NOT NULL,
    checkpoint_id UUID NOT NULL,
    pack_id UUID NOT NULL REFERENCES content_pack (id) ON DELETE RESTRICT,
    PRIMARY KEY (campaign_id, checkpoint_id, pack_id),
    FOREIGN KEY (campaign_id, checkpoint_id) REFERENCES campaign_checkpoint (campaign_id, id) ON DELETE CASCADE
);

ALTER TABLE campaign_action
    DROP CONSTRAINT campaign_action_kind_check,
    ADD CONSTRAINT campaign_action_kind_check CHECK (kind IN (
        'SETUP', 'SESSION_START', 'SESSION_PAUSE', 'SESSION_RESUME', 'SESSION_END',
        'CLOCK_ADVANCE', 'INVITE_REVOKE', 'SCENE_CREATE', 'SCENE_EDIT', 'SCENE_ACTIVATE',
        'SETTING_DECIDE', 'SETTING_RESET', 'SETTING_MODE', 'CHARACTER_ROLL', 'CHARACTER_CREATE',
        'CHARACTER_EDIT', 'CHARACTER_LEVEL_GRANT', 'CHARACTER_LEVEL_UP', 'PACK_UPGRADE',
        'ENCOUNTER_CREATE', 'SCENE_TEST', 'SCENE_SPELL', 'SCENE_REACTION', 'REST', 'PREPARE_SPELLS',
        'RITUAL_CAST', 'TIMED_SPELL_CAST', 'AMMUNITION_RECOVERY',
        'MONSTER_IMAGE_SET', 'MONSTER_IMAGE_REMOVE', 'SCENE_HAZARD_PLACE', 'SCENE_LIGHT_OVERRIDE',
        'SCENE_ENVIRONMENT', 'MAP_CREATE', 'MAP_SQUARES', 'SCENE_TRAP_END', 'PORTRAIT_SET',
        'PORTRAIT_REMOVE', 'REST_OPEN', 'REST_PLAN', 'REST_CANCEL', 'REST_DECIDE', 'JOURNAL_CREATE', 'JOURNAL_EDIT', 'JOURNAL_CANDIDATE_DECIDE', 'SOUND_UPLOAD', 'SOUND_REMOVE', 'SCENE_IMAGE_SET', 'HANDOUT_UPLOAD', 'CHECKPOINT_SAVE', 'CHECKPOINT_RESTORE', 'REMINDER_CREATE', 'REMINDER_DECIDE'
    )) NOT VALID;

ALTER TABLE campaign_event
    DROP CONSTRAINT campaign_event_type_check,
    ADD CONSTRAINT campaign_event_type_check CHECK (type IN (
        'SessionStarted', 'SessionPaused', 'SessionResumed', 'SessionEnded', 'ClockAdvanced',
        'InviteRevoked', 'SceneCreated', 'SceneEdited', 'SceneActivated', 'SettingDecided',
        'SettingModeChanged', 'AbilityScoresRolled', 'CharacterCreated', 'CharacterEdited',
        'CharacterLevelGranted', 'CharacterLeveledUp', 'ContentPackUpgraded',
        'SceneTestResolved', 'ReactionOpened', 'ActionCancelled',
        'RestStarted', 'RestInterrupted', 'RestCompleted', 'long_rest_no_benefit',
        'StableRecovered', 'DawnReached', 'EffectExpired', 'ResourceRecharged',
        'HitDieSpent', 'HitDiceRecovered', 'SongOfRestRolled', 'SpellSlotsRecovered',
        'ExhaustionReduced', 'HpRegained', 'TemporaryHitPointsEnded',
        'SpellsPrepared', 'RitualCast', 'RitualInterrupted',
        'TimedSpellCast', 'TimedSpellInterrupted', 'SpellMaterialConsumed', 'SceneSpellEvent', 'SceneSpellResolved', 'CounterspellAlert', 'AmmunitionRecovered', 'ItemChargesRestored', 'ItemIdentified',
        'MonsterImageSet', 'MonsterImageRemoved', 'HazardPlaced', 'SceneLightOverrideChanged', 'AfflictionEnded', 'SceneEnvironmentEvent', 'SceneEnvironmentResolved', 'JournalEntryCreated', 'JournalEntryEdited', 'ReminderCreated', 'ReminderDecided', 'JournalCandidateDecided', 'SoundUploaded', 'SoundRemoved', 'SceneImageSet', 'HandoutUploaded', 'CheckpointSaved', 'CheckpointRestored'
    )) NOT VALID;
