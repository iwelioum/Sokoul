// Accounts, sessions (one per device or browser), invites by e-mail, members, and linking a device by code.

import { ApiError, Env, b64url, cleanDeviceName, code, formatCode, fromB64, isEmail, newId, normalizeCode, randomBytes, sha256 } from './util';

export type Role = 'owner' | 'member';
export interface User { id: string; email: string; name: string | null; role: Role }
export interface Principal { userId: string; role: Role; name: string | null; sessionId: string; kind: 'device' | 'browser' }

export const SESSION_DAYS = 90;
const DAY_MS = 86_400_000;
export const INVITE_DAYS = 7;
export const LINK = { deviceCodeBytes: 32, userCodeLength: 8, ttlSeconds: 600, intervalSeconds: 3, maxPending: 20 };

export function meBody(u: { id: string; name: string | null; role: Role }) {
  // The apps read the name as text: never null (an imported account may have none).
  return { id: u.id, name: u.name ?? 'Sokoul', role: u.role };
}

/**
 * The account of a verified Access e-mail. The configured owner e-mail becomes the owner on first sign-in; an invited
 * e-mail becomes a member and its invite is used up; anyone else is refused.
 */
export async function userForEmail(env: Env, email: string, now: number): Promise<User> {
  const found = await env.DB.prepare('SELECT id, email, name, role FROM users WHERE email = ?').bind(email).first<User>();
  if (found) return found;
  const owner = env.OWNER_EMAIL.trim().toLowerCase();
  const hasOwner = await env.DB.prepare("SELECT 1 FROM users WHERE role = 'owner'").first();
  let role: Role;
  if (owner && email === owner && !hasOwner) {
    role = 'owner';
  } else {
    const invite = await env.DB.prepare('SELECT expires_at FROM invites WHERE email = ?').bind(email).first<{ expires_at: number }>();
    if (!invite || invite.expires_at <= now) throw new ApiError(403, 'not_invited');
    role = 'member';
  }
  const id = newId();
  // A first name from the e-mail ("sam" for sam@…): the apps need one; the person can change it in the console.
  const name = email.split('@')[0].slice(0, 40) || 'Sokoul';
  await env.DB.batch([
    env.DB.prepare('INSERT INTO users (id, email, name, role, created_at) VALUES (?, ?, ?, ?, ?)').bind(id, email, name, role, now),
    env.DB.prepare('DELETE FROM invites WHERE email = ?').bind(email),
  ]);
  return { id, email, name, role };
}

/** A new session for [userId]; the token is returned once and only its hash is kept. */
export async function createSession(env: Env, userId: string, deviceName: string, now: number, kind: 'device' | 'browser') {
  const token = b64url(randomBytes(32));
  const id = newId();
  await env.DB.prepare(
    'INSERT INTO sessions (id, user_id, token_hash, device_name, kind, created_at, last_used_at, expires_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)',
  ).bind(id, userId, await sha256(token), cleanDeviceName(deviceName), kind, now, now, now + SESSION_DAYS * DAY_MS).run();
  return { token, sessionId: id };
}

/** The caller of an `Authorization: Bearer` request; 401 `unauthorized` otherwise. Sliding expiry. */
export async function principal(request: Request, env: Env, now: number): Promise<Principal> {
  const header = request.headers.get('authorization') ?? '';
  const m = /^Bearer ([A-Za-z0-9_-]{20,100})$/.exec(header);
  if (!m) throw new ApiError(401, 'unauthorized');
  const row = await env.DB.prepare(
    'SELECT s.id, s.user_id, s.kind, s.last_used_at, s.expires_at, u.role, u.name FROM sessions s JOIN users u ON u.id = s.user_id WHERE s.token_hash = ?',
  ).bind(await sha256(m[1])).first<{ id: string; user_id: string; kind: 'device' | 'browser'; last_used_at: number; expires_at: number; role: Role; name: string | null }>();
  if (!row || row.expires_at <= now) throw new ApiError(401, 'unauthorized');
  // One write an hour at most per device keeps the daily write budget small.
  if (now - row.last_used_at > 3_600_000) {
    await env.DB.prepare('UPDATE sessions SET last_used_at = ?, expires_at = ? WHERE id = ?')
      .bind(now, now + SESSION_DAYS * DAY_MS, row.id).run();
  }
  return { userId: row.user_id, role: row.role, name: row.name, sessionId: row.id, kind: row.kind };
}

