SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

-- Legendary Resistance uses spent since the last long rest (Ruleset Part G, RS-MON-032).
ALTER TABLE combatant
    ADD COLUMN legendary_resistance_used BIGINT NOT NULL DEFAULT 0
        CHECK (legendary_resistance_used >= 0);
