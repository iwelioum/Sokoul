// Profiles, resume points, My List and title alerts: the PC server's `/api/sync` (Sync.kt), same format and rules.
// Last writer wins per item (a tie keeps the stored copy), deletions are tombstones, and every applied change takes the
// account's next sequence number so a device asks "what came after my cursor" without trusting clocks.
//
// D1 allows 50 queries per request: a push writes each table with one statement over `json_each`, inside one batch
// (a transaction), whatever the number of changes.

import { ApiError, Env } from './util';

export interface SyncChange {
  type: string; profile: string; key: string; updatedAt: number; deleted?: boolean; seq?: number;
  name?: string | null; avatar?: number | null; kids?: boolean | null; pinHash?: string | null; pinSalt?: string | null;
  kind?: string | null; tmdbId?: number | null; title?: string | null; image?: string | null;
  season?: number | null; episode?: number | null; positionMs?: number | null; durationMs?: number | null;
  finished?: boolean | null; subtitle?: string | null;
  poster?: string | null; backdrop?: string | null; year?: number | null; overview?: string | null;
  told?: string | null;
}

export const LIMITS = { maxChangesPerRequest: 1000, pageSize: 1000, maxItemsPerUser: 200_000, maxProfilesPerUser: 64, maxClockSkewMs: 60_000 };

type Kind = 'text' | 'int' | 'bool';
interface Column { field: keyof SyncChange; column: string; kind: Kind; fallback?: number }
interface Table { type: string; name: string; columns: Column[] }

const col = (field: keyof SyncChange, column: string, kind: Kind, fallback?: number): Column => ({ field, column, kind, fallback });

const TABLES: Table[] = [
  { type: 'profile', name: 'sync_profiles', columns: [
    col('name', 'name', 'text'), col('avatar', 'avatar', 'int', 0), col('kids', 'kids', 'bool', 0),
    col('pinHash', 'pin_hash', 'text'), col('pinSalt', 'pin_salt', 'text')] },
  { type: 'resume', name: 'sync_resume', columns: [
    col('kind', 'kind', 'text'), col('tmdbId', 'tmdb_id', 'int'), col('season', 'season', 'int'), col('episode', 'episode', 'int'),
    col('positionMs', 'position_ms', 'int', 0), col('durationMs', 'duration_ms', 'int', 0), col('finished', 'finished', 'bool', 0),
    col('title', 'title', 'text'), col('subtitle', 'subtitle', 'text'), col('image', 'image', 'text')] },
  { type: 'my_list', name: 'sync_my_list', columns: [
    col('kind', 'kind', 'text'), col('tmdbId', 'tmdb_id', 'int'), col('title', 'title', 'text'), col('poster', 'poster', 'text'),
    col('backdrop', 'backdrop', 'text'), col('year', 'year', 'int'), col('overview', 'overview', 'text')] },
  { type: 'title_alert', name: 'sync_title_alerts', columns: [
    col('kind', 'kind', 'text'), col('tmdbId', 'tmdb_id', 'int'), col('title', 'title', 'text'), col('image', 'image', 'text'),
    col('told', 'told', 'text')] },
];
const BY_TYPE = new Map(TABLES.map((t) => [t.type, t]));

const MAX = { id: 64, key: 200, name: 40, kind: 16, title: 300, url: 1000, overview: 4000, pin: 128, told: 32, avatar: 63 };

