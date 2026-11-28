// Sokoul account cloud (openspec/changes/cloud-accounts): accounts, devices, sync and sealed keys.
//
// Two doors:
// - `/web/*` sits behind Cloudflare Access; the Worker checks the Access assertion itself and turns the verified
//   e-mail into a browser session (`POST /web/session`) or confirms a device code (`/web/link`).
// - `/api/*` takes a bearer session token, from a browser session or a linked device. Access bypasses these paths;
//   the token is the lock.
// No route fetches, relays or unlocks video, nor calls Real-Debrid or an IPTV provider.

import { accessEmail } from './access';
import * as accounts from './accounts';
import * as providers from './providers';
import * as keys from './keys';
import * as sync from './sync';
import { linkPage } from './page';
import { catalogRoute } from './catalog';
import * as updates from './updates';
import { calendar } from './football';
import { ApiError, Env, errorResponse, json, noContent, readJson } from './util';
import { PARTY_TOKEN_HEADER } from './party';

export { Parties } from './party';

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    try {
      return await route(request, env, Date.now());
    } catch (e) {
      if (e instanceof ApiError) return errorResponse(e);
      // No detail leaves: it could hold a value from the request.
      console.error('sokoul-cloud: unexpected error', e instanceof Error ? e.name : 'unknown');
      return json({ error: 'internal' }, 500, { 'sokoul-api': String(API_VERSION) });
    }
  },
};

/** The API this Worker speaks, as the PC server (openspec/changes/resilience): sent on every answer. */
export const API_VERSION = 1;
const MIN_CLIENT_API = 1;

export async function route(request: Request, env: Env, now: number): Promise<Response> {
  let response: Response;
  const asked = request.headers.get('sokoul-api');
  if (asked !== null && (Number.parseInt(asked.trim(), 10) || 0) < MIN_CLIENT_API) {
    response = json({ error: 'client_too_old' }, 426);
  } else {
    try {
      response = await handle(request, env, now);
    } catch (e) {
      if (!(e instanceof ApiError)) throw e;
      response = errorResponse(e);
    }
  }
  // A socket upgrade (watch party) goes back as it is: rebuilding it would drop the socket.
  if (response.status === 101) return response;
  const headers = new Headers(response.headers);
  headers.set('sokoul-api', String(API_VERSION));
  return new Response(response.body, { status: response.status, statusText: response.statusText, headers });
}

