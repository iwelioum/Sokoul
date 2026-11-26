-- Who may use each streaming site whose rights are not established (same rule as the PC server's provider_policy).
-- No row = 'owner': a site reaches members only when the owner opens it to them.
CREATE TABLE provider_policy (
  provider TEXT PRIMARY KEY,
  access TEXT NOT NULL CHECK (access IN ('off', 'owner', 'all')),
  updated_at INTEGER NOT NULL
);
