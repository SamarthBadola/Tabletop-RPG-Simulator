SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

-- A character keeps its afflictions when it leaves an encounter.
-- squawk-ignore adding-foreign-key-constraint
ALTER TABLE affliction ADD COLUMN character_id UUID REFERENCES player_character (id) ON DELETE CASCADE;
-- Existing encounter-owned rows retain their non-null combatant id. Character-owned rows
-- are introduced with this schema, and the one-target constraint covers both.
-- squawk-ignore ban-drop-not-null
ALTER TABLE affliction ALTER COLUMN combatant_id DROP NOT NULL;
ALTER TABLE affliction ADD CONSTRAINT affliction_one_target_check
    CHECK (num_nonnulls(combatant_id, character_id) = 1) NOT VALID;

-- This column starts empty.
-- squawk-ignore require-concurrent-index-creation
CREATE INDEX affliction_character_idx ON affliction (character_id) WHERE character_id IS NOT NULL;
