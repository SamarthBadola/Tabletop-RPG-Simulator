SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

CREATE TABLE content_pack_archive (
    pack_id UUID PRIMARY KEY REFERENCES content_pack (id) ON DELETE CASCADE,
    bytes BYTEA NOT NULL CHECK (octet_length(bytes) BETWEEN 1 AND 104857600)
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
        'PORTRAIT_REMOVE', 'REST_OPEN', 'REST_PLAN', 'REST_CANCEL', 'REST_DECIDE', 'JOURNAL_CREATE', 'JOURNAL_EDIT', 'JOURNAL_CANDIDATE_DECIDE', 'SOUND_UPLOAD', 'SOUND_REMOVE', 'SCENE_IMAGE_SET', 'HANDOUT_UPLOAD', 'CHECKPOINT_SAVE', 'CHECKPOINT_RESTORE', 'PACK_LIFECYCLE', 'REMINDER_CREATE', 'REMINDER_DECIDE'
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
        'MonsterImageSet', 'MonsterImageRemoved', 'HazardPlaced', 'SceneLightOverrideChanged', 'AfflictionEnded', 'SceneEnvironmentEvent', 'SceneEnvironmentResolved', 'JournalEntryCreated', 'JournalEntryEdited', 'ReminderCreated', 'ReminderDecided', 'JournalCandidateDecided', 'SoundUploaded', 'SoundRemoved', 'SceneImageSet', 'HandoutUploaded', 'CheckpointSaved', 'CheckpointRestored', 'ContentPackChanged'
    )) NOT VALID;
