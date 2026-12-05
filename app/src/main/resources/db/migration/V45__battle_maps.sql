SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

CREATE TABLE battle_map (
    id UUID PRIMARY KEY,
    campaign_id UUID NOT NULL REFERENCES campaign(id) ON DELETE CASCADE,
    name TEXT NOT NULL CHECK (char_length(name) BETWEEN 1 AND 80),
    columns BIGINT NOT NULL CHECK (columns BETWEEN 1 AND 200),
    rows BIGINT NOT NULL CHECK (rows BETWEEN 1 AND 200),
    square_size_px BIGINT NOT NULL CHECK (square_size_px BETWEEN 8 AND 512),
    background_asset_id TEXT,
    state TEXT NOT NULL CHECK (state IN ('DRAFT', 'READY')),
    version BIGINT NOT NULL DEFAULT 0 CHECK (version >= 0),
    UNIQUE (campaign_id, id),
    FOREIGN KEY (campaign_id, background_asset_id) REFERENCES asset(campaign_id, content_hash)
);

CREATE TABLE map_cell (
    map_id UUID NOT NULL REFERENCES battle_map(id) ON DELETE CASCADE,
    cell_column BIGINT NOT NULL CHECK (cell_column BETWEEN 0 AND 199),
    cell_row BIGINT NOT NULL CHECK (cell_row BETWEEN 0 AND 199),
    terrain TEXT NOT NULL CHECK (terrain IN ('OBSTACLE', 'DIFFICULT')),
    confirmed BOOLEAN NOT NULL,
    PRIMARY KEY (map_id, cell_row, cell_column)
);

ALTER TABLE encounter ADD COLUMN map_id UUID;
ALTER TABLE encounter ADD CONSTRAINT encounter_campaign_map
    FOREIGN KEY (campaign_id, map_id) REFERENCES battle_map(campaign_id, id) NOT VALID;

ALTER TABLE combatant ADD COLUMN cell_column BIGINT;
ALTER TABLE combatant ADD COLUMN cell_row BIGINT;
ALTER TABLE combatant ADD CONSTRAINT combatant_map_position_check CHECK (
    (cell_column IS NULL AND cell_row IS NULL) OR
    (cell_column IS NOT NULL AND cell_row IS NOT NULL
        AND cell_column BETWEEN 0 AND 199 AND cell_row BETWEEN 0 AND 199)
) NOT VALID;

ALTER TABLE campaign_action
    DROP CONSTRAINT campaign_action_kind_check,
    ADD CONSTRAINT campaign_action_kind_check CHECK (kind IN (
        'SETUP', 'SESSION_START', 'SESSION_PAUSE', 'SESSION_RESUME', 'SESSION_END',
        'CLOCK_ADVANCE', 'INVITE_REVOKE', 'SCENE_CREATE', 'SCENE_EDIT', 'SCENE_ACTIVATE',
        'SETTING_DECIDE', 'SETTING_RESET', 'SETTING_MODE', 'CHARACTER_ROLL', 'CHARACTER_CREATE',
        'CHARACTER_EDIT', 'CHARACTER_LEVEL_GRANT', 'CHARACTER_LEVEL_UP', 'PACK_UPGRADE',
        'ENCOUNTER_CREATE', 'SCENE_TEST', 'SCENE_SPELL', 'SCENE_REACTION', 'REST', 'PREPARE_SPELLS', 'RITUAL_CAST', 'TIMED_SPELL_CAST', 'AMMUNITION_RECOVERY',
        'MONSTER_IMAGE_SET', 'MONSTER_IMAGE_REMOVE', 'SCENE_HAZARD_PLACE', 'SCENE_LIGHT_OVERRIDE', 'SCENE_ENVIRONMENT',
        'MAP_CREATE', 'MAP_SQUARES'
    )) NOT VALID;
