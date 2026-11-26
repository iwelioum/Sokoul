// Cloudflare Access assertions (the `Cf-Access-Jwt-Assertion` header): RS256 signature against the team's keys, then
// issuer, audience and expiry, as the PC server's AccessGate does. `/web/*` never trusts Access alone.

import { ApiError, Env, fromB64 } from './util';

export const ASSERTION_HEADER = 'cf-access-jwt-assertion';

interface Jwk { kid: string; kty: string; n: string; e: string; alg?: string }

let cached: { team: string; at: number; keys: Jwk[] } | null = null;
const KEYS_MAX_AGE_MS = 10 * 60_000;

/** Tests replace the fetch of the team's keys. */
export let fetchKeys = async (team: string): Promise<Jwk[]> => {
  const r = await fetch(`https://${team}/cdn-cgi/access/certs`);
  if (!r.ok) throw new ApiError(503, 'access_keys_unavailable');
  const body = (await r.json()) as { keys?: Jwk[] };
  return body.keys ?? [];
};

export function setFetchKeys(f: typeof fetchKeys): void {
  fetchKeys = f;
  cached = null;
}

async function keys(team: string, now: number, refresh: boolean): Promise<Jwk[]> {
  if (!refresh && cached && cached.team === team && now - cached.at < KEYS_MAX_AGE_MS) return cached.keys;
  cached = { team, at: now, keys: await fetchKeys(team) };
  return cached.keys;
}

function part(text: string): any {
  const bytes = fromB64(text);
  if (!bytes) throw new ApiError(401, 'access_invalid');
  try {
    return JSON.parse(new TextDecoder().decode(bytes));
  } catch {
    throw new ApiError(401, 'access_invalid');
  }
}

/** The verified e-mail of the request's Access assertion; 401 when it is missing or does not check out. */
export async function accessEmail(request: Request, env: Env, now = Date.now()): Promise<string> {
  if (!env.ACCESS_TEAM_DOMAIN || !env.ACCESS_AUD) throw new ApiError(503, 'access_not_configured');
  const token = request.headers.get(ASSERTION_HEADER);
  if (!token) throw new ApiError(401, 'access_required');
  const pieces = token.split('.');
  if (pieces.length !== 3) throw new ApiError(401, 'access_invalid');
  const header = part(pieces[0]);
  const claims = part(pieces[1]);
  if (header.alg !== 'RS256' || typeof header.kid !== 'string') throw new ApiError(401, 'access_invalid');

  let key = (await keys(env.ACCESS_TEAM_DOMAIN, now, false)).find((k) => k.kid === header.kid);
  // Access rotates its keys: an unknown kid reloads them once.
  if (!key) key = (await keys(env.ACCESS_TEAM_DOMAIN, now, true)).find((k) => k.kid === header.kid);
  if (!key || key.kty !== 'RSA') throw new ApiError(401, 'access_invalid');

  const publicKey = await crypto.subtle.importKey(
    'jwk', { kty: 'RSA', n: key.n, e: key.e, alg: 'RS256', ext: true },
    { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, false, ['verify'],
  );
  const signature = fromB64(pieces[2]);
  const signed = new TextEncoder().encode(`${pieces[0]}.${pieces[1]}`);
  if (!signature || !(await crypto.subtle.verify('RSASSA-PKCS1-v1_5', publicKey, signature, signed))) {
    throw new ApiError(401, 'access_invalid');
  }

  const audiences = Array.isArray(claims.aud) ? claims.aud : [claims.aud];
  if (claims.iss !== `https://${env.ACCESS_TEAM_DOMAIN}`) throw new ApiError(401, 'access_invalid');
  if (!audiences.includes(env.ACCESS_AUD)) throw new ApiError(401, 'access_invalid');
  if (typeof claims.exp !== 'number' || claims.exp * 1000 <= now) throw new ApiError(401, 'access_expired');
  if (typeof claims.email !== 'string' || !claims.email.includes('@')) throw new ApiError(401, 'access_invalid');
  return claims.email.trim().toLowerCase();
}
