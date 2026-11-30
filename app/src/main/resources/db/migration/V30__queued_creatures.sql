SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

-- A spell cast outside an encounter can make a creature (RS-MON-039). It waits here and joins the
-- next encounter of the campaign when that encounter starts.
CREATE TABLE queued_creature (
    id UUID PRIMARY KEY,
    campaign_id UUID NOT NULL REFERENCES campaign (id) ON DELETE CASCADE,
    monster_key TEXT NOT NULL CHECK (char_length(monster_key) BETWEEN 3 AND 105),
    creature_count BIGINT NOT NULL CHECK (creature_count BETWEEN 1 AND 20),
    controller_user_id UUID REFERENCES app_user (id) ON DELETE SET NULL,
    vanishes BOOLEAN NOT NULL DEFAULT FALSE,
    control_until BIGINT NOT NULL DEFAULT 0 CHECK (control_until >= 0),
    spell_key TEXT NOT NULL CHECK (char_length(spell_key) BETWEEN 3 AND 105),
    created_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX queued_creature_campaign_idx ON queued_creature (campaign_id, created_at);
