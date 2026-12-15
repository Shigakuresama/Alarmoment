-- One-time bootstrap for a new, dedicated database. Never run at function startup.
BEGIN;
CREATE TABLE accounts (
  name TEXT PRIMARY KEY, uid TEXT UNIQUE NOT NULL, pass TEXT, google TEXT UNIQUE,
  created BIGINT NOT NULL, terms TEXT NOT NULL, restricted_since BIGINT, CHECK (pass IS NOT NULL OR google IS NOT NULL)
);
CREATE TABLE preferences (
  name TEXT PRIMARY KEY REFERENCES accounts ON DELETE CASCADE,
  muted BIGINT NOT NULL DEFAULT 0 CHECK(muted IN (0,1)), zone TEXT
);
CREATE TABLE reports (
  name TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE,
  other TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE,
  reason TEXT NOT NULL, at BIGINT NOT NULL, PRIMARY KEY(name,other),
  case_id UUID UNIQUE NOT NULL DEFAULT gen_random_uuid(),
  decision TEXT CHECK(decision IN ('dismiss','restrict')), reviewed BIGINT
);
CREATE INDEX report_review ON reports(at) WHERE reviewed IS NULL;
CREATE INDEX reports_target ON reports(other,at);
CREATE TABLE invitations (
  id TEXT PRIMARY KEY, name TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE,
  other TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE, at BIGINT NOT NULL
);
CREATE INDEX limit_invites ON invitations(name, other, at);
CREATE TABLE sessions (
  hash TEXT PRIMARY KEY, name TEXT UNIQUE NOT NULL REFERENCES accounts ON DELETE CASCADE,
  expires BIGINT NOT NULL, created BIGINT NOT NULL,
  restore_hash TEXT UNIQUE, restored BOOLEAN NOT NULL DEFAULT FALSE
);
CREATE TABLE pairs (
  id TEXT PRIMARY KEY, owner TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE,
  guest TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE, rev BIGINT NOT NULL, body TEXT NOT NULL,
  cleanup_at BIGINT DEFAULT 0, position_id BIGINT GENERATED ALWAYS AS IDENTITY, CHECK (owner <> guest)
);
CREATE INDEX pending_cleanup ON pairs(cleanup_at,position_id) WHERE cleanup_at IS NOT NULL;
CREATE INDEX by_owner ON pairs(owner);
CREATE INDEX by_guest ON pairs(guest);
CREATE TABLE notices (
  seq BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY, name TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE,
  kind TEXT NOT NULL, gid TEXT NOT NULL, at BIGINT NOT NULL
);
CREATE INDEX by_member ON notices(name, seq);
CREATE INDEX notices_by_group ON notices(gid);
CREATE TABLE receipts (
  name TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE, gid TEXT NOT NULL REFERENCES pairs ON DELETE CASCADE,
  event TEXT NOT NULL, revision BIGINT NOT NULL, at BIGINT NOT NULL, state TEXT NOT NULL, seen BIGINT NOT NULL,
  PRIMARY KEY (name,gid,event)
);
CREATE TABLE operations (
  name TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE, id TEXT NOT NULL, at BIGINT NOT NULL,
  fingerprint TEXT NOT NULL, PRIMARY KEY (name,id)
);
CREATE TABLE blocks (
  name TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE, other TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE,
  PRIMARY KEY(name,other)
);
CREATE TABLE config (key TEXT PRIMARY KEY, value TEXT NOT NULL);

CREATE TABLE challenges (
  fingerprint TEXT PRIMARY KEY, principal TEXT NOT NULL, expires BIGINT NOT NULL
);
CREATE INDEX challenges_expiry ON challenges(expires);
CREATE TABLE rate_limits (
  bucket TEXT PRIMARY KEY, hits INTEGER NOT NULL, expires BIGINT NOT NULL
);
CREATE INDEX rate_expiry ON rate_limits(expires);
CREATE INDEX session_expiry ON sessions(expires);
CREATE INDEX notice_expiry ON notices(at);
CREATE INDEX operation_expiry ON operations(at);
CREATE INDEX receipt_expiry ON receipts(seen);
CREATE INDEX receipts_by_pair ON receipts(gid, seen);
CREATE INDEX invitations_expiry ON invitations(at);
CREATE TABLE maintenance (task TEXT PRIMARY KEY, due BIGINT NOT NULL);
INSERT INTO maintenance VALUES ('prune', 0);
INSERT INTO config VALUES ('codeKey', gen_random_uuid()::text || gen_random_uuid()::text);
COMMIT;