export function requireOwner(p: Principal): void {
  if (p.role !== 'owner') throw new ApiError(403, 'owner_only');
}

export async function setName(env: Env, p: Principal, name: unknown): Promise<void> {
  const clean = typeof name === 'string' ? name.replace(/[\u0000-\u001f\u007f]/g, '').trim() : '';
  if (!clean || clean.length > 40) throw new ApiError(400, 'invalid_name');
  await env.DB.prepare('UPDATE users SET name = ? WHERE id = ?').bind(clean, p.userId).run();
}

export async function listSessions(env: Env, p: Principal) {
  const { results } = await env.DB.prepare(
    'SELECT id, device_name, created_at, last_used_at FROM sessions WHERE user_id = ? ORDER BY last_used_at DESC',
  ).bind(p.userId).all<{ id: string; device_name: string; created_at: number; last_used_at: number }>();
  return results.map((r) => ({ id: r.id, deviceName: r.device_name, createdAt: r.created_at, lastUsedAt: r.last_used_at, current: r.id === p.sessionId }));
}

/** Revokes one of the caller's own sessions (a device they no longer trust). */
export async function revokeSession(env: Env, p: Principal, id: string): Promise<void> {
  const r = await env.DB.prepare('DELETE FROM sessions WHERE id = ? AND user_id = ?').bind(id, p.userId).run();
  if (!r.meta.changes) throw new ApiError(404, 'not_found');
}

// --- invites and members (owner) -------------------------------------------------------------------------------

export async function invite(env: Env, p: Principal, email: unknown, now: number) {
  requireOwner(p);
  if (!isEmail(email)) throw new ApiError(400, 'invalid_email');
  const clean = email.trim().toLowerCase();
  if (await env.DB.prepare('SELECT 1 FROM users WHERE email = ?').bind(clean).first()) throw new ApiError(409, 'already_member');
  const expiresAt = now + INVITE_DAYS * DAY_MS;
  await env.DB.prepare(
    'INSERT INTO invites (email, invited_by, created_at, expires_at) VALUES (?, ?, ?, ?) ' +
      'ON CONFLICT (email) DO UPDATE SET invited_by = excluded.invited_by, created_at = excluded.created_at, expires_at = excluded.expires_at',
  ).bind(clean, p.userId, now, expiresAt).run();
  return { email: clean, expiresAt };
}

export async function listInvites(env: Env, p: Principal, now: number) {
  requireOwner(p);
  const { results } = await env.DB.prepare('SELECT email, created_at, expires_at FROM invites WHERE expires_at > ? ORDER BY created_at DESC')
    .bind(now).all<{ email: string; created_at: number; expires_at: number }>();
  return results.map((r) => ({ email: r.email, createdAt: r.created_at, expiresAt: r.expires_at }));
}

export async function deleteInvite(env: Env, p: Principal, email: string): Promise<void> {
  requireOwner(p);
  await env.DB.prepare('DELETE FROM invites WHERE email = ?').bind(email.trim().toLowerCase()).run();
}

export async function listMembers(env: Env, p: Principal) {
  requireOwner(p);
  const { results } = await env.DB.prepare(
    'SELECT u.id, u.email, u.name, u.role, u.created_at, (SELECT COUNT(*) FROM sessions s WHERE s.user_id = u.id) AS devices FROM users u ORDER BY u.created_at',
  ).all<{ id: string; email: string; name: string | null; role: Role; created_at: number; devices: number }>();
  return results.map((r) => ({ id: r.id, email: r.email, name: r.name, role: r.role, createdAt: r.created_at, devices: r.devices }));
}

/** Removes a member with everything they own (sessions, history, keys): foreign keys cascade. */
export async function removeMember(env: Env, p: Principal, id: string): Promise<void> {
  requireOwner(p);
  if (id === p.userId) throw new ApiError(400, 'cannot_remove_self');
  const tables = ['sessions', 'device_links', 'sync_cursor', 'sync_profiles', 'sync_resume', 'sync_my_list', 'sync_title_alerts', 'sealed_keys'];
  const results = await env.DB.batch([
    // D1 enforces foreign keys, but an explicit delete keeps this independent of that setting.
    ...tables.map((t) => env.DB.prepare(`DELETE FROM ${t} WHERE ${t === 'device_links' ? 'confirmed_by' : 'user_id'} = ?`).bind(id)),
    env.DB.prepare("DELETE FROM users WHERE id = ? AND role = 'member'").bind(id),
  ]);
  if (!results[results.length - 1].meta.changes) throw new ApiError(404, 'not_found');
}

