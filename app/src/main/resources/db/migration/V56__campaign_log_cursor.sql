SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '10s';

CREATE SEQUENCE campaign_log_sequence;

ALTER TABLE campaign_event ADD COLUMN log_sequence BIGINT;
ALTER TABLE combat_event ADD COLUMN log_sequence BIGINT;

-- Existing events have separate streams. Retain their order within each stream at the same game time.
CREATE TEMP TABLE existing_log_cursor ON COMMIT DROP AS
SELECT stream, old_sequence,
       row_number() OVER (ORDER BY game_time_seconds, stream, old_sequence) AS new_sequence
FROM (
    SELECT 0 AS stream, id AS old_sequence, game_time_seconds FROM campaign_event
    UNION ALL
    SELECT 1 AS stream, seq AS old_sequence, game_time_seconds FROM combat_event
) AS entries;

UPDATE campaign_event AS existing
SET log_sequence = cursor.new_sequence
FROM existing_log_cursor AS cursor
WHERE cursor.stream = 0 AND cursor.old_sequence = existing.id;

UPDATE combat_event AS existing
SET log_sequence = cursor.new_sequence
FROM existing_log_cursor AS cursor
WHERE cursor.stream = 1 AND cursor.old_sequence = existing.seq;

SELECT setval('campaign_log_sequence',
              COALESCE(max(new_sequence), 1), count(*) > 0)
FROM existing_log_cursor;

ALTER TABLE campaign_event ALTER COLUMN log_sequence SET DEFAULT nextval('campaign_log_sequence');
ALTER TABLE combat_event ALTER COLUMN log_sequence SET DEFAULT nextval('campaign_log_sequence');