/** 400 `invalid_change` for anything outside the types, sizes and ranges the apps write (Sync.kt `validate`). */
export function validate(c: SyncChange): void {
  const check = (ok: boolean) => { if (!ok) throw new ApiError(400, 'invalid_change'); };
  const text = (v: unknown, max: number, required = false) =>
    check(v === undefined || v === null ? !required : typeof v === 'string' && v.length <= max && (!required || v.trim() !== ''));
  const int = (v: unknown, min = 0) => check(v === undefined || v === null || (Number.isSafeInteger(v) && (v as number) >= min));
  const bool = (v: unknown) => check(v === undefined || v === null || typeof v === 'boolean');
  check(c !== null && typeof c === 'object');
  check(typeof c.type === 'string' && BY_TYPE.has(c.type));
  text(c.profile, MAX.id, true);
  text(c.key, MAX.key, true);
  check(Number.isSafeInteger(c.updatedAt) && c.updatedAt > 0);
  bool(c.deleted);
  if (c.type === 'profile') check(c.key === c.profile);
  if (c.deleted) return;
  if (c.type === 'profile') {
    text(c.name, MAX.name, true);
    int(c.avatar);
    check((c.avatar ?? 0) <= MAX.avatar);
    bool(c.kids);
    text(c.pinHash, MAX.pin);
    text(c.pinSalt, MAX.id);
    return;
  }
  text(c.kind, MAX.kind, true);
  check(Number.isSafeInteger(c.tmdbId) && (c.tmdbId as number) >= 0);
  text(c.title, MAX.title); text(c.image, MAX.url); text(c.subtitle, MAX.title); text(c.poster, MAX.url);
  text(c.backdrop, MAX.url); text(c.overview, MAX.overview); text(c.told, MAX.told);
  int(c.season); int(c.episode); int(c.positionMs); int(c.durationMs); int(c.year, -9999); bool(c.finished);
  if (c.type === 'resume') check(typeof c.title === 'string');
}

function stored(column: Column, value: unknown): unknown {
  if (value === undefined || value === null) return column.fallback ?? null;
  return column.kind === 'bool' ? (value ? 1 : 0) : value;
}

export async function push(env: Env, userId: string, body: unknown, now: number) {
  const changes = (body as { changes?: unknown })?.changes;
  if (!Array.isArray(changes)) throw new ApiError(400, 'invalid_body');
  if (changes.length > LIMITS.maxChangesPerRequest) throw new ApiError(413, 'too_many_changes');
  changes.forEach((c) => validate(c as SyncChange));
  if (changes.length === 0) return { applied: 0, ignored: 0, cursor: await cursor(env, userId) };

  const ceiling = now + LIMITS.maxClockSkewMs;
  const groups = new Map<Table, object[]>();
  (changes as SyncChange[]).forEach((c, i) => {
    const table = BY_TYPE.get(c.type)!;
    const row: Record<string, unknown> = {
      i, profile: c.profile, key: c.key, at: Math.min(c.updatedAt, ceiling), deleted: c.deleted ? 1 : 0,
    };
    for (const column of table.columns) row[column.column] = c.deleted ? null : stored(column, c[column.field]);
    if (!groups.has(table)) groups.set(table, []);
    groups.get(table)!.push(row);
  });

  // Caps on new items: counted before writing (a concurrent push of the same account may pass a cap by one page).
  const counts = await env.DB.prepare(
    TABLES.map((t) => `SELECT COUNT(*) AS n FROM ${t.name} WHERE user_id = ?1`).join(' UNION ALL '),
  ).bind(userId).all<{ n: number }>();
  let items = counts.results.reduce((sum, r) => sum + r.n, 0);
  let profiles = counts.results[0].n;
  for (const [table, rows] of groups) {
    const fresh = await env.DB.prepare(
      `SELECT COUNT(DISTINCT json_extract(j.value, '$.profile') || char(0) || json_extract(j.value, '$.key')) AS n
       FROM json_each(?2) j LEFT JOIN ${table.name} t
         ON t.user_id = ?1 AND t.profile_id = json_extract(j.value, '$.profile') AND t.item_key = json_extract(j.value, '$.key')
       WHERE t.item_key IS NULL`,
    ).bind(userId, JSON.stringify(rows)).first<{ n: number }>();
    items += fresh?.n ?? 0;
    if (table.type === 'profile') profiles += fresh?.n ?? 0;
  }
  if (items > LIMITS.maxItemsPerUser) throw new ApiError(413, 'too_many_items');
  if (profiles > LIMITS.maxProfilesPerUser) throw new ApiError(413, 'too_many_profiles');

  // One transaction: reserve a block of sequence numbers, write each table, read the cursor back.
  const n = changes.length;
  const statements = [
    env.DB.prepare('INSERT INTO sync_cursor (user_id, seq) VALUES (?1, ?2) ON CONFLICT (user_id) DO UPDATE SET seq = seq + excluded.seq')
      .bind(userId, n),
  ];
  for (const [table, rows] of groups) {
    const names = ['user_id', 'profile_id', 'item_key', 'updated_at', 'deleted', 'seq', ...table.columns.map((c) => c.column)];
    const values = [
      '?1', "json_extract(j.value, '$.profile')", "json_extract(j.value, '$.key')", "json_extract(j.value, '$.at')",
      "json_extract(j.value, '$.deleted')", `(SELECT seq FROM sync_cursor WHERE user_id = ?1) - ${n} + 1 + json_extract(j.value, '$.i')`,
      ...table.columns.map((c) => `json_extract(j.value, '$.${c.column}')`),
    ];
    statements.push(env.DB.prepare(
      `INSERT INTO ${table.name} (${names.join(', ')}) SELECT ${values.join(', ')} FROM json_each(?2) j WHERE true
       ON CONFLICT (user_id, profile_id, item_key) DO UPDATE SET ${names.slice(3).map((c) => `${c} = excluded.${c}`).join(', ')}
       WHERE excluded.updated_at > ${table.name}.updated_at`,
    ).bind(userId, JSON.stringify(rows)));
  }
  statements.push(env.DB.prepare('SELECT seq FROM sync_cursor WHERE user_id = ?').bind(userId));
  const results = await env.DB.batch(statements);
  const applied = results.slice(1, -1).reduce((sum, r) => sum + (r.meta.changes ?? 0), 0);
  const last = (results[results.length - 1].results as { seq: number }[])[0];
  return { applied, ignored: n - applied, cursor: last?.seq ?? 0 };
}

