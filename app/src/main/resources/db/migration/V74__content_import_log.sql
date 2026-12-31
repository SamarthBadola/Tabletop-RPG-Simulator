SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

CREATE TABLE content_import_log (
    id UUID PRIMARY KEY,
    campaign_id UUID NOT NULL REFERENCES campaign (id) ON DELETE CASCADE,
    actor_id UUID NOT NULL,
    archive_hash TEXT NOT NULL,
    outcome TEXT NOT NULL CHECK (outcome IN ('INSTALLED', 'REPLAYED', 'REFUSED')),
    report JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);
