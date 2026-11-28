// Small shared helpers: errors, JSON answers, random values, hashing, base64.

export interface Env {
  DB: D1Database;
  /** 32 random bytes, base64. Seals provider keys. Set with `wrangler secret put VAULT_KEY`. */
  VAULT_KEY: string;
  /** `team.cloudflareaccess.com`: the Access team whose assertions `/web/*` accepts. */
  ACCESS_TEAM_DOMAIN: string;
  /** The Access application's audience tag. */
  ACCESS_AUD: string;
  /** The e-mail that becomes the owner on first sign-in. */
  OWNER_EMAIL: string;
  /** The shared TMDB catalogue key for the web client (openspec web-online). Set with `wrangler secret put TMDB_KEY`. */
  TMDB_KEY?: string;
  /** MangaDex scanlation group UUIDs excluded after removal requests; comma-separated public IDs. */
  MANGADEX_BLOCKED_GROUPS?: string;
  /** The deployed static files (site/), where the signed updates are (openspec/changes/forced-updates). */
  ASSETS?: Fetcher;
  /** The watch party rooms (party.ts), one Durable Object. */
  PARTIES?: DurableObjectNamespace;
  /** Tests only: a stand-in for the update files. */
  UPDATES?: import('./updates').UpdateStore;
}

/** An answer with a stable error code, as the PC server gives (`{"error": "..."}`). */
export class ApiError extends Error {
  constructor(readonly status: number, readonly code: string, readonly retryAfter?: number) {
    super(code);
  }
}

export function json(body: unknown, status = 200, headers: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store', ...headers },
  });
}

export function noContent(): Response {
  return new Response(null, { status: 204, headers: { 'cache-control': 'no-store' } });
}

export function errorResponse(e: ApiError): Response {
  return json({ error: e.code }, e.status, e.retryAfter ? { 'retry-after': String(e.retryAfter) } : {});
}

/** Reads a JSON body of at most [maxBytes]; 400 `invalid_body` otherwise. */
export async function readJson<T>(request: Request, maxBytes = 64 * 1024): Promise<T> {
  const text = await request.text();
  if (text.length > maxBytes) throw new ApiError(413, 'body_too_large');
  try {
    const value = JSON.parse(text);
    if (value === null || typeof value !== 'object') throw new Error('not an object');
    return value as T;
  } catch {
    throw new ApiError(400, 'invalid_body');
  }
}

export function randomBytes(n: number): Uint8Array {
  return crypto.getRandomValues(new Uint8Array(n));
}

export function b64url(bytes: Uint8Array): string {
  return b64(bytes).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

export function b64(bytes: Uint8Array): string {
  let s = '';
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s);
}

export function fromB64(text: string): Uint8Array | null {
  try {
    const s = atob(text.replace(/-/g, '+').replace(/_/g, '/') + '==='.slice((text.length + 3) % 4));
    return Uint8Array.from(s, (c) => c.charCodeAt(0));
  } catch {
    return null;
  }
}

export async function sha256(input: string | Uint8Array): Promise<string> {
  const data = typeof input === 'string' ? new TextEncoder().encode(input) : input;
  const digest = new Uint8Array(await crypto.subtle.digest('SHA-256', data));
  return [...digest].map((b) => b.toString(16).padStart(2, '0')).join('');
}

export function newId(): string {
  return crypto.randomUUID();
}

/** The PC server's code alphabet: no vowels (no words), no 0/O/1/I. */
export const CODE_ALPHABET = 'BCDFGHJKLMNPQRSTVWXZ23456789';

/** [length] characters from [CODE_ALPHABET], uniformly drawn (rejection sampling). */
export function code(length: number): string {
  let out = '';
  const limit = 256 - (256 % CODE_ALPHABET.length);
  while (out.length < length) {
    for (const b of randomBytes(length * 2)) {
      if (b < limit && out.length < length) out += CODE_ALPHABET[b % CODE_ALPHABET.length];
    }
  }
  return out;
}

/** `ABCDEFGH` → `ABCD-EFGH`. */
export function formatCode(c: string): string {
  return c.match(/.{1,4}/g)!.join('-');
}

/** What a person typed back to the bare code, or null. */
export function normalizeCode(input: string, length: number): string | null {
  const bare = input.toUpperCase().replace(/[-\s]/g, '');
  return bare.length === length && [...bare].every((c) => CODE_ALPHABET.includes(c)) ? bare : null;
}

/** A device name without control characters, at most 60 characters. */
export function cleanDeviceName(name: unknown): string {
  const s = typeof name === 'string' ? name.replace(/[\u0000-\u001f\u007f]/g, '').trim().slice(0, 60) : '';
  return s || 'Unknown device';
}

export function isEmail(value: unknown): value is string {
  return typeof value === 'string' && value.length <= 254 && /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value);
}
