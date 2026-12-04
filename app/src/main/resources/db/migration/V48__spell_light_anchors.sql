SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

CREATE TABLE spell_light (
    id UUID PRIMARY KEY,
    campaign_id UUID NOT NULL REFERENCES campaign (id) ON DELETE CASCADE,
    caster_id UUID NOT NULL,
    item_id UUID,
    map_id UUID,
    point_x BIGINT,
    point_y BIGINT,
    spell_key TEXT NOT NULL,
    slot BIGINT NOT NULL CHECK (slot BETWEEN 0 AND 9),
    bright_feet BIGINT NOT NULL CHECK (bright_feet >= 0),
    dim_feet BIGINT NOT NULL CHECK (dim_feet >= bright_feet),
    dark_feet BIGINT NOT NULL CHECK (dark_feet >= 0),
    sunlit BOOLEAN NOT NULL,
    dispel_through_level BIGINT CHECK (dispel_through_level BETWEEN 0 AND 9),
    ends_at BIGINT NOT NULL CHECK (ends_at > 0),
    CHECK ((dim_feet > 0 AND dark_feet = 0) OR (dim_feet = 0 AND dark_feet > 0 AND NOT sunlit)),
    CHECK ((item_id IS NOT NULL AND map_id IS NULL AND point_x IS NULL AND point_y IS NULL)
        OR (item_id IS NULL AND map_id IS NOT NULL AND point_x IS NOT NULL AND point_y IS NOT NULL
            AND point_x BETWEEN 0 AND 400 AND point_y BETWEEN 0 AND 400
            AND point_x % 2 = 0 AND point_y % 2 = 0)),
    FOREIGN KEY (campaign_id, map_id) REFERENCES battle_map (campaign_id, id) ON DELETE CASCADE
);

CREATE INDEX spell_light_campaign_deadline ON spell_light (campaign_id, ends_at);
