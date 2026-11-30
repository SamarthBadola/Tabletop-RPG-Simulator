SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

ALTER TABLE campaign
    DROP CONSTRAINT campaign_setup_step_check,
    ADD CONSTRAINT campaign_setup_step_check CHECK (setup_step BETWEEN 1 AND 7) NOT VALID;

-- Campaigns that completed or skipped the existing wizard stay complete.
UPDATE campaign SET setup_step = 7 WHERE setup_step = 6;
