// Each user's provider keys, sealed with AES-256-GCM under the VAULT_KEY secret with "userId|service" as additional
// data (a row copied to another user or service does not open). Returned only to the user's own sessions, so a key
// follows its owner to each new device (owner decision 2026-11-26). Nothing here logs a value.

import { ApiError, Env, b64, fromB64, randomBytes } from './util';

/** The PC server's Vault.SERVICES (ServiceCheck.SERVICES minus tvmaze, plus iptv). */
export const SERVICES = new Set(['tmdb', 'realdebrid', 'omdb', 'fanart', 'tvdb', 'watchmode', 'tastedive', 'motn', 'opensubtitles', 'subdl', 'footballdata', 'apifootball', 'scorebat', 'iptv']);
const MAX_KEY = 256;
const MAX_IPTV = 2048;

let cachedKey: { raw: string; key: CryptoKey } | null = null;

async function vaultKey(env: Env): Promise<CryptoKey> {
  if (cachedKey && cachedKey.raw === env.VAULT_KEY) return cachedKey.key;
  const raw = env.VAULT_KEY ? fromB64(env.VAULT_KEY) : null;
  if (!raw || raw.length !== 32) throw new ApiError(503, 'vault_not_configured');
  const key = await crypto.subtle.importKey('raw', raw, 'AES-GCM', false, ['encrypt', 'decrypt']);
  cachedKey = { raw: env.VAULT_KEY, key };
  return key;
}

const ad = (userId: string, service: string) => new TextEncoder().encode(`${userId}|${service}`);

export function cleanValue(service: string, value: unknown): string {
  if (!SERVICES.has(service)) throw new ApiError(404, 'unknown_service');
  const v = typeof value === 'string' ? value.trim() : '';
  if (!v || v.length > (service === 'iptv' ? MAX_IPTV : MAX_KEY) || /[\u0000-\u001f\u007f]/.test(v)) throw new ApiError(400, 'invalid_key');
  return v;
}

export async function put(env: Env, userId: string, service: string, value: unknown, now: number): Promise<void> {
  const clean = cleanValue(service, value);
  const iv = randomBytes(12);
  const sealed = new Uint8Array(await crypto.subtle.encrypt(
    { name: 'AES-GCM', iv, additionalData: ad(userId, service) }, await vaultKey(env), new TextEncoder().encode(clean),
  ));
  await env.DB.prepare(
    'INSERT INTO sealed_keys (user_id, service, iv, ciphertext, updated_at) VALUES (?, ?, ?, ?, ?) ' +
      'ON CONFLICT (user_id, service) DO UPDATE SET iv = excluded.iv, ciphertext = excluded.ciphertext, updated_at = excluded.updated_at',
  ).bind(userId, service, b64(iv), b64(sealed), now).run();
}

export async function remove(env: Env, userId: string, service: string): Promise<void> {
  if (!SERVICES.has(service)) throw new ApiError(404, 'unknown_service');
  await env.DB.prepare('DELETE FROM sealed_keys WHERE user_id = ? AND service = ?').bind(userId, service).run();
}

/** Which services have a key, and when it changed: for a browser, which never needs the values. */
export async function states(env: Env, userId: string) {
  const { results } = await env.DB.prepare('SELECT service, updated_at FROM sealed_keys WHERE user_id = ? ORDER BY service')
    .bind(userId).all<{ service: string; updated_at: number }>();
  return { services: [...SERVICES], saved: results.map((r) => ({ service: r.service, updatedAt: r.updated_at })) };
}

/** Every key of [userId] in clear, for that user's own device. A row that does not open is skipped. */
export async function all(env: Env, userId: string) {
  const { results } = await env.DB.prepare('SELECT service, iv, ciphertext, updated_at FROM sealed_keys WHERE user_id = ?')
    .bind(userId).all<{ service: string; iv: string; ciphertext: string; updated_at: number }>();
  const key = await vaultKey(env);
  const keys: Record<string, { value: string; updatedAt: number }> = {};
  for (const r of results) {
    const iv = fromB64(r.iv);
    const data = fromB64(r.ciphertext);
    if (!iv || !data) continue;
    try {
      const plain = await crypto.subtle.decrypt({ name: 'AES-GCM', iv, additionalData: ad(userId, r.service) }, key, data);
      keys[r.service] = { value: new TextDecoder().decode(plain), updatedAt: r.updated_at };
    } catch {
      // Sealed under another VAULT_KEY or for another account: never answered.
    }
  }
  return keys;
}
