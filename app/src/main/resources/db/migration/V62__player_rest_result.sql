SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

CREATE TABLE player_rest_result (
    campaign_id UUID NOT NULL REFERENCES campaign (id) ON DELETE CASCADE,
    character_id UUID NOT NULL REFERENCES player_character (id) ON DELETE CASCADE,
    body JSONB NOT NULL,
    PRIMARY KEY (campaign_id, character_id)
);
