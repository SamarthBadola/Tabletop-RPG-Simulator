SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

ALTER TABLE map_cell
    ADD COLUMN fog TEXT,
    ADD CONSTRAINT map_cell_fog_check CHECK (fog IN ('THIN', 'DENSE')) NOT VALID;
