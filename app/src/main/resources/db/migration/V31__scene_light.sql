SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

ALTER TABLE scene
    ADD COLUMN sunlit BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN light_version BIGINT NOT NULL DEFAULT 0;
