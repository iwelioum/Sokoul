// Signed app updates served to linked devices (openspec/changes/forced-updates D1, D2). The files are deployed with
// the Worker under /_updates/<app>/ (static assets, never served directly) and read here only after the session door.
// The device checks the signature and the file's SHA-256 itself: this Worker only hands the bytes over.
import { ApiError, json } from './util';

/** Reads one deployed file; null when absent. The Worker passes env.ASSETS, the tests a map. */
export interface UpdateStore {
  get(path: string): Promise<Response | null>;
}

export const APPS = new Set(['tv']);
const FILE_NAME = /^sokoul-[a-z]+-[0-9.]+\.apk$/;

export function assetsStore(assets: Fetcher, origin: string): UpdateStore {
  return {
    async get(path) {
      const r = await assets.fetch(new Request(new URL(path, origin)));
      // The single-page fallback answers index.html for a missing file: only a real file of that path counts.
      if (!r.ok || (r.headers.get('content-type') ?? '').startsWith('text/html')) return null;
      return r;
    },
  };
}

async function signed(store: UpdateStore, app: string): Promise<{ manifest: string; signature: string } | null> {
  if (!APPS.has(app)) throw new ApiError(404, 'not_found');
  const r = await store.get(`/_updates/${app}/manifest.signed`);
  if (!r) return null;
  const text = await r.text();
  const cut = text.indexOf('\n');
  if (cut <= 0) return null;
  return { signature: text.slice(0, cut).trim(), manifest: text.slice(cut + 1) };
}

/** GET /api/updates/<app>: the signed manifest as the home server sends it, or 404 no_update. */
export async function manifest(store: UpdateStore, app: string): Promise<Response> {
  const s = await signed(store, app);
  if (!s) throw new ApiError(404, 'no_update');
  return json(s);
}

/** GET /api/updates/<app>/file: the APK the current manifest names. */
export async function file(store: UpdateStore, app: string): Promise<Response> {
  const s = await signed(store, app);
  if (!s) throw new ApiError(404, 'no_update');
  let name: unknown;
  try {
    name = (JSON.parse(s.manifest) as { file?: unknown }).file;
  } catch {
    throw new ApiError(404, 'no_update');
  }
  if (typeof name !== 'string' || !FILE_NAME.test(name)) throw new ApiError(404, 'no_update');
  const r = await store.get(`/_updates/${app}/${name}`);
  if (!r || !r.body) throw new ApiError(404, 'no_update');
  return new Response(r.body, {
    headers: {
      'content-type': 'application/vnd.android.package-archive',
      'content-disposition': `attachment; filename="${name}"`,
      'cache-control': 'no-store',
      ...(r.headers.get('content-length') ? { 'content-length': r.headers.get('content-length')! } : {}),
    },
  });
}
