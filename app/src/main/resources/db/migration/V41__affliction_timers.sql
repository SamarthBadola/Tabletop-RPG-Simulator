SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

ALTER TABLE affliction
    ADD COLUMN activation_at_clock BIGINT,
    ADD COLUMN activation_applied BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN current_dc BIGINT;

ALTER TABLE affliction ADD CONSTRAINT affliction_activation_check CHECK (
    (activation_at_clock IS NULL OR activation_at_clock >= started_at_clock)
    AND (activation_applied OR activation_at_clock IS NOT NULL)
    AND (current_dc IS NULL OR current_dc BETWEEN 0 AND 2147483647)
) NOT VALID;

-- No existing row is waiting for its effects to begin.
-- squawk-ignore require-concurrent-index-creation
CREATE INDEX affliction_activation_idx ON affliction (activation_at_clock)
    WHERE NOT activation_applied AND state = 'ACTIVE';
