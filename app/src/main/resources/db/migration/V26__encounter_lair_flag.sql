SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

ALTER TABLE encounter ADD COLUMN in_lair BOOLEAN NOT NULL DEFAULT FALSE;
