SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

ALTER TABLE asset
    DROP CONSTRAINT asset_kind_check,
    DROP CONSTRAINT asset_size,
    ADD CONSTRAINT asset_kind_check CHECK (kind IN ('MONSTER', 'MAP', 'PORTRAIT')) NOT VALID,
    ADD CONSTRAINT asset_size CHECK (size_bytes > 0 AND (
        (kind IN ('MONSTER', 'PORTRAIT') AND size_bytes <= 5242880) OR
        (kind = 'MAP' AND size_bytes <= 20971520))) NOT VALID;

ALTER TABLE player_character
    ADD COLUMN portrait_asset_id TEXT,
    ADD CONSTRAINT player_character_portrait_fk
        FOREIGN KEY (campaign_id, portrait_asset_id) REFERENCES asset (campaign_id, content_hash)
        ON DELETE SET NULL (portrait_asset_id) NOT VALID;

-- The new column is all null and the partial index starts empty.
-- squawk-ignore require-concurrent-index-creation
CREATE INDEX player_character_portrait_idx
    ON player_character (campaign_id, portrait_asset_id) WHERE portrait_asset_id IS NOT NULL;

ALTER TABLE app_user ADD COLUMN effects BOOLEAN NOT NULL DEFAULT TRUE;

ALTER TABLE campaign_action
    DROP CONSTRAINT campaign_action_kind_check,
    ADD CONSTRAINT campaign_action_kind_check CHECK (kind IN (
        'SETUP', 'SESSION_START', 'SESSION_PAUSE', 'SESSION_RESUME', 'SESSION_END',
        'CLOCK_ADVANCE', 'INVITE_REVOKE', 'SCENE_CREATE', 'SCENE_EDIT', 'SCENE_ACTIVATE',
        'SETTING_DECIDE', 'SETTING_RESET', 'SETTING_MODE', 'CHARACTER_ROLL', 'CHARACTER_CREATE',
        'CHARACTER_EDIT', 'CHARACTER_LEVEL_GRANT', 'CHARACTER_LEVEL_UP', 'PACK_UPGRADE',
        'ENCOUNTER_CREATE', 'SCENE_TEST', 'SCENE_SPELL', 'SCENE_REACTION', 'REST', 'PREPARE_SPELLS', 'RITUAL_CAST', 'TIMED_SPELL_CAST', 'AMMUNITION_RECOVERY',
        'MONSTER_IMAGE_SET', 'MONSTER_IMAGE_REMOVE', 'SCENE_HAZARD_PLACE', 'SCENE_LIGHT_OVERRIDE', 'SCENE_ENVIRONMENT',
        'MAP_CREATE', 'MAP_SQUARES', 'SCENE_TRAP_END', 'PORTRAIT_SET', 'PORTRAIT_REMOVE'
    )) NOT VALID;
