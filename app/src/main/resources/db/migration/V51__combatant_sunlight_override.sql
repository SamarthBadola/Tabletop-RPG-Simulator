SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

-- NULL keeps old flag semantics until a DM sets or clears the override.
ALTER TABLE combatant ADD COLUMN sunlight_override BOOLEAN;
