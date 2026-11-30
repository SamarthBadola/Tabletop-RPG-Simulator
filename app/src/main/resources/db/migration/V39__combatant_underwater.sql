SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

ALTER TABLE combatant ADD COLUMN underwater BOOLEAN NOT NULL DEFAULT FALSE;
