SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

ALTER TABLE affliction ADD COLUMN next_repeat_at_clock BIGINT;

ALTER TABLE affliction ADD CONSTRAINT affliction_repeat_check
    CHECK (next_repeat_at_clock IS NULL OR
        (kind = 'POISON' AND activation_applied AND next_repeat_at_clock > started_at_clock)) NOT VALID;

-- Only newly scheduled poison repeats populate the index.
-- squawk-ignore require-concurrent-index-creation
CREATE INDEX affliction_repeat_idx ON affliction (next_repeat_at_clock)
    WHERE state = 'ACTIVE' AND next_repeat_at_clock IS NOT NULL;
