SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

-- The map of an encounter (Grid and Pathfinder Specification 3): the rows of digits, 0 blocked and
-- 1 to 9 a cost multiplier, one row per line. The metric and the corner rule come from the
-- campaign settings, not from the map.
CREATE TABLE encounter_map (
    encounter_id UUID PRIMARY KEY REFERENCES encounter (id) ON DELETE CASCADE,
    width BIGINT NOT NULL CHECK (width BETWEEN 1 AND 200),
    height BIGINT NOT NULL CHECK (height BETWEEN 1 AND 200),
    cells TEXT NOT NULL CHECK (char_length(cells) BETWEEN 1 AND 40199)
);

-- Where a combatant stands: the top-left square of its footprint (G-3).
CREATE TABLE combatant_position (
    combatant_id UUID PRIMARY KEY REFERENCES combatant (id) ON DELETE CASCADE,
    x BIGINT NOT NULL CHECK (x BETWEEN 0 AND 199),
    y BIGINT NOT NULL CHECK (y BETWEEN 0 AND 199)
);
