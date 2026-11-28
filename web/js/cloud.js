// The web client served by the account cloud (openspec/changes/web-online): same pages, the PC may be off.
//
// The cloud shell declares its mode, as does /health. There, sign-in is the Cloudflare Access e-mail (no name or
// passphrase), and what needs the home PC (live TV, sports, playback, and the keys vault) shows
// where to find it instead: video never goes through the cloud.

import { api, session } from './api.js';
import { t } from './i18n.js';
import { h, setTitle } from './ui.js';

let online = false;

/** The published shell stays in Access mode even when the Worker cannot answer. */
export async function detect() {
  if (document.querySelector('meta[name="sokoul-host"][content="cloud"]')) {
    online = true;
    session.forCloud();
    return true;
  }
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 3000);
  try {
    const res = await fetch('/health', { cache: 'no-store', credentials: 'same-origin', signal: controller.signal });
    const body = res.ok ? await res.json() : null;
    online = body?.service === 'sokoul-cloud';
  } catch {
    online = false;
  } finally {
    clearTimeout(timer);
  }
  if (online) session.forCloud();
  return online;
}

export const isCloud = () => online;

/** Menu entries and first path segments that need the home PC. */
export const HOME_ONLY_SECTIONS = new Set(['tv']);
export const CLOUD_CONSOLE = '/console/';
export const ACCESS_LOGOUT = '/cdn-cgi/access/logout';
// Sports opens on the cloud with the schedule only (cloud/src/football.ts); its streams stay at home.
const HOME_ONLY_PATHS = new Set(['tv', 'sources', 'welcome', 'play']);

export const homeOnly = (path) => online && (
  HOME_ONLY_PATHS.has(path.split('/')[0]) ||
  path === 'settings/playback'
);

/** The Access e-mail turned into a session (`POST /web/session`): Access already checked who this is. */
export async function signInWithAccess(deviceName, signal) {
  const body = await api.accessSession(deviceName, signal);
  if (signal?.aborted) return;
  if (typeof body?.token !== 'string') throw new Error('Invalid session response');
  session.set(body.token);
}

/** A page that needs the PC: says where it is, with a way back. Playback says where to watch. */
export function renderHomeOnly({ root, path, back }) {
  const play = path.startsWith('play/');
  const heading = t(play ? 'cloudPlayTitle' : 'cloudHomeOnlyTitle');
  setTitle(heading);
  root.classList.add('screen-center');
  root.replaceChildren(h('div.form-card',
    h('h1.page-title', heading),
    h('p.lead', t(play ? 'cloudPlayText' : 'cloudHomeOnlyText')),
    h('button.btn.btn-primary.btn-block', { type: 'button', onClick: () => back() }, h('span', t('back'))),
  ));
}
