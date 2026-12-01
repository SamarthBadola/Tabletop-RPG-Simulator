SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

CREATE TABLE hazard_trigger_log (
    hazard_instance_id UUID NOT NULL REFERENCES hazard_instance (id) ON DELETE CASCADE,
    trigger_event_id UUID NOT NULL,
    PRIMARY KEY (hazard_instance_id, trigger_event_id)
);
