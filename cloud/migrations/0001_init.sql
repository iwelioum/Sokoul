-- Sokoul account cloud, first schema (openspec/changes/cloud-accounts).
CREATE TABLE users (
  id TEXT PRIMARY KEY,
  email TEXT NOT NULL UNIQUE,
  name TEXT,
  role TEXT NOT NULL CHECK (role IN ('owner', 'member')),
  created_at INTEGER NOT NULL
);

CREATE TABLE invites (
  email TEXT PRIMARY KEY,
  invited_by TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  created_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL
);

-- One row per signed-in device or browser. Only the SHA-256 of the token is kept.
CREATE TABLE sessions (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  token_hash TEXT NOT NULL UNIQUE,
  device_name TEXT NOT NULL,
  -- 'device' (linked by code: may read the keys) or 'browser' (Access sign-in: never sees a key value).
  kind TEXT NOT NULL CHECK (kind IN ('device', 'browser')),
  created_at INTEGER NOT NULL,
  last_used_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL
);
CREATE INDEX sessions_user ON sessions(user_id);

CREATE TABLE device_links (
  id TEXT PRIMARY KEY,
  device_code_hash TEXT NOT NULL UNIQUE,
  user_code_hash TEXT NOT NULL,
  device_name TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL,
  last_poll_at INTEGER,
  confirmed_by TEXT REFERENCES users(id) ON DELETE CASCADE,
  confirmed_at INTEGER,
  consumed_at INTEGER
);

CREATE TABLE sync_cursor (
  user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  seq INTEGER NOT NULL
);

CREATE TABLE sync_profiles (
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  profile_id TEXT NOT NULL, item_key TEXT NOT NULL,
  updated_at INTEGER NOT NULL, deleted INTEGER NOT NULL, seq INTEGER NOT NULL,
  name TEXT, avatar INTEGER, kids INTEGER, pin_hash TEXT, pin_salt TEXT,
  PRIMARY KEY (user_id, profile_id, item_key)
);
CREATE INDEX sync_profiles_seq ON sync_profiles(user_id, seq);

CREATE TABLE sync_resume (
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  profile_id TEXT NOT NULL, item_key TEXT NOT NULL,
  updated_at INTEGER NOT NULL, deleted INTEGER NOT NULL, seq INTEGER NOT NULL,
  kind TEXT, tmdb_id INTEGER, season INTEGER, episode INTEGER, position_ms INTEGER, duration_ms INTEGER,
  finished INTEGER, title TEXT, subtitle TEXT, image TEXT,
  PRIMARY KEY (user_id, profile_id, item_key)
);
CREATE INDEX sync_resume_seq ON sync_resume(user_id, seq);

CREATE TABLE sync_my_list (
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  profile_id TEXT NOT NULL, item_key TEXT NOT NULL,
  updated_at INTEGER NOT NULL, deleted INTEGER NOT NULL, seq INTEGER NOT NULL,
  kind TEXT, tmdb_id INTEGER, title TEXT, poster TEXT, backdrop TEXT, year INTEGER, overview TEXT,
  PRIMARY KEY (user_id, profile_id, item_key)
);
CREATE INDEX sync_my_list_seq ON sync_my_list(user_id, seq);

CREATE TABLE sync_title_alerts (
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  profile_id TEXT NOT NULL, item_key TEXT NOT NULL,
  updated_at INTEGER NOT NULL, deleted INTEGER NOT NULL, seq INTEGER NOT NULL,
  kind TEXT, tmdb_id INTEGER, title TEXT, image TEXT, told TEXT,
  PRIMARY KEY (user_id, profile_id, item_key)
);
CREATE INDEX sync_title_alerts_seq ON sync_title_alerts(user_id, seq);

-- Provider keys, sealed with AES-256-GCM under the VAULT_KEY secret; additional data "userId|service".
CREATE TABLE sealed_keys (
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  service TEXT NOT NULL,
  iv TEXT NOT NULL,
  ciphertext TEXT NOT NULL,
  updated_at INTEGER NOT NULL,
  PRIMARY KEY (user_id, service)
);
