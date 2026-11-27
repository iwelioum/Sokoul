import { describe, expect, it } from 'vitest';
import { E, NOW, assertion, call, linkedDevice, ownerAndMember, webSession } from './helpers';
import { route } from '../src/index';

describe('the Access door', () => {
  it('reuses a browser token only for the verified Access account and never accepts a device token as one', async () => {
    const { owner, member } = await ownerAndMember();
    const ownerAccess = await assertion('owner@example.com');
    const memberAccess = await assertion('sam@example.com');
    const refresh = (token: string, access: string) => call('POST', '/web/session', { token, access });
    expect((await refresh(owner, ownerAccess)).body.token).toBe(owner);
    expect((await refresh(member, memberAccess)).body.token).toBe(member);
    const switched = await refresh(owner, memberAccess);
    expect(switched.body.user.role).toBe('member');
    expect(switched.body.token).not.toBe(owner);
    expect((await call('GET', '/api/me', { token: switched.body.token })).body.role).toBe('member');
    const device = await linkedDevice('owner@example.com');
    expect((await refresh(device, ownerAccess)).body.token).not.toBe(device);
  });

  it('turns the owner e-mail into the owner, and refuses an e-mail nobody invited', async () => {
    const owner = await webSession('owner@example.com');
    expect((await call('GET', '/api/me', { token: owner })).body.role).toBe('owner');
    const stranger = await call('POST', '/web/session', { access: await assertion('nobody@example.com') });
    expect(stranger).toEqual({ status: 403, body: { error: 'not_invited' } });
  });

  it('checks the assertion itself: signature, audience, issuer, expiry', async () => {
    const good = await assertion('owner@example.com');
    const forged = good.slice(0, -4) + (good.endsWith('AAAA') ? 'BBBB' : 'AAAA');
    for (const access of [
      forged,
      await assertion('owner@example.com', { aud: ['other'] }),
      await assertion('owner@example.com', { iss: 'https://evil.cloudflareaccess.com' }),
      await assertion('owner@example.com', { exp: Math.floor(NOW / 1000) - 1 }),
      await assertion('owner@example.com', {}, 'unknown-kid'),
    ]) {
      expect((await call('POST', '/web/session', { access })).status).toBe(401);
    }
    expect((await call('POST', '/web/session')).body).toEqual({ error: 'access_required' });
  });

  it('never lets the API in without a session token', async () => {
    expect((await call('GET', '/api/sync')).status).toBe(401);
    expect((await call('GET', '/api/keys', { token: 'x'.repeat(43) })).status).toBe(401);
    // An Access assertion is not a session.
    expect((await call('GET', '/api/me', { access: await assertion('owner@example.com') })).status).toBe(401);
  });
});

describe('linking a TV by code', () => {
  it('gives the device a session once, after the owner confirms', async () => {
    const owner = await webSession('owner@example.com');
    const start = await call('POST', '/api/link/start', { body: { deviceName: 'Google TV' } });
    expect(start.status).toBe(200);
    expect(start.body.userCode).toMatch(/^[A-Z0-9]{4}-[A-Z0-9]{4}$/);
    const poll = (now: number) => call('POST', '/api/link/poll', { body: { deviceCode: start.body.deviceCode }, now });

    expect((await poll(NOW)).status).toBe(428);
    expect((await poll(NOW + 1000)).body.error).toBe('slow_down');
    expect((await call('POST', '/api/link/confirm', { token: owner, body: { userCode: start.body.userCode.toLowerCase() } })).body)
      .toEqual({ deviceName: 'Google TV' });

    const linked = await poll(NOW + 4000);
    expect(linked.status).toBe(200);
    expect(linked.body.user.role).toBe('owner');
    expect((await call('GET', '/api/me', { token: linked.body.token })).status).toBe(200);
    // Once only.
    expect((await poll(NOW + 8000)).status).toBe(410);
    // The device shows in the owner's list and can be revoked: it is out at once.
    const sessions = (await call('GET', '/api/sessions', { token: owner })).body.sessions;
    expect(typeof (await call('GET', '/api/me', { token: linked.body.token })).body.name).toBe('string');
    const tv = sessions.find((s: any) => s.deviceName === 'Google TV');
    expect((await call('DELETE', `/api/sessions/${tv.id}`, { token: owner })).status).toBe(204);
    expect((await call('GET', '/api/me', { token: linked.body.token })).status).toBe(401);
  });

  it('refuses a wrong or expired code', async () => {
    const owner = await webSession('owner@example.com');
    expect((await call('POST', '/api/link/confirm', { token: owner, body: { userCode: 'BCDF-GHJK' } })).status).toBe(404);
    const start = await call('POST', '/api/link/start', { body: { deviceName: 'Tablet' } });
    const late = await call('POST', '/api/link/confirm', { token: owner, body: { userCode: start.body.userCode }, now: NOW + 601_000 });
    expect(late.status).toBe(404);
  });
});

