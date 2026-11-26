"""Copies the owner's account from the PC server's database to the account cloud (openspec/changes/cloud-accounts).

Reads sokoul-server.db read-only and writes a SQL file for `wrangler d1 execute sokoul-accounts --file <out>`:
the owner (same id, so every synced row keeps its owner), profiles, resume points, My List, title alerts and the
sync cursor. Members are not copied: the PC knows them by name, the cloud by their Access e-mail; they sign in once
and link their devices again. Keys are not copied either: they are sealed under the PC's vault key, and each device
sends its own typed keys to the cloud at its first sync.

Nothing is printed but counts.

Usage:
    python tools/export-cloud.py --owner-email you@example.com --out cloud-import.sql [--db path/to/sokoul-server.db]
"""
import argparse
import os
import sqlite3
import sys

SYNC_TABLES = {
    "sync_profiles": ["name", "avatar", "kids", "pin_hash", "pin_salt"],
    "sync_resume": ["kind", "tmdb_id", "season", "episode", "position_ms", "duration_ms", "finished", "title", "subtitle", "image"],
    "sync_my_list": ["kind", "tmdb_id", "title", "poster", "backdrop", "year", "overview"],
    "sync_title_alerts": ["kind", "tmdb_id", "title", "image", "told"],
}
BASE = ["user_id", "profile_id", "item_key", "updated_at", "deleted", "seq"]


def literal(value):
    if value is None:
        return "NULL"
    if isinstance(value, (int, float)):
        return str(int(value)) if float(value).is_integer() else repr(value)
    if isinstance(value, bytes):
        return "X'" + value.hex() + "'"
    return "'" + str(value).replace("'", "''") + "'"


def main():
    default_db = os.path.join(os.environ.get("LOCALAPPDATA", ""), "SokoulServer", "sokoul-server.db")
    p = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    p.add_argument("--db", default=default_db)
    p.add_argument("--owner-email", required=True)
    p.add_argument("--out", required=True)
    a = p.parse_args()

    email = a.owner_email.strip().lower()
    if "@" not in email:
        sys.exit("--owner-email is not an e-mail address")
    if not os.path.exists(a.db):
        sys.exit(f"database not found: {a.db}")

    # Read-only: the running server's file is never written.
    con = sqlite3.connect(f"file:{a.db}?mode=ro", uri=True)
    owner = con.execute("SELECT id, name, created_at FROM users WHERE role = 'owner'").fetchone()
    if owner is None:
        sys.exit("no owner in this database")
    owner_id, owner_name, created_at = owner

    lines = [
        "-- Sokoul: the owner's account copied from the PC server (tools/export-cloud.py).",
        "-- Import into an empty cloud database, right after the migrations.",
        f"INSERT INTO users (id, email, name, role, created_at) VALUES ({literal(owner_id)}, {literal(email)}, "
        f"{literal(owner_name)}, 'owner', {literal(created_at)});",
    ]
    counts = {}
    cursor = con.execute("SELECT seq FROM sync_cursor WHERE user_id = ?", (owner_id,)).fetchone()
    if cursor:
        lines.append(f"INSERT INTO sync_cursor (user_id, seq) VALUES ({literal(owner_id)}, {literal(cursor[0])});")
    for table, columns in SYNC_TABLES.items():
        names = BASE + columns
        rows = con.execute(f"SELECT {', '.join(names)} FROM {table} WHERE user_id = ? ORDER BY seq", (owner_id,)).fetchall()
        counts[table] = len(rows)
        for row in rows:
            lines.append(f"INSERT INTO {table} ({', '.join(names)}) VALUES ({', '.join(literal(v) for v in row)});")
    con.close()

    with open(a.out, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines) + "\n")
    summary = ", ".join(f"{t.removeprefix('sync_')}={n}" for t, n in counts.items())
    print(f"owner + {summary}, cursor={'yes' if cursor else 'no'} -> {a.out}")


if __name__ == "__main__":
    main()
