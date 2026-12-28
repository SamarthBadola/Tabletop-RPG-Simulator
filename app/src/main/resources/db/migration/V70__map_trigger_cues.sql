SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

CREATE TABLE map_trigger (
    campaign_id UUID NOT NULL REFERENCES campaign (id) ON DELETE CASCADE,
    map_id UUID NOT NULL,
    id UUID NOT NULL UNIQUE,
    name TEXT NOT NULL CHECK (char_length(name) BETWEEN 1 AND 40),
    note TEXT CHECK (char_length(note) <= 300),
    sound_id UUID,
    linked_encounter_id UUID REFERENCES encounter (id) ON DELETE SET NULL,
    PRIMARY KEY (map_id, id),
    FOREIGN KEY (campaign_id, map_id) REFERENCES battle_map (campaign_id, id) ON DELETE CASCADE,
    FOREIGN KEY (campaign_id, sound_id)
        REFERENCES campaign_sound (campaign_id, id) ON DELETE SET NULL (sound_id)
);

CREATE TABLE map_trigger_cell (
    map_id UUID NOT NULL,
    column_number BIGINT NOT NULL CHECK (column_number BETWEEN 0 AND 199),
    row_number BIGINT NOT NULL CHECK (row_number BETWEEN 0 AND 199),
    trigger_id UUID NOT NULL,
    PRIMARY KEY (map_id, column_number, row_number),
    FOREIGN KEY (map_id, trigger_id) REFERENCES map_trigger (map_id, id) ON DELETE CASCADE
);

CREATE TABLE map_trigger_use (
    encounter_id UUID NOT NULL REFERENCES encounter (id) ON DELETE CASCADE,
    trigger_id UUID NOT NULL REFERENCES map_trigger (id) ON DELETE CASCADE,
    PRIMARY KEY (encounter_id, trigger_id)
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
        'PORTRAIT_REMOVE', 'REST_OPEN', 'REST_PLAN', 'REST_CANCEL', 'REST_DECIDE', 'JOURNAL_CREATE', 'JOURNAL_EDIT', 'JOURNAL_CANDIDATE_DECIDE', 'SOUND_UPLOAD', 'SOUND_REMOVE', 'SCENE_IMAGE_SET', 'HANDOUT_UPLOAD', 'CHECKPOINT_SAVE', 'CHECKPOINT_RESTORE', 'PACK_LIFECYCLE', 'MAP_TRIGGER_ADD', 'MAP_TRIGGER_REMOVE', 'REMINDER_CREATE', 'REMINDER_DECIDE'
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
        'MonsterImageSet', 'MonsterImageRemoved', 'HazardPlaced', 'SceneLightOverrideChanged', 'AfflictionEnded', 'SceneEnvironmentEvent', 'SceneEnvironmentResolved', 'JournalEntryCreated', 'JournalEntryEdited', 'ReminderCreated', 'ReminderDecided', 'JournalCandidateDecided', 'SoundUploaded', 'SoundRemoved', 'SceneImageSet', 'HandoutUploaded', 'CheckpointSaved', 'CheckpointRestored', 'ContentPackChanged', 'MapTriggerAdded', 'MapTriggerRemoved'
    )) NOT VALID;
