-- Premium accounts and their AI use. Apply once to an existing database before deploying this version.
BEGIN;
CREATE TABLE premium (
  name TEXT PRIMARY KEY REFERENCES accounts ON DELETE CASCADE,
  since BIGINT NOT NULL, until BIGINT
);
CREATE TABLE ai_usage (
  name TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE,
  day BIGINT NOT NULL, requests INTEGER NOT NULL,
  input_tokens BIGINT NOT NULL DEFAULT 0, output_tokens BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (name, day)
);
CREATE TABLE ai_reports (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  name TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE,
  kind TEXT NOT NULL CHECK (kind IN ('phrase', 'alarm', 'day')),
  reason TEXT NOT NULL CHECK (reason IN ('offensive', 'wrong', 'other')),
  content TEXT NOT NULL CHECK (char_length(content) <= 500), at BIGINT NOT NULL
);
CREATE INDEX ai_report_expiry ON ai_reports(at);
COMMIT;
