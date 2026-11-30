SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

ALTER TABLE affliction
    ADD COLUMN condition_roll BIGINT,
    ADD COLUMN chosen_condition TEXT,
    ADD COLUMN dm_toggle_on BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN dm_note TEXT;

ALTER TABLE affliction ADD CONSTRAINT affliction_condition_roll_check
    CHECK ((condition_roll IS NULL AND chosen_condition IS NULL)
        OR (condition_roll IS NOT NULL AND condition_roll BETWEEN 1 AND 100
            AND chosen_condition IS NOT NULL)) NOT VALID;
