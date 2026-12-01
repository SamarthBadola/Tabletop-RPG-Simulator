SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

ALTER TABLE combatant ADD COLUMN light_override TEXT;

ALTER TABLE combatant ADD CONSTRAINT combatant_light_override_check
    CHECK (light_override IN ('BRIGHT', 'DIM', 'DARKNESS')) NOT VALID;
