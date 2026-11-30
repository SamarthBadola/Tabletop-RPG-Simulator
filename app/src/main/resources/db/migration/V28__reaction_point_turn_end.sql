SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

-- ON_TURN_END joins the window points with the monster step (E-119).
ALTER TABLE pending_reaction
    DROP CONSTRAINT pending_reaction_point,
    ADD CONSTRAINT pending_reaction_point CHECK (point IN (
        'ON_MOVE_STEP', 'BEFORE_ATTACK_ROLL', 'AFTER_ATTACK_ROLL', 'AFTER_HIT',
        'AFTER_DAMAGE_ROLL', 'AFTER_SAVE_ROLL', 'AFTER_SAVE_FAIL', 'AFTER_CHECK_ROLL',
        'ON_CAST', 'AFTER_DAMAGE_TAKEN', 'ON_READIED_TRIGGER', 'ON_TURN_END'
    )) NOT VALID;
