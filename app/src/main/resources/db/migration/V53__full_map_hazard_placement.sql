SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

ALTER TABLE hazard_instance
    DROP CONSTRAINT hazard_instance_map_cells_check,
    ADD CONSTRAINT hazard_instance_map_cells_check CHECK (
        jsonb_typeof(trigger_cells) = 'array' AND jsonb_typeof(area_cells) = 'array'
        AND (map_id IS NOT NULL OR (trigger_cells = '[]'::jsonb AND area_cells = '[]'::jsonb))
    ) NOT VALID;