async function cursor(env: Env, userId: string): Promise<number> {
  return (await env.DB.prepare('SELECT seq FROM sync_cursor WHERE user_id = ?').bind(userId).first<{ seq: number }>())?.seq ?? 0;
}

/** What changed for [userId] after [since], oldest first, one page at a time. */
export async function pull(env: Env, userId: string, sinceText: string | null) {
  const since = sinceText === null || sinceText === '' ? 0 : Number(sinceText);
  if (!Number.isSafeInteger(since) || since < 0) throw new ApiError(400, 'invalid_cursor');
  const current = await cursor(env, userId);
  // A cursor this account never gave (its database was replaced): the device starts again from 0.
  if (since > current) throw new ApiError(409, 'cursor_ahead');
  const rows: SyncChange[] = [];
  for (const table of TABLES) {
    const { results } = await env.DB.prepare(`SELECT * FROM ${table.name} WHERE user_id = ? AND seq > ? ORDER BY seq LIMIT ?`)
      .bind(userId, since, LIMITS.pageSize + 1).all<Record<string, any>>();
    for (const r of results) rows.push(read(table, r));
  }
  rows.sort((a, b) => a.seq! - b.seq!);
  const page = rows.slice(0, LIMITS.pageSize);
  return { changes: page, cursor: page.length ? page[page.length - 1].seq! : since, more: rows.length > LIMITS.pageSize };
}

function read(table: Table, r: Record<string, any>): SyncChange {
  const base: SyncChange = { type: table.type, profile: r.profile_id, key: r.item_key, updatedAt: r.updated_at, deleted: r.deleted === 1, seq: r.seq };
  if (base.deleted) return base;
  const out: Record<string, unknown> = { ...base };
  for (const c of table.columns) {
    const v = r[c.column];
    out[c.field] = v === null || v === undefined ? null : c.kind === 'bool' ? v === 1 : v;
  }
  return out as unknown as SyncChange;
}
