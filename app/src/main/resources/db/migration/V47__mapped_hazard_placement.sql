SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

ALTER TABLE hazard_instance
    ADD COLUMN map_id UUID,
    ADD COLUMN trigger_cells JSONB NOT NULL DEFAULT '[]'::jsonb,
    ADD COLUMN area_cells JSONB NOT NULL DEFAULT '[]'::jsonb;

ALTER TABLE hazard_instance
    ADD CONSTRAINT hazard_instance_map_fk FOREIGN KEY (map_id) REFERENCES battle_map (id) NOT VALID,
    ADD CONSTRAINT hazard_instance_map_cells_check CHECK (
        jsonb_typeof(trigger_cells) = 'array' AND jsonb_typeof(area_cells) = 'array'
        AND jsonb_array_length(trigger_cells) <= 1000 AND jsonb_array_length(area_cells) <= 1000
        AND (map_id IS NOT NULL OR (trigger_cells = '[]'::jsonb AND area_cells = '[]'::jsonb))
    ) NOT VALID;
