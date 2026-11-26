import { env } from 'cloudflare:test';
import { setFetchKeys } from '../src/access';
import { route } from '../src/index';
import { b64url } from '../src/util';

export const NOW = Date.UTC(2026, 10, 26, 12);
export const E = env as any;

let keyPair: CryptoKeyPair | null = null;

/** A test Access team: its RSA key signs assertions, and the Worker's key fetch returns its public half. */
async function team(): Promise<CryptoKeyPair> {
  if (keyPair) return keyPair;
  keyPair = (await crypto.subtle.generateKey(
    { name: 'RSASSA-PKCS1-v1_5', modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: 'SHA-256' },
    true, ['sign', 'verify'],
  )) as CryptoKeyPair;
  const jwk = (await crypto.subtle.exportKey('jwk', keyPair.publicKey)) as JsonWebKey;
  setFetchKeys(async () => [{ kid: 'k1', kty: 'RSA', n: jwk.n!, e: jwk.e! }]);
  return keyPair;
}

const enc = (o: object) => b64url(new TextEncoder().encode(JSON.stringify(o)));

export async function assertion(email: string, claims: Record<string, unknown> = {}, kid = 'k1'): Promise<string> {
  const { privateKey } = await team();
  const body = `${enc({ alg: 'RS256', kid })}.${enc({
    iss: 'https://team.cloudflareaccess.com', aud: ['aud-1'], exp: Math.floor(NOW / 1000) + 600, email, ...claims,
  })}`;
  const sig = new Uint8Array(await crypto.subtle.sign('RSASSA-PKCS1-v1_5', privateKey, new TextEncoder().encode(body)));
  return `${body}.${b64url(sig)}`;
}

export interface Call { status: number; body: any }

export async function call(method: string, path: string, opts: { token?: string; access?: string; body?: unknown; now?: number } = {}): Promise<Call> {
  const headers: Record<string, string> = { 'content-type': 'application/json' };
  if (opts.token) headers.authorization = `Bearer ${opts.token}`;
  if (opts.access) headers['cf-access-jwt-assertion'] = opts.access;
  const request = new Request(`https://account.example${path}`, {
    method, headers, body: opts.body === undefined ? undefined : JSON.stringify(opts.body),
  });
  let response: Response;
  try {
    response = await route(request, E, opts.now ?? NOW);
  } catch (e: any) {
    if (e?.status) return { status: e.status, body: { error: e.code } };
    throw e;
  }
  const text = await response.text();
  return { status: response.status, body: text ? (text.startsWith('<') ? text : JSON.parse(text)) : null };
}

/** A browser session for [email] through the Access door. */
export async function webSession(email: string): Promise<string> {
  const r = await call('POST', '/web/session', { access: await assertion(email), body: { deviceName: 'Test browser' } });
  if (r.status !== 200) throw new Error(`web session for ${email}: ${r.status} ${JSON.stringify(r.body)}`);
  return r.body.token;
}

export async function ownerAndMember(): Promise<{ owner: string; member: string }> {
  const owner = await webSession('owner@example.com');
  const invited = await call('POST', '/api/invites', { token: owner, body: { email: 'sam@example.com' } });
  // Storage may be shared between tests of a file: an existing member is fine.
  if (invited.status !== 201 && invited.body?.error !== 'already_member') throw new Error(`invite: ${invited.status}`);
  return { owner, member: await webSession('sam@example.com') };
}

/** A device linked by code to [email]'s account: the only kind of session that reads key values. */
export async function linkedDevice(email: string, name = 'Test TV'): Promise<string> {
  const web = await webSession(email);
  const start = await call('POST', '/api/link/start', { body: { deviceName: name } });
  await call('POST', '/api/link/confirm', { token: web, body: { userCode: start.body.userCode } });
  const linked = await call('POST', '/api/link/poll', { body: { deviceCode: start.body.deviceCode } });
  if (linked.status !== 200) throw new Error(`link: ${linked.status}`);
  return linked.body.token;
}
