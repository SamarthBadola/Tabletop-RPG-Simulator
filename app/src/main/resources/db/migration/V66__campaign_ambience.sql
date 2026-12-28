SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

ALTER TABLE scene
    ADD COLUMN sound_id UUID,
    ADD COLUMN sound_silent BOOLEAN NOT NULL DEFAULT FALSE,
    ADD CONSTRAINT scene_sound_fk FOREIGN KEY (campaign_id, sound_id)
        REFERENCES campaign_sound (campaign_id, id) ON DELETE SET NULL (sound_id) NOT VALID,
    ADD CONSTRAINT scene_sound_choice CHECK (sound_id IS NULL OR NOT sound_silent) NOT VALID;

ALTER TABLE encounter
    ADD COLUMN sound_id UUID,
    ADD COLUMN sound_silent BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN end_sound_id UUID,
    ADD COLUMN end_sound_silent BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN resume_scene_sound BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN previous_sound_id UUID,
    ADD CONSTRAINT encounter_sound_fk FOREIGN KEY (campaign_id, sound_id)
        REFERENCES campaign_sound (campaign_id, id) ON DELETE SET NULL (sound_id) NOT VALID,
    ADD CONSTRAINT encounter_end_sound_fk FOREIGN KEY (campaign_id, end_sound_id)
        REFERENCES campaign_sound (campaign_id, id) ON DELETE SET NULL (end_sound_id) NOT VALID,
    ADD CONSTRAINT encounter_previous_sound_fk FOREIGN KEY (campaign_id, previous_sound_id)
        REFERENCES campaign_sound (campaign_id, id) ON DELETE SET NULL (previous_sound_id) NOT VALID,
    ADD CONSTRAINT encounter_sound_choices CHECK (
        (sound_id IS NULL OR NOT sound_silent) AND
        ((end_sound_id IS NOT NULL)::integer + end_sound_silent::integer + resume_scene_sound::integer <= 1)
    ) NOT VALID;

CREATE TABLE campaign_ambience (
    campaign_id UUID PRIMARY KEY REFERENCES campaign (id) ON DELETE CASCADE,
    sound_id UUID,
    revision BIGINT NOT NULL CHECK (revision > 0),
    FOREIGN KEY (campaign_id, sound_id)
        REFERENCES campaign_sound (campaign_id, id) ON DELETE SET NULL (sound_id)
);
