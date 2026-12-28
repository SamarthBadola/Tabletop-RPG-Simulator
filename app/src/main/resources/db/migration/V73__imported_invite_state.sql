SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

ALTER TABLE invite
    ADD COLUMN imported_state TEXT,
    ADD CONSTRAINT imported_invite_never_redeemable CHECK (
        imported_state IS NULL OR
        (imported_state IN ('ACTIVE', 'EXPIRED', 'EXHAUSTED', 'REVOKED') AND revoked_at IS NOT NULL)
    ) NOT VALID;