const resume = (updatedAt: number, positionMs: number, extra: object = {}) => ({
  type: 'resume', profile: 'p1', key: 'movie:603', updatedAt, kind: 'movie', tmdbId: 603, title: 'The Matrix', positionMs, ...extra,
});

describe('sync', () => {
  it('merges by last writer, keeps tombstones and pages by cursor', async () => {
    const { owner } = await ownerAndMember();
    const profile = { type: 'profile', profile: 'p1', key: 'p1', updatedAt: NOW - 10, name: 'Ilies', avatar: 3, kids: false };
    const first = await call('POST', '/api/sync', { token: owner, body: { changes: [profile, resume(NOW - 5, 1000)] } });
    expect(first.body).toMatchObject({ applied: 2, ignored: 0 });

    // Older and equal copies lose; a newer one wins.
    const second = await call('POST', '/api/sync', { token: owner, body: { changes: [resume(NOW - 6, 5), resume(NOW - 5, 7)] } });
    expect(second.body).toMatchObject({ applied: 0, ignored: 2 });
    await call('POST', '/api/sync', { token: owner, body: { changes: [resume(NOW - 1, 42_000, { finished: true })] } });

    const all = (await call('GET', '/api/sync?since=0', { token: owner })).body;
    const item = all.changes.find((c: any) => c.type === 'resume');
    expect(item).toMatchObject({ positionMs: 42_000, finished: true, title: 'The Matrix', deleted: false });
    expect(all.changes.find((c: any) => c.type === 'profile')).toMatchObject({ name: 'Ilies', avatar: 3, kids: false });

    // A deletion wins over the older copy and travels as a tombstone after the cursor.
    await call('POST', '/api/sync', { token: owner, body: { changes: [{ type: 'resume', profile: 'p1', key: 'movie:603', updatedAt: NOW, deleted: true }] } });
    const after = (await call('GET', `/api/sync?since=${all.cursor}`, { token: owner })).body;
    expect(after.changes).toEqual([expect.objectContaining({ key: 'movie:603', deleted: true })]);
    expect((await call('GET', `/api/sync?since=${after.cursor + 100}`, { token: owner })).body).toEqual({ error: 'cursor_ahead' });
  });

  it('keeps each account to itself', async () => {
    const { owner, member } = await ownerAndMember();
    await call('POST', '/api/sync', { token: owner, body: { changes: [resume(NOW - 3, 99, { profile: 'owner-p', key: 'tv:1' })] } });
    const theirs = (await call('GET', '/api/sync?since=0', { token: member })).body;
    expect(theirs.changes.some((c: any) => c.profile === 'owner-p')).toBe(false);
  });

  it('refuses what the apps never write', async () => {
    const owner = await webSession('owner@example.com');
    for (const bad of [
      { ...resume(NOW, 1), type: 'secret' },
      { ...resume(NOW, 1), title: undefined },
      { ...resume(NOW, -1) },
      { ...resume(NOW, 1), key: 'k'.repeat(201) },
      { type: 'profile', profile: 'a', key: 'b', updatedAt: NOW, name: 'x' },
    ]) {
      expect((await call('POST', '/api/sync', { token: owner, body: { changes: [bad] } })).body).toEqual({ error: 'invalid_change' });
    }
  });
});

