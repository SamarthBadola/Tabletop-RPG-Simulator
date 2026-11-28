SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

-- Recharge abilities that are spent and wait for the start-of-turn roll (Ruleset Part G, RS-MON-009).
ALTER TABLE combatant
    ADD COLUMN recharge_spent JSONB NOT NULL DEFAULT '[]'::jsonb
        CHECK (jsonb_typeof(recharge_spent) = 'array');
