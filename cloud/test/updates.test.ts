import { afterEach, describe, expect, it } from 'vitest';
import { route } from '../src/index';
import { E, NOW, call, linkedDevice } from './helpers';

// openspec/changes/forced-updates D1: the devices linked to the cloud get the signed manifest and the file there.
const manifest = JSON.stringify({
  app: 'tv', versionName: '1.1.1', versionCode: 10101, file: 'sokoul-tv-1.1.1.apk', size: 4, sha256: 'ab', minVersionCode: 10101,
});
const files: Record<string, string> = {
  '/_updates/tv/manifest.signed': `c2lnbmF0dXJl\n${manifest}`,
  '/_updates/tv/sokoul-tv-1.1.1.apk': 'APK!',
};

afterEach(() => { delete E.UPDATES; });

function serve(map: Record<string, string>) {
  E.UPDATES = { get: async (path: string) => (path in map ? new Response(map[path]) : null) };
}

describe('updates from the account cloud', () => {
  it('gives a linked device the exact signed text and the file it names', async () => {
    serve(files);
    const tv = await linkedDevice('owner@example.com');
    const m = await call('GET', '/api/updates/tv', { token: tv });
    expect(m.status).toBe(200);
    // Byte for byte: the device verifies the signature over this text.
    expect(m.body).toEqual({ manifest, signature: 'c2lnbmF0dXJl' });

    const r = await route(new Request('https://account.example/api/updates/tv/file', { headers: { authorization: `Bearer ${tv}` } }), E, NOW);
    expect(r.status).toBe(200);
    expect(r.headers.get('content-type')).toBe('application/vnd.android.package-archive');
    expect(await r.text()).toBe('APK!');
  });

  it('needs a session, knows only its apps, and never serves the stored files directly', async () => {
    serve(files);
    expect((await call('GET', '/api/updates/tv')).status).toBe(401);
    const tv = await linkedDevice('owner@example.com');
    expect((await call('GET', '/api/updates/windows', { token: tv })).status).toBe(404);
    expect((await call('GET', '/_updates/tv/manifest.signed')).status).toBe(404);
    expect((await call('GET', '/_updates/tv/sokoul-tv-1.1.1.apk', { token: tv })).status).toBe(404);
  });

  it('says no_update when nothing is published, and refuses a file name that would leave the folder', async () => {
    const tv = await linkedDevice('owner@example.com');
    serve({});
    expect((await call('GET', '/api/updates/tv', { token: tv })).body.error).toBe('no_update');
    serve({ '/_updates/tv/manifest.signed': `sig\n${manifest.replace('sokoul-tv-1.1.1.apk', '../secret.apk')}` });
    expect((await call('GET', '/api/updates/tv/file', { token: tv })).status).toBe(404);
  });
});
