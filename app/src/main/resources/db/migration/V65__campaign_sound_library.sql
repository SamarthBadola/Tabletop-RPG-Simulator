SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

ALTER TABLE asset
    DROP CONSTRAINT asset_kind_check,
    DROP CONSTRAINT asset_media_type_check,
    DROP CONSTRAINT asset_width_px_check,
    DROP CONSTRAINT asset_height_px_check,
    DROP CONSTRAINT asset_size,
    ADD CONSTRAINT asset_format CHECK (
        (kind = 'AUDIO' AND media_type IN ('audio/mpeg', 'audio/ogg')
            AND width_px = 0 AND height_px = 0 AND size_bytes BETWEEN 1 AND 26214400)
        OR
        (kind IN ('MONSTER', 'PORTRAIT', 'MAP', 'SCENE', 'HANDOUT')
            AND media_type IN ('image/png', 'image/jpeg', 'image/webp')
            AND width_px BETWEEN 1 AND 8192 AND height_px BETWEEN 1 AND 8192
            AND size_bytes >= 1
            AND ((kind = 'MAP' AND size_bytes <= 20971520)
                OR (kind <> 'MAP' AND size_bytes <= 5242880)))
    ) NOT VALID;

CREATE TABLE campaign_sound (
    campaign_id UUID NOT NULL REFERENCES campaign (id) ON DELETE CASCADE,
    id UUID NOT NULL,
    name TEXT NOT NULL CHECK (char_length(name) BETWEEN 1 AND 80),
    kind TEXT NOT NULL CHECK (kind IN ('music', 'effect')),
    plays_on TEXT CHECK (plays_on IN ('hit', 'heal', 'miss')),
    duration_millis BIGINT NOT NULL CHECK (duration_millis >= 0),
    content_hash TEXT NOT NULL,
    PRIMARY KEY (campaign_id, id),
    UNIQUE (campaign_id, plays_on),
    FOREIGN KEY (campaign_id, content_hash) REFERENCES asset (campaign_id, content_hash),
    CHECK ((kind = 'effect') = (plays_on IS NOT NULL))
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
        'PORTRAIT_REMOVE', 'REST_OPEN', 'REST_PLAN', 'REST_CANCEL', 'REST_DECIDE', 'JOURNAL_CREATE', 'JOURNAL_EDIT', 'JOURNAL_CANDIDATE_DECIDE', 'SOUND_UPLOAD', 'SOUND_REMOVE', 'REMINDER_CREATE', 'REMINDER_DECIDE'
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
        'MonsterImageSet', 'MonsterImageRemoved', 'HazardPlaced', 'SceneLightOverrideChanged', 'AfflictionEnded', 'SceneEnvironmentEvent', 'SceneEnvironmentResolved', 'JournalEntryCreated', 'JournalEntryEdited', 'ReminderCreated', 'ReminderDecided', 'JournalCandidateDecided', 'SoundUploaded', 'SoundRemoved'
    )) NOT VALID;
