CREATE TABLE cloud_backups (
  owner TEXT PRIMARY KEY REFERENCES accounts(uid) ON DELETE CASCADE,
  revision UUID NOT NULL DEFAULT gen_random_uuid(),
  saved_at BIGINT NOT NULL,
  ciphertext BYTEA NOT NULL CHECK (octet_length(ciphertext) BETWEEN 64 AND 122880)
);
