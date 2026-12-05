SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

-- An ordinary flame belongs to one inventory unit, even on the ground.
ALTER TABLE inventory_item
    ADD COLUMN light_ends_at BIGINT,
    ADD COLUMN light_remaining_seconds BIGINT,
    ADD COLUMN light_facing TEXT,
    ADD COLUMN light_hooded BOOLEAN NOT NULL DEFAULT false;

ALTER TABLE inventory_item ADD CONSTRAINT inventory_item_light_state CHECK (
    (light_ends_at IS NULL AND light_remaining_seconds IS NULL
        AND light_facing IS NULL AND NOT light_hooded)
    OR (
        quantity = 1 AND num_nonnulls(light_ends_at, light_remaining_seconds) = 1
        AND (light_ends_at IS NULL OR light_ends_at > 0)
        AND (light_remaining_seconds IS NULL OR light_remaining_seconds >= 0)
        AND (light_facing IS NULL OR light_facing IN ('N','NE','E','SE','S','SW','W','NW'))
    )
) NOT VALID;

-- The partial index starts empty because the new deadline is nullable.
-- squawk-ignore require-concurrent-index-creation
CREATE INDEX inventory_item_light_deadline ON inventory_item (light_ends_at)
    WHERE light_ends_at IS NOT NULL;
