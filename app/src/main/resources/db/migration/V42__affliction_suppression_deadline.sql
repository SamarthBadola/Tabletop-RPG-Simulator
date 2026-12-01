SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

ALTER TABLE affliction ADD COLUMN suppressed_until_clock BIGINT;

-- No existing row has a recorded suppression deadline.
-- squawk-ignore require-concurrent-index-creation
CREATE INDEX affliction_suppression_idx ON affliction (suppressed_until_clock)
    WHERE state = 'SUPPRESSED' AND suppressed_until_clock IS NOT NULL;
