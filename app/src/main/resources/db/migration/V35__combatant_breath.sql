SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

ALTER TABLE combatant
    ADD COLUMN breath_state TEXT NOT NULL DEFAULT 'NORMAL',
    ADD COLUMN breath_started_at_clock BIGINT,
    ADD COLUMN breath_rounds_left BIGINT,
    ADD COLUMN suffocating BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE combatant ADD CONSTRAINT combatant_breath_state_check CHECK (
    (breath_state = 'NORMAL' AND breath_started_at_clock IS NULL
        AND breath_rounds_left IS NULL AND NOT suffocating)
    OR (breath_state = 'HOLDING' AND breath_started_at_clock IS NOT NULL
        AND breath_started_at_clock >= 0 AND breath_rounds_left IS NULL AND NOT suffocating)
    OR (breath_state = 'CHOKING' AND breath_started_at_clock IS NULL
        AND breath_rounds_left IS NOT NULL AND breath_rounds_left >= 0
        AND (NOT suffocating OR breath_rounds_left = 0))
) NOT VALID;
