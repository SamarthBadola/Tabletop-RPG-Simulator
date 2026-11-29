SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

ALTER TABLE campaign_action
    DROP CONSTRAINT campaign_action_kind_check,
    ADD CONSTRAINT campaign_action_kind_check CHECK (kind IN (
        'SETUP', 'SESSION_START', 'SESSION_PAUSE', 'SESSION_RESUME', 'SESSION_END',
        'CLOCK_ADVANCE', 'INVITE_REVOKE', 'SCENE_CREATE', 'SCENE_EDIT', 'SCENE_ACTIVATE',
        'SETTING_DECIDE', 'SETTING_RESET', 'SETTING_MODE', 'CHARACTER_ROLL', 'CHARACTER_CREATE',
        'CHARACTER_EDIT', 'CHARACTER_LEVEL_GRANT', 'CHARACTER_LEVEL_UP', 'PACK_UPGRADE',
        'ENCOUNTER_CREATE', 'SCENE_TEST', 'SCENE_SPELL', 'SCENE_REACTION', 'REST', 'PREPARE_SPELLS', 'RITUAL_CAST', 'TIMED_SPELL_CAST', 'AMMUNITION_RECOVERY',
        'MONSTER_IMAGE_SET', 'MONSTER_IMAGE_REMOVE'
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
        'MonsterImageSet', 'MonsterImageRemoved'
    )) NOT VALID;

-- Images are stored by the hash of their re-encoded bytes, once for each campaign (SEC-013).
CREATE TABLE asset (
    campaign_id UUID NOT NULL REFERENCES campaign (id) ON DELETE CASCADE,
    content_hash TEXT NOT NULL CHECK (content_hash ~ '^[0-9a-f]{64}$'),
    kind TEXT NOT NULL CHECK (kind IN ('MONSTER', 'MAP')),
    media_type TEXT NOT NULL CHECK (media_type IN ('image/png', 'image/jpeg', 'image/webp')),
    size_bytes BIGINT NOT NULL,
    width_px INTEGER NOT NULL CHECK (width_px BETWEEN 1 AND 8192),
    height_px INTEGER NOT NULL CHECK (height_px BETWEEN 1 AND 8192),
    created_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (campaign_id, content_hash),
    CONSTRAINT asset_size CHECK (size_bytes > 0 AND (
        (kind = 'MONSTER' AND size_bytes <= 5242880) OR (kind = 'MAP' AND size_bytes <= 20971520)))
);

-- One image serves every copy of a monster, mapped by its content key.
CREATE TABLE monster_image (
    campaign_id UUID NOT NULL,
    monster_key TEXT NOT NULL CHECK (char_length(monster_key) BETWEEN 3 AND 105),
    content_hash TEXT NOT NULL,
    PRIMARY KEY (campaign_id, monster_key),
    FOREIGN KEY (campaign_id, content_hash) REFERENCES asset (campaign_id, content_hash) ON DELETE CASCADE
);
CREATE INDEX monster_image_asset_idx ON monster_image (campaign_id, content_hash);
