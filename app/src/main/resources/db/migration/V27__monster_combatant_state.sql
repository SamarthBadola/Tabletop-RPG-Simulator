SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

-- Monster state of Ruleset Specification 12.4 to 12.6. Every column has a constant default.
ALTER TABLE combatant
    ADD COLUMN form TEXT,
    -- The Build Brief specifies SMALLINT for the point count, which the check below keeps small.
    -- squawk-ignore prefer-bigint-over-smallint
    ADD COLUMN legendary_points SMALLINT NOT NULL DEFAULT 0,
    ADD COLUMN controller_user_id UUID,
    ADD COLUMN created BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN regen_suppressed BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN dying_by_trait BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN in_sunlight BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN resources_spent JSONB NOT NULL DEFAULT '{}'::jsonb,
    ADD CONSTRAINT combatant_controller_fk FOREIGN KEY (controller_user_id)
        REFERENCES app_user (id) NOT VALID,
    ADD CONSTRAINT combatant_legendary_points_check CHECK (legendary_points >= 0) NOT VALID,
    ADD CONSTRAINT combatant_player_has_no_monster_state CHECK (
        monster_key IS NOT NULL
        OR (form IS NULL AND legendary_points = 0 AND controller_user_id IS NULL AND NOT created
            AND NOT regen_suppressed AND NOT dying_by_trait AND NOT in_sunlight
            AND resources_spent = '{}'::jsonb)) NOT VALID;

-- The index is partial and almost always empty, so the short lock is acceptable.
-- squawk-ignore require-concurrent-index-creation
CREATE INDEX combatant_controller_idx ON combatant (controller_user_id)
    WHERE controller_user_id IS NOT NULL;