async function handle(request: Request, env: Env, now: number): Promise<Response> {
  const url = new URL(request.url);
  const path = url.pathname;
  const method = request.method;

  // The update files are read by the routes below, after the session door; never served as they are.
  if (path.startsWith('/_updates/')) throw new ApiError(404, 'not_found');

  if (path === '/health' && method === 'GET') {
    // D1 answers, or the account cloud says it is degraded (503) so a monitor can see it.
    let ok = false;
    try { ok = (await env.DB.prepare('SELECT 1 AS one').first<{ one: number }>())?.one === 1; } catch { ok = false; }
    return json({ status: ok ? 'ok' : 'degraded', service: 'sokoul-cloud', passwords: false, api: API_VERSION }, ok ? 200 : 503);
  }

  // --- Access door ------------------------------------------------------------------------------------------------
  if (path === '/web/link' && method === 'GET') {
    await accessEmail(request, env, now);
    return linkPage(url.searchParams.get('code') ?? '');
  }
  if (path === '/web/session' && method === 'POST') {
    const email = await accessEmail(request, env, now);
    const user = await accounts.userForEmail(env, email, now);
    const current = await accounts.principal(request, env, now).catch((error) => {
      if (error instanceof ApiError && error.status === 401) return null;
      throw error;
    });
    if (current?.kind === 'browser' && current.userId === user.id) {
      const token = request.headers.get('authorization')!.slice('Bearer '.length);
      return json({ token, sessionId: current.sessionId, user: accounts.meBody(user) });
    }
    const body = await readJson<{ deviceName?: string }>(request).catch(() => ({} as { deviceName?: string }));
    const session = await accounts.createSession(env, user.id, body.deviceName ?? 'Web browser', now, 'browser');
    return json({ token: session.token, sessionId: session.sessionId, user: accounts.meBody(user) });
  }
  if (path === '/web/link/confirm' && method === 'POST') {
    const email = await accessEmail(request, env, now);
    const user = await accounts.userForEmail(env, email, now);
    const body = await readJson<{ userCode?: string }>(request);
    return json({ deviceName: await accounts.linkConfirm(env, user.id, body.userCode, now) });
  }
  if (path.startsWith('/web/')) throw new ApiError(404, 'not_found');

  // --- linking a device (no session yet) ---------------------------------------------------------------------------
  if (path === '/api/link/start' && method === 'POST') {
    const body = await readJson<{ deviceName?: string }>(request, 4096);
    return json(await accounts.linkStart(env, body.deviceName, now));
  }
  if (path === '/api/link/poll' && method === 'POST') {
    const body = await readJson<{ deviceCode?: string }>(request, 4096);
    const r = await accounts.linkPoll(env, body.deviceCode, now);
    switch (r.state) {
      case 'pending': return json({ error: 'pending' }, 428);
      case 'expired': return json({ error: 'expired' }, 410);
      case 'slow_down': throw new ApiError(429, 'slow_down', accounts.LINK.intervalSeconds);
      case 'linked': return json({ token: r.token, sessionId: r.sessionId, user: accounts.meBody(r.user) });
    }
  }
  if (!path.startsWith('/api/')) throw new ApiError(404, 'not_found');

  // --- watch party socket: the room token, handed only to signed-in devices, is the lock ------------------------
  const socket = /^\/api\/party\/([A-Za-z0-9_-]{1,64})\/socket$/.exec(path);
  if (socket && method === 'GET') {
    if (!env.PARTIES) throw new ApiError(404, 'not_found');
    const headers = new Headers({ upgrade: request.headers.get('upgrade') ?? '' });
    const roomToken = request.headers.get(PARTY_TOKEN_HEADER);
    if (roomToken) headers.set(PARTY_TOKEN_HEADER, roomToken);
    const nickname = url.searchParams.get('nickname');
    return parties(env).fetch(new Request(`https://party/socket/${socket[1]}${nickname ? '?nickname=' + encodeURIComponent(nickname) : ''}`, { headers }));
  }

  // --- session door ------------------------------------------------------------------------------------------------
  const me = await accounts.principal(request, env, now);
  const parts = path.split('/').filter(Boolean).slice(1); // after "api"
  const [a, b] = parts.map(decodeURIComponent);
  if (path === '/api/sports/scores' && method === 'GET') return json(await calendar(now));
  if (a === 'party' && (b === 'create' || b === 'join') && parts.length === 2 && method === 'POST') {
    if (!env.PARTIES) throw new ApiError(404, 'not_found');
    const body = await readJson<Record<string, unknown>>(request, 16 * 1024);
    const answer = await parties(env).fetch(new Request(`https://party/${b}`, {
      method: 'POST', body: JSON.stringify({ ...body, userId: me.userId }),
    }));
    return new Response(answer.body, { status: answer.status, headers: answer.headers });
  }

  if (a === 'me' && parts.length === 1) {
    if (method === 'GET') return json(accounts.meBody({ id: me.userId, name: me.name, role: me.role }));
    if (method === 'PUT') {
      await accounts.setName(env, me, (await readJson<{ name?: string }>(request, 4096)).name);
      return noContent();
    }
  }
  if (a === 'link' && b === 'confirm' && method === 'POST') {
    const body = await readJson<{ userCode?: string }>(request, 4096);
    return json({ deviceName: await accounts.linkConfirm(env, me.userId, body.userCode, now) });
  }
  if (a === 'sessions') {
    // Same shape as the PC server ({sessions: [...]}): the apps read either one.
    if (parts.length === 1 && method === 'GET') return json({ sessions: await accounts.listSessions(env, me) });
    if (parts.length === 2 && method === 'DELETE') { await accounts.revokeSession(env, me, b); return noContent(); }
  }
  if (a === 'auth' && b === 'logout' && method === 'POST') {
    await accounts.revokeSession(env, me, me.sessionId);
    return noContent();
  }
  if (a === 'sync' && parts.length === 1) {
    if (method === 'GET') return json(await sync.pull(env, me.userId, url.searchParams.get('since')));
    if (method === 'POST') return json(await sync.push(env, me.userId, await readJson(request, 4 * 1024 * 1024), now));
  }
  if (a === 'keys') {
    if (parts.length === 1 && method === 'GET') {
      // Values go to linked devices only: a browser session never reads a key (it sees /api/keys/state).
      if (me.kind !== 'device') throw new ApiError(403, 'device_only');
      return json({ keys: await keys.all(env, me.userId) });
    }
    if (parts.length === 2 && b === 'state' && method === 'GET') return json(await keys.states(env, me.userId));
    if (parts.length === 2 && method === 'PUT') {
      await keys.put(env, me.userId, b, (await readJson<{ value?: string }>(request, 8 * 1024)).value, now);
      return noContent();
    }
    if (parts.length === 2 && method === 'DELETE') { await keys.remove(env, me.userId, b); return noContent(); }
  }
  if (a === 'invites') {
    if (parts.length === 1 && method === 'GET') return json(await accounts.listInvites(env, me, now));
    if (parts.length === 1 && method === 'POST') {
      return json(await accounts.invite(env, me, (await readJson<{ email?: string }>(request, 4096)).email, now), 201);
    }
    if (parts.length === 2 && method === 'DELETE') { await accounts.deleteInvite(env, me, b); return noContent(); }
  }
  if (a === 'providers') {
    if (b === 'allowed' && parts.length === 2 && method === 'GET') return json(await providers.allowedFor(env, me.role));
    if (parts.length === 1 && method === 'GET') return json(await providers.list(env, me));
    if (parts.length === 2 && method === 'PUT') {
      await providers.set(env, me, b, (await readJson<{ access?: string }>(request, 1024)).access, now);
      return noContent();
    }
  }
  if (a === 'updates' && method === 'GET' && (parts.length === 2 || (parts.length === 3 && parts[2] === 'file'))) {
    const store = env.UPDATES ?? (env.ASSETS ? updates.assetsStore(env.ASSETS, url.origin) : null);
    if (!store) throw new ApiError(404, 'no_update');
    return parts.length === 2 ? updates.manifest(store, b) : updates.file(store, b);
  }
  if (a === 'catalog') return json(await catalogRoute(request, env, me.userId, parts.slice(1).map(decodeURIComponent)));
  if (a === 'members') {
    if (parts.length === 1 && method === 'GET') return json(await accounts.listMembers(env, me));
    if (parts.length === 2 && method === 'DELETE') { await accounts.removeMember(env, me, b); return noContent(); }
  }
  throw new ApiError(404, 'not_found');
}

/** The one Durable Object that keeps the watch party rooms (party.ts). */
function parties(env: Env) {
  return env.PARTIES!.get(env.PARTIES!.idFromName('rooms'));
}
