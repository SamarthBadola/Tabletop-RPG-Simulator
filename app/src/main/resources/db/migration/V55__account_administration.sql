SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

ALTER TABLE app_user
    ADD COLUMN active BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN must_change_password BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN credential_version BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN last_sign_in_at TIMESTAMPTZ,
    ADD COLUMN shortcuts BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN theme TEXT NOT NULL DEFAULT 'system' CHECK (theme IN ('system', 'dark', 'light'));

ALTER TABLE spring_session ADD COLUMN client_device TEXT;

CREATE TABLE account_admin_event (
    id UUID PRIMARY KEY,
    actor_id UUID NOT NULL REFERENCES app_user (id),
    target_id UUID NOT NULL REFERENCES app_user (id),
    event TEXT NOT NULL CHECK (event IN ('account.deactivated', 'account.password_reset')),
    occurred_at TIMESTAMPTZ NOT NULL
);