describe('keys follow their owner only', () => {
  it('reaches each of the owner\'s devices and no other account', async () => {
    const { owner, member } = await ownerAndMember();
    expect((await call('PUT', '/api/keys/realdebrid', { token: owner, body: { value: 'RD-TEST-VALUE' } })).status).toBe(204);
    const tv = await linkedDevice('owner@example.com');
    expect((await call('GET', '/api/keys', { token: tv })).body.keys.realdebrid.value).toBe('RD-TEST-VALUE');
    const samTv = await linkedDevice('sam@example.com', 'Sam TV');
    expect((await call('GET', '/api/keys', { token: samTv })).body.keys.realdebrid).toBeUndefined();
    // A browser session never reads a value, even its own.
    expect((await call('GET', '/api/keys', { token: owner })).body).toEqual({ error: 'device_only' });

    // Stored sealed: the value is not in the row.
    const row = await E.DB.prepare('SELECT ciphertext FROM sealed_keys WHERE service = ?').bind('realdebrid').first();
    expect(JSON.stringify(row)).not.toContain('RD-TEST-VALUE');

    // A row copied to another account does not open there (additional data = userId|service).
    const memberId = (await call('GET', '/api/me', { token: member })).body.id;
    await E.DB.prepare('INSERT INTO sealed_keys (user_id, service, iv, ciphertext, updated_at) SELECT ?, service, iv, ciphertext, updated_at FROM sealed_keys WHERE service = ? LIMIT 1')
      .bind(memberId, 'realdebrid').run();
    expect((await call('GET', '/api/keys', { token: samTv })).body.keys.realdebrid).toBeUndefined();
  });

  it('tells a browser which keys exist without their values', async () => {
    const owner = await webSession('owner@example.com');
    await call('PUT', '/api/keys/tmdb', { token: owner, body: { value: 'TMDB-STATE-TEST' } });
    const state = await call('GET', '/api/keys/state', { token: owner });
    expect(state.body.saved.some((s: any) => s.service === 'tmdb')).toBe(true);
    expect(JSON.stringify(state.body)).not.toContain('TMDB-STATE-TEST');
  });

  it('checks the service and the value', async () => {
    const owner = await webSession('owner@example.com');
    expect((await call('PUT', '/api/keys/nope', { token: owner, body: { value: 'x' } })).status).toBe(404);
    expect((await call('PUT', '/api/keys/tmdb', { token: owner, body: { value: '' } })).body).toEqual({ error: 'invalid_key' });
    expect((await call('PUT', '/api/keys/tmdb', { token: owner, body: { value: 'a\nb' } })).body).toEqual({ error: 'invalid_key' });
  });
});

