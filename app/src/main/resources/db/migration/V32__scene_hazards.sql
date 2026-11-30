SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

CREATE TABLE hazard_instance (
    id UUID PRIMARY KEY,
    scene_id UUID NOT NULL REFERENCES scene (id) ON DELETE CASCADE,
    definition_key TEXT NOT NULL CHECK (char_length(definition_key) BETWEEN 3 AND 105),
    state TEXT NOT NULL CHECK (state IN ('HIDDEN', 'DETECTED', 'DISABLED', 'TRIGGERED', 'SPENT'))
);
CREATE INDEX hazard_instance_scene_idx ON hazard_instance (scene_id, id);

ALTER TABLE campaign_action
    DROP CONSTRAINT campaign_action_kind_check,
    ADD CONSTRAINT campaign_action_kind_check CHECK (kind IN (
        'SETUP', 'SESSION_START', 'SESSION_PAUSE', 'SESSION_RESUME', 'SESSION_END',
        'CLOCK_ADVANCE', 'INVITE_REVOKE', 'SCENE_CREATE', 'SCENE_EDIT', 'SCENE_ACTIVATE',
        'SETTING_DECIDE', 'SETTING_RESET', 'SETTING_MODE', 'CHARACTER_ROLL', 'CHARACTER_CREATE',
        'CHARACTER_EDIT', 'CHARACTER_LEVEL_GRANT', 'CHARACTER_LEVEL_UP', 'PACK_UPGRADE',
        'ENCOUNTER_CREATE', 'SCENE_TEST', 'SCENE_SPELL', 'SCENE_REACTION', 'REST', 'PREPARE_SPELLS', 'RITUAL_CAST', 'TIMED_SPELL_CAST', 'AMMUNITION_RECOVERY',
        'MONSTER_IMAGE_SET', 'MONSTER_IMAGE_REMOVE', 'SCENE_HAZARD_PLACE'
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
        'MonsterImageSet', 'MonsterImageRemoved', 'HazardPlaced'
    )) NOT VALID;
