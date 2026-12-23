SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

ALTER TABLE scene
    ADD COLUMN public_name TEXT CHECK (char_length(btrim(public_name)) BETWEEN 1 AND 80),
    ADD COLUMN introduction TEXT CHECK (char_length(introduction) <= 300);

ALTER TABLE game_session
    ADD COLUMN last_scene_id UUID,
    ADD CONSTRAINT game_session_last_scene_fk
        FOREIGN KEY (last_scene_id) REFERENCES scene (id) ON DELETE SET NULL NOT VALID;

ALTER TABLE encounter
    ADD COLUMN scene_id UUID,
    ADD CONSTRAINT encounter_scene_fk
        FOREIGN KEY (scene_id) REFERENCES scene (id) ON DELETE SET NULL NOT VALID;