// --- linking a device by code (OAuth device flow, as the PC server's DeviceLinks) ---------------------------------

export async function linkStart(env: Env, deviceName: unknown, now: number) {
  await env.DB.prepare('DELETE FROM device_links WHERE expires_at <= ?').bind(now).run();
  const pending = await env.DB.prepare('SELECT COUNT(*) AS n FROM device_links WHERE consumed_at IS NULL').first<{ n: number }>();
  if ((pending?.n ?? 0) >= LINK.maxPending) throw new ApiError(429, 'too_many_links');
  const deviceCode = randomBytes(LINK.deviceCodeBytes);
  const userCode = code(LINK.userCodeLength);
  await env.DB.prepare(
    'INSERT INTO device_links (id, device_code_hash, user_code_hash, device_name, created_at, expires_at) VALUES (?, ?, ?, ?, ?, ?)',
  ).bind(newId(), await sha256(deviceCode), await sha256(userCode), cleanDeviceName(deviceName), now, now + LINK.ttlSeconds * 1000).run();
  const shown = formatCode(userCode);
  return {
    deviceCode: b64url(deviceCode), userCode: shown, verifyPath: `/web/link?code=${shown}`,
    expiresIn: LINK.ttlSeconds, interval: LINK.intervalSeconds,
  };
}

/** Binds a live link to the caller. Returns the device's name. */
export async function linkConfirm(env: Env, userId: string, userCode: unknown, now: number): Promise<string> {
  const bare = typeof userCode === 'string' ? normalizeCode(userCode, LINK.userCodeLength) : null;
  if (!bare) throw new ApiError(404, 'invalid_code');
  const row = await env.DB.prepare(
    'SELECT id, device_name FROM device_links WHERE user_code_hash = ? AND confirmed_by IS NULL AND consumed_at IS NULL AND expires_at > ?',
  ).bind(await sha256(bare), now).first<{ id: string; device_name: string }>();
  if (!row) throw new ApiError(404, 'invalid_code');
  const r = await env.DB.prepare('UPDATE device_links SET confirmed_by = ?, confirmed_at = ? WHERE id = ? AND confirmed_by IS NULL')
    .bind(userId, now, row.id).run();
  if (!r.meta.changes) throw new ApiError(404, 'invalid_code');
  return row.device_name;
}

export type PollResult =
  | { state: 'pending' } | { state: 'expired' } | { state: 'slow_down' }
  | { state: 'linked'; token: string; sessionId: string; user: User };

export async function linkPoll(env: Env, deviceCode: unknown, now: number): Promise<PollResult> {
  const raw = typeof deviceCode === 'string' ? fromB64(deviceCode) : null;
  if (!raw || raw.length !== LINK.deviceCodeBytes) return { state: 'expired' };
  const row = await env.DB.prepare(
    'SELECT id, device_name, expires_at, last_poll_at, confirmed_by, consumed_at FROM device_links WHERE device_code_hash = ?',
  ).bind(await sha256(raw)).first<{ id: string; device_name: string; expires_at: number; last_poll_at: number | null; confirmed_by: string | null; consumed_at: number | null }>();
  if (!row || row.consumed_at !== null || row.expires_at <= now) return { state: 'expired' };
  if (row.last_poll_at !== null && now - row.last_poll_at < LINK.intervalSeconds * 1000) return { state: 'slow_down' };
  await env.DB.prepare('UPDATE device_links SET last_poll_at = ? WHERE id = ?').bind(now, row.id).run();
  if (!row.confirmed_by) return { state: 'pending' };
  // Claim once: a second poll racing this one finds it consumed.
  const claimed = await env.DB.prepare('UPDATE device_links SET consumed_at = ? WHERE id = ? AND consumed_at IS NULL').bind(now, row.id).run();
  if (claimed.meta.changes !== 1) return { state: 'expired' };
  const user = await env.DB.prepare('SELECT id, email, name, role FROM users WHERE id = ?').bind(row.confirmed_by).first<User>();
  if (!user) return { state: 'expired' };
  const session = await createSession(env, user.id, row.device_name, now, 'device');
  return { state: 'linked', ...session, user };
}
