SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

CREATE TABLE journal_entry (
    id UUID PRIMARY KEY,
    campaign_id UUID NOT NULL REFERENCES campaign (id) ON DELETE CASCADE,
    seq BIGINT GENERATED ALWAYS AS IDENTITY UNIQUE,
    kind TEXT NOT NULL CHECK (kind IN ('ENTRY', 'QUEST')),
    title TEXT NOT NULL CHECK (char_length(title) BETWEEN 1 AND 120),
    body TEXT NOT NULL CHECK (char_length(body) <= 20000),
    game_time_seconds BIGINT NOT NULL CHECK (game_time_seconds >= 0),
    status TEXT CHECK (status IN ('OPEN', 'DONE')),
    audience TEXT NOT NULL CHECK (audience IN ('DM', 'ALL', 'PLAYERS')),
    player_ids UUID[] NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK ((kind = 'QUEST') = (status IS NOT NULL)),
    CHECK ((audience = 'PLAYERS') = (cardinality(player_ids) > 0))
);

CREATE INDEX journal_entry_page_idx ON journal_entry (campaign_id, game_time_seconds DESC, seq DESC);

CREATE TABLE story_reminder (
    id UUID PRIMARY KEY,
    campaign_id UUID NOT NULL REFERENCES campaign (id) ON DELETE CASCADE,
    scene_id UUID REFERENCES scene (id) ON DELETE CASCADE,
    trigger TEXT NOT NULL CHECK (trigger IN ('ARRIVAL', 'COMBAT_END', 'REST', 'TIME')),
    game_time_seconds BIGINT CHECK (game_time_seconds >= 0),
    note TEXT NOT NULL CHECK (char_length(note) BETWEEN 1 AND 2000),
    public_text TEXT NOT NULL CHECK (char_length(public_text) <= 2000),
    audience TEXT NOT NULL CHECK (audience IN ('DM', 'ALL', 'PLAYERS')),
    player_ids UUID[] NOT NULL,
    status TEXT NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'LATER', 'REVEALED', 'DISMISSED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_game_time BIGINT NOT NULL CHECK (created_game_time >= 0),
    created_log_sequence BIGINT NOT NULL DEFAULT nextval('campaign_log_sequence'),
    revealed_entry_id UUID REFERENCES journal_entry (id),
    CHECK ((trigger = 'TIME') = (game_time_seconds IS NOT NULL)),
    CHECK ((audience = 'PLAYERS') = (cardinality(player_ids) > 0)),
    CHECK ((status = 'REVEALED') = (revealed_entry_id IS NOT NULL))
);

CREATE INDEX story_reminder_due_idx
    ON story_reminder (campaign_id, game_time_seconds, created_at, id) WHERE status = 'OPEN';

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
        'PORTRAIT_REMOVE', 'REST_OPEN', 'REST_PLAN', 'REST_CANCEL', 'REST_DECIDE', 'JOURNAL_CREATE', 'JOURNAL_EDIT', 'REMINDER_CREATE', 'REMINDER_DECIDE'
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
        'MonsterImageSet', 'MonsterImageRemoved', 'HazardPlaced', 'SceneLightOverrideChanged', 'AfflictionEnded', 'SceneEnvironmentEvent', 'SceneEnvironmentResolved', 'JournalEntryCreated', 'JournalEntryEdited', 'ReminderCreated', 'ReminderDecided'
    )) NOT VALID;