describe('members', () => {
  it('only the owner invites and removes; removing a member takes all they had', async () => {
    const { owner, member } = await ownerAndMember();
    expect((await call('POST', '/api/invites', { token: member, body: { email: 'x@example.com' } })).status).toBe(403);
    expect((await call('GET', '/api/members', { token: member })).status).toBe(403);
    await call('PUT', '/api/keys/tmdb', { token: member, body: { value: 'TMDB-TEST' } });
    await call('POST', '/api/sync', { token: member, body: { changes: [resume(NOW - 2, 5, { profile: 'sam-p' })] } });

    const members = (await call('GET', '/api/members', { token: owner })).body;
    const sam = members.find((m: any) => m.email === 'sam@example.com');
    expect((await call('DELETE', `/api/members/${sam.id}`, { token: owner })).status).toBe(204);
    expect((await call('GET', '/api/me', { token: member })).status).toBe(401);
    for (const t of ['sealed_keys', 'sync_resume', 'sessions']) {
      const left = await E.DB.prepare(`SELECT COUNT(*) AS n FROM ${t} WHERE user_id = ?`).bind(sam.id).first();
      expect(left.n).toBe(0);
    }
    // The owner cannot remove themself.
    const me = (await call('GET', '/api/me', { token: owner })).body.id;
    expect((await call('DELETE', `/api/members/${me}`, { token: owner })).status).toBe(400);
  });

  it('an invite works once and expires', async () => {
    const owner = await webSession('owner@example.com');
    await call('POST', '/api/invites', { token: owner, body: { email: 'Lea@Example.com' } });
    // Eight days later, with a fresh Access assertion: the invite (7 days) has run out.
    const later = NOW + 8 * 86_400_000;
    const late = await call('POST', '/web/session', { access: await assertion('lea@example.com', { exp: Math.floor(later / 1000) + 600 }), now: later });
    expect(late).toEqual({ status: 403, body: { error: 'not_invited' } });
    await call('POST', '/api/invites', { token: owner, body: { email: 'lea@example.com' } });
    expect((await call('POST', '/web/session', { access: await assertion('lea@example.com') })).status).toBe(200);
    expect((await call('GET', '/api/invites', { token: owner })).body.some((i: any) => i.email === 'lea@example.com')).toBe(false);
  });
});

describe('streaming-site policy', () => {
  it('keeps unverified sites for the owner until the owner opens one to members', async () => {
    const { owner, member } = await ownerAndMember();
    const mine = (await call('GET', '/api/providers/allowed', { token: owner })).body;
    expect(mine.sources.coflix).toBe(true);
    expect(mine.unknownAllowed).toBe(true);
    const theirs = (await call('GET', '/api/providers/allowed', { token: member })).body;
    expect(theirs.sources.coflix).toBe(false);
    expect(theirs.unknownAllowed).toBe(false);

    expect((await call('PUT', '/api/providers/coflix', { token: member, body: { access: 'all' } })).status).toBe(403);
    expect((await call('PUT', '/api/providers/coflix', { token: owner, body: { access: 'all' } })).status).toBe(204);
    expect((await call('GET', '/api/providers/allowed', { token: member })).body.sources.coflix).toBe(true);
    expect((await call('PUT', '/api/providers/coflix', { token: owner, body: { access: 'off' } })).status).toBe(204);
    expect((await call('GET', '/api/providers/allowed', { token: owner })).body.sources.coflix).toBe(false);
    expect((await call('PUT', '/api/providers/tmdb', { token: owner, body: { access: 'all' } })).status).toBe(404);
  });
});

describe('resilience (openspec/changes/resilience)', () => {
  it('checks D1 in /health and says which API it speaks', async () => {
    const r = await route(new Request('https://account.example/health'), E, NOW);
    expect(r.status).toBe(200);
    expect(r.headers.get('sokoul-api')).toBe('1');
    expect(await r.json()).toEqual({ status: 'ok', service: 'sokoul-cloud', passwords: false, api: 1 });
  });

  it('says degraded with 503 when D1 does not answer', async () => {
    const broken = { ...E, DB: { prepare: () => { throw new Error('D1 gone'); } } };
    const r = await route(new Request('https://account.example/health'), broken, NOW);
    expect(r.status).toBe(503);
    expect(await r.json()).toEqual({ status: 'degraded', service: 'sokoul-cloud', passwords: false, api: 1 });
  });

  it('tells a client older than the minimum to update, and serves one without the header', async () => {
    const old = await route(new Request('https://account.example/api/me', { headers: { 'sokoul-api': '0' } }), E, NOW);
    expect(old.status).toBe(426);
    expect(await old.json()).toEqual({ error: 'client_too_old' });
    const none = await route(new Request('https://account.example/api/me'), E, NOW);
    expect(none.status).toBe(401);
    expect(none.headers.get('sokoul-api')).toBe('1');
  });
});
