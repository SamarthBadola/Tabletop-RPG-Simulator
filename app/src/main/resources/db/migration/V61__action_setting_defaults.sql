SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

CREATE TABLE campaign_setting_default_once (
    campaign_id UUID NOT NULL REFERENCES campaign (id) ON DELETE CASCADE,
    actor_id UUID NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    action_id UUID NOT NULL,
    setting_key TEXT NOT NULL,
    PRIMARY KEY (campaign_id, actor_id, action_id, setting_key)
);
