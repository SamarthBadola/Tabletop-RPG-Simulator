SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

ALTER TABLE campaign_action
    DROP CONSTRAINT campaign_action_kind_check,
    ADD CONSTRAINT campaign_action_kind_check CHECK (kind IN (
        'SETUP', 'SESSION_START', 'SESSION_PAUSE', 'SESSION_RESUME', 'SESSION_END',
        'CLOCK_ADVANCE', 'INVITE_REVOKE', 'SCENE_CREATE', 'SCENE_EDIT', 'SCENE_ACTIVATE',
        'SETTING_DECIDE', 'SETTING_RESET', 'SETTING_MODE', 'CHARACTER_ROLL', 'CHARACTER_CREATE',
        'CHARACTER_EDIT', 'CHARACTER_LEVEL_GRANT', 'CHARACTER_LEVEL_UP', 'PACK_UPGRADE',
        'ENCOUNTER_CREATE', 'SCENE_TEST', 'SCENE_SPELL', 'SCENE_REACTION', 'REST', 'PREPARE_SPELLS', 'RITUAL_CAST', 'TIMED_SPELL_CAST', 'AMMUNITION_RECOVERY'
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
        'TimedSpellCast', 'TimedSpellInterrupted', 'SpellMaterialConsumed', 'SceneSpellEvent', 'SceneSpellResolved', 'CounterspellAlert', 'AmmunitionRecovered', 'ItemChargesRestored', 'ItemIdentified'
    )) NOT VALID;

ALTER TABLE inventory_item
    DROP CONSTRAINT inventory_item_equipment_slot_check,
    ADD CONSTRAINT inventory_item_equipment_slot_check CHECK (equipment_slot IN (
        'ARMOR', 'MAIN_HAND', 'OFF_HAND', 'BOTH_HANDS', 'HEAD', 'NECK', 'CLOAK', 'ARMS',
        'HANDS', 'FEET', 'WAIST', 'RING_1', 'RING_2'
    )) NOT VALID;

ALTER TABLE inventory_item ADD COLUMN lit BOOLEAN NOT NULL DEFAULT FALSE;

-- An empty column preserves existing stacks. An unpacked stack can outlive its container.
-- squawk-ignore adding-foreign-key-constraint
ALTER TABLE inventory_item ADD COLUMN container_id UUID REFERENCES inventory_item (id) ON DELETE SET NULL;

ALTER TABLE inventory_item ADD CONSTRAINT inventory_item_container_location_check CHECK (
    container_id IS NULL OR (container_id <> id AND player_character_id IS NOT NULL AND equipment_slot IS NULL)
) NOT VALID;


-- Encounter equipment can be on the ground before a map exists.
-- squawk-ignore adding-foreign-key-constraint
ALTER TABLE inventory_item ADD COLUMN ground_encounter_id UUID REFERENCES encounter (id) ON DELETE CASCADE;

ALTER TABLE inventory_item
    DROP CONSTRAINT inventory_item_one_place,
    DROP CONSTRAINT inventory_item_ground_clean,
    ADD CONSTRAINT inventory_item_one_place CHECK (
        num_nonnulls(player_character_id, ground_scene_id, ground_encounter_id) = 1
    ) NOT VALID,
    ADD CONSTRAINT inventory_item_ground_clean CHECK (
        ground_scene_id IS NOT NULL OR ground_encounter_id IS NOT NULL
        OR (ground_x IS NULL AND ground_y IS NULL)
    ) NOT VALID,
    ADD CONSTRAINT inventory_item_encounter_ground_unheld CHECK (
        ground_encounter_id IS NULL OR (equipment_slot IS NULL AND NOT lit)
    ) NOT VALID;

-- The index covers a new, initially empty column.
-- squawk-ignore require-concurrent-index-creation
CREATE INDEX inventory_item_encounter_ground_idx ON inventory_item (ground_encounter_id)
    WHERE ground_encounter_id IS NOT NULL;


-- Only the DM may record exceptions to the ordinary worn-slot limits (RS-EQP-013).
ALTER TABLE inventory_item
    ADD COLUMN slot_override_note TEXT,
    ADD CONSTRAINT inventory_item_worn_override CHECK (
        slot_override_note IS NULL OR (
            equipment_slot IS NOT NULL AND equipment_slot NOT IN ('MAIN_HAND', 'OFF_HAND', 'BOTH_HANDS')
            AND char_length(btrim(slot_override_note)) BETWEEN 1 AND 200)
    ) NOT VALID;

ALTER TABLE inventory_item DROP CONSTRAINT inventory_item_player_character_id_equipment_slot_key;

-- Flyway runs this migration in a transaction, and ordinary inventory keeps its unique slots.
-- squawk-ignore require-concurrent-index-creation
CREATE UNIQUE INDEX inventory_item_ordinary_equipment_slot_idx
    ON inventory_item (player_character_id, equipment_slot)
    WHERE slot_override_note IS NULL AND equipment_slot IS NOT NULL;
