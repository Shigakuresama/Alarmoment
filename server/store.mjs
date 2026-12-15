import { DatabaseSync } from 'node:sqlite'
import { createHash, randomBytes } from 'node:crypto'
import { chmodSync, mkdirSync } from 'node:fs'
import { dirname } from 'node:path'
import { day, requireThat } from './clock.mjs'

export const random = () => randomBytes(32).toString('base64url')
export const digest = value => createHash('sha256').update(value).digest('hex')

export function database(file = ':memory:') {
  if (file !== ':memory:') mkdirSync(dirname(file), { recursive: true, mode: 0o700 })
  const db = new DatabaseSync(file)
  if (file !== ':memory:') chmodSync(file, 0o600)
  db.exec(`
    PRAGMA foreign_keys = ON;
    PRAGMA busy_timeout = 3000;
    PRAGMA journal_mode = WAL;
    PRAGMA secure_delete = ON;
    CREATE TABLE IF NOT EXISTS accounts (
      name TEXT PRIMARY KEY, uid TEXT UNIQUE NOT NULL, pass TEXT, google TEXT UNIQUE,
      created INTEGER NOT NULL, CHECK (pass IS NOT NULL OR google IS NOT NULL)
    ) STRICT;
    CREATE TABLE IF NOT EXISTS preferences (
      name TEXT PRIMARY KEY REFERENCES accounts ON DELETE CASCADE,
      muted INTEGER NOT NULL DEFAULT 0 CHECK(muted IN (0,1)), zone TEXT
    ) STRICT;
    CREATE TABLE IF NOT EXISTS reports (
      name TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE,
      other TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE,
      reason TEXT NOT NULL, at INTEGER NOT NULL, PRIMARY KEY(name,other)
    ) STRICT;
    CREATE TABLE IF NOT EXISTS invitations (
      id TEXT PRIMARY KEY, name TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE,
      other TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE, at INTEGER NOT NULL
    ) STRICT;
    CREATE INDEX IF NOT EXISTS limit_invites ON invitations(name, other, at);
    CREATE TABLE IF NOT EXISTS sessions (
      hash TEXT PRIMARY KEY, name TEXT UNIQUE NOT NULL REFERENCES accounts ON DELETE CASCADE,
      expires INTEGER NOT NULL, created INTEGER NOT NULL
    ) STRICT;
    CREATE TABLE IF NOT EXISTS pairs (
      id TEXT PRIMARY KEY, owner TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE,
      guest TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE, rev INTEGER NOT NULL, body TEXT NOT NULL,
      CHECK (owner <> guest)
    ) STRICT;
    CREATE INDEX IF NOT EXISTS by_owner ON pairs(owner);
    CREATE INDEX IF NOT EXISTS by_guest ON pairs(guest);
    CREATE TABLE IF NOT EXISTS notices (
      seq INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE,
      kind TEXT NOT NULL, gid TEXT NOT NULL, at INTEGER NOT NULL
    ) STRICT;
    CREATE INDEX IF NOT EXISTS by_member ON notices(name, seq);
    CREATE TABLE IF NOT EXISTS receipts (
      name TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE, gid TEXT NOT NULL REFERENCES pairs ON DELETE CASCADE,
      event TEXT NOT NULL, revision INTEGER NOT NULL, at INTEGER NOT NULL, state TEXT NOT NULL, seen INTEGER NOT NULL,
      PRIMARY KEY (name,gid,event)
    ) STRICT;
    CREATE TABLE IF NOT EXISTS operations (
      name TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE, id TEXT NOT NULL, at INTEGER NOT NULL,
      fingerprint TEXT NOT NULL, PRIMARY KEY (name,id)
    ) STRICT;
    CREATE TABLE IF NOT EXISTS blocks (
      name TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE, other TEXT NOT NULL REFERENCES accounts ON DELETE CASCADE,
      PRIMARY KEY(name,other)
    ) STRICT;
    CREATE TABLE IF NOT EXISTS config (key TEXT PRIMARY KEY, value TEXT NOT NULL) STRICT;
  `)
  db.prepare("INSERT OR IGNORE INTO config VALUES('codeKey',?)").run(random())
  const codeKey = db.prepare("SELECT value FROM config WHERE key='codeKey'").get().value
  const run = (sql, ...args) => db.prepare(sql).run(...args)
  const one = (sql, ...args) => db.prepare(sql).get(...args)
  const all = (sql, ...args) => db.prepare(sql).all(...args)
  return {
    run, one, all, codeKey,
    transaction(action) {
      db.exec('BEGIN IMMEDIATE')
      try {
        const result = action()
        requireThat(!(result instanceof Promise), 'transaction', 500)
        db.exec('COMMIT')
        return result
      } catch (error) {
        db.exec('ROLLBACK')
        throw error
      }
    },
    prune(now) {
      run('DELETE FROM sessions WHERE expires <= ?', now)
      run('DELETE FROM invitations WHERE at <= ?', now - day)
      run('DELETE FROM reports WHERE at <= ?', now - 30 * day)
      run('DELETE FROM notices WHERE at < ?', now - 7 * day)
      run('DELETE FROM operations WHERE at < ?', now - 7 * day)
      run('DELETE FROM receipts WHERE seen < ?', now - 7 * day)
    },
    close: () => db.close()
  }
}
