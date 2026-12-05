SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

ALTER TABLE map_cell
    ADD COLUMN structure TEXT,
    ADD COLUMN blocks_sight BOOLEAN,
    ADD COLUMN cover TEXT,
    ADD COLUMN hidden BOOLEAN NOT NULL DEFAULT false;

-- Older obstacle and difficult-terrain markings derive sight and cover from terrain.
ALTER TABLE map_cell
    DROP CONSTRAINT map_cell_terrain_check,
    ADD CONSTRAINT map_cell_terrain_check CHECK (terrain IN ('OBSTACLE', 'DIFFICULT', 'CLEAR')) NOT VALID,
    ADD CONSTRAINT map_cell_structure_check CHECK (
        (structure IS NULL AND blocks_sight IS NULL AND cover IS NULL AND NOT hidden)
        OR (
            structure IN ('PORTCULLIS', 'ARROW_SLIT', 'LOW_WALL', 'DOOR_CLOSED', 'DOOR_OPEN')
            AND structure IS NOT NULL AND blocks_sight IS NOT NULL AND cover IS NOT NULL
            AND cover IN ('NONE', 'HALF', 'THREE_QUARTERS', 'TOTAL')
            AND (NOT hidden OR structure IN ('DOOR_CLOSED', 'DOOR_OPEN'))
        )
    ) NOT VALID;
