SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

CREATE TABLE fall_event (
    id UUID PRIMARY KEY,
    encounter_id UUID NOT NULL REFERENCES encounter (id) ON DELETE CASCADE,
    combatant_id UUID NOT NULL REFERENCES combatant (id) ON DELETE CASCADE,
    cell_column BIGINT NOT NULL CHECK (cell_column BETWEEN 0 AND 199),
    cell_row BIGINT NOT NULL CHECK (cell_row BETWEEN 0 AND 199),
    entered_ft BIGINT NOT NULL CHECK (entered_ft >= 0),
    distance_ft BIGINT NOT NULL CHECK (distance_ft = entered_ft - entered_ft % 10),
    remaining_ft BIGINT NOT NULL CHECK (remaining_ft BETWEEN 0 AND distance_ft),
    state TEXT NOT NULL CHECK (state IN ('PENDING', 'DESCENDING', 'LANDED', 'CANCELLED')),
    cause TEXT NOT NULL CHECK (char_length(cause) BETWEEN 1 AND 160),
    override_dice BIGINT CHECK (override_dice BETWEEN 0 AND 20),
    protected_until BIGINT CHECK (protected_until >= 0),
    CHECK (state <> 'LANDED' OR remaining_ft = 0),
    CHECK (state <> 'DESCENDING' OR remaining_ft > 0),
    CHECK (state <> 'PENDING' OR remaining_ft = distance_ft)
);

CREATE UNIQUE INDEX fall_event_active_combatant_idx
    ON fall_event (encounter_id, combatant_id) WHERE state IN ('PENDING', 'DESCENDING');

ALTER TABLE pending_reaction
    DROP CONSTRAINT pending_reaction_point,
    ADD CONSTRAINT pending_reaction_point CHECK (point IN (
        'ON_MOVE_STEP', 'BEFORE_ATTACK_ROLL', 'AFTER_ATTACK_ROLL', 'AFTER_HIT',
        'AFTER_DAMAGE_ROLL', 'AFTER_SAVE_ROLL', 'AFTER_SAVE_FAIL', 'AFTER_CHECK_ROLL',
        'ON_CAST', 'AFTER_DAMAGE_TAKEN', 'ON_READIED_TRIGGER', 'ON_TURN_END', 'ON_FALL'
    )) NOT VALID;
