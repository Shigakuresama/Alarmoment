-- Where Google reaches a phone, and when that phone looks for changes again. Apply once to an existing
-- database before deploying this version.
BEGIN;
ALTER TABLE sessions ADD COLUMN push TEXT, ADD COLUMN due BIGINT;
COMMIT;
