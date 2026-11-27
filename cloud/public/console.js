// Sokoul account console (openspec/changes/cloud-accounts): your account, devices, keys (state only), history,
// My List and, for the owner, members. Every text from the server goes in with textContent, never as HTML.

const TOKEN_KEY = 'sokoul.cloud.session';
const app = document.getElementById('app');

const SERVICE_NAMES = {
  tmdb: 'TMDB', realdebrid: 'Real-Debrid', omdb: 'OMDb', fanart: 'fanart.tv', tvdb: 'TheTVDB', watchmode: 'Watchmode',
  tastedive: 'TasteDive', motn: 'Movie of the Night', opensubtitles: 'OpenSubtitles', subdl: 'Subdl', iptv: 'IPTV',
};

function readToken() { try { return localStorage.getItem(TOKEN_KEY); } catch { return null; } }
function writeToken(v) { try { v ? localStorage.setItem(TOKEN_KEY, v) : localStorage.removeItem(TOKEN_KEY); } catch { /* private mode */ } }
let token = readToken();
const bootstrap = new AbortController();
window.addEventListener('storage', (event) => {
  if (event.key !== TOKEN_KEY || event.newValue === event.oldValue) return;
  if (event.newValue) {
    location.reload();
    return;
  }
  bootstrap.abort();
  token = null;
  app.replaceChildren(el('h1', 'Déconnecté'),
    button('Se reconnecter', () => location.reload(), true));
});

class Problem extends Error { constructor(status, code) { super(code); this.status = status; this.code = code; } }

async function api(method, path, body, signal) {
  const headers = { Accept: 'application/json' };
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (token) headers.Authorization = `Bearer ${token}`;
  let res;
  try {
    res = await fetch(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body),
      credentials: 'same-origin', cache: 'no-store', signal });
  } catch { throw new Problem(0, 'offline'); }
  if (res.status === 204) return null;
  const data = await res.json().catch(() => null);
  if (!res.ok) throw new Problem(res.status, data?.error || `http_${res.status}`);
  return data;
}

/** Signs this browser in through Cloudflare Access (the page is behind it), once. */
async function signIn() {
  const r = await api('POST', '/web/session', { deviceName: browserName() }, bootstrap.signal);
  if (bootstrap.signal.aborted) return;
  token = r.token;
  writeToken(token);
}

function browserName() {
  const ua = navigator.userAgent;
  const os = /iPhone|iPad/.test(ua) ? 'iPhone' : /Android/.test(ua) ? 'Android' : /Mac/.test(ua) ? 'Mac' : /Windows/.test(ua) ? 'Windows' : 'Navigateur';
  return `Navigateur (${os})`;
}

// --- tiny DOM helper: el('div.row', child, 'text') -----------------------------------------------------------------
function el(spec, ...children) {
  const [tag, ...classes] = spec.split('.');
  const node = document.createElement(tag || 'div');
  if (classes.length) node.className = classes.join(' ');
  for (const c of children.flat()) {
    if (c === null || c === undefined || c === false) continue;
    if (typeof c === 'object' && !(c instanceof Node)) { Object.assign(node, c); continue; }
    node.append(c instanceof Node ? c : document.createTextNode(String(c)));
  }
  return node;
}

function button(label, onClick, secondary = false) {
  const b = el(secondary ? 'button.secondary' : 'button', label);
  b.type = 'button';
  b.addEventListener('click', async () => {
    b.disabled = true;
    try { await onClick(); } finally { b.disabled = false; }
  });
  return b;
}

const date = (ms) => new Date(ms).toLocaleDateString('fr-FR', { day: 'numeric', month: 'long', year: 'numeric' });

function message(e) {
  return ({
    offline: 'Pas de réponse. Vérifiez la connexion.', invalid_code: 'Ce code ne fonctionne pas ou a expiré.',
    invalid_email: 'Cette adresse e-mail n’est pas valide.', already_member: 'Cette personne a déjà un compte.',
    invalid_key: 'Cette clé n’est pas valide.', invalid_name: 'Choisissez un nom de 1 à 40 caractères.',
    not_invited: 'Cette adresse n’est pas invitée sur ce Sokoul.', owner_only: 'Réservé au propriétaire.',
  })[e?.code] || 'Ça n’a pas marché. Réessayez.';
}

/** A section that loads its rows and can reload itself. */
function section(title, load) {
  const body = el('div', el('p.muted', 'Chargement…'));
  const status = el('p.status', { role: 'status' });
  const node = el('section', el('h2', title), body, status);
  const reload = async () => {
    try {
      // Sections give optional parts as null: they are left out, never shown as text.
      body.replaceChildren(...[await load({ reload, status })].flat().filter((c) => c !== null && c !== undefined && c !== false));
    } catch (e) {
      body.replaceChildren(el('p.muted', message(e)));
    }
  };
  reload();
  return node;
}

async function act(status, fn, done) {
  status.textContent = '';
  try { await fn(); if (done) status.textContent = done; } catch (e) { status.textContent = message(e); }
}

// --- sections ------------------------------------------------------------------------------------------------------

function accountSection(me) {
  return section('Mon compte', async ({ status }) => {
    const name = el('input', { value: me.name || '', maxLength: 40, ariaLabel: 'Votre nom', autocomplete: 'name' });
    return [
      el('p.muted', me.role === 'owner' ? 'Propriétaire de ce Sokoul.' : 'Membre de ce Sokoul.'),
      el('div.inline', name, button('Enregistrer', () => act(status, () => api('PUT', '/api/me', { name: name.value }), 'Nom enregistré.'))),
    ];
  });
}

function devicesSection() {
  return section('Mes appareils', async ({ reload, status }) => {
    const { sessions } = await api('GET', '/api/sessions');
    const code = el('input', { placeholder: 'Code affiché sur la TV (ABCD-EFGH)', maxLength: 9, autocomplete: 'off', ariaLabel: 'Code de l’appareil' });
    return [
      ...sessions.map((s) => el('div.row',
        el('div.main', el('div.title', s.deviceName), el('div.detail', `Ajouté le ${date(s.createdAt)} · utilisé le ${date(s.lastUsedAt)}`)),
        s.current ? el('span.tag', 'Cet appareil') : button('Retirer', () => act(status, async () => { await api('DELETE', `/api/sessions/${encodeURIComponent(s.id)}`); await reload(); }), true),
      )),
      el('p.muted', { style: 'margin-top:16px' }, 'Connecter une TV ou une tablette : choisissez « Connecter » dans son compte, puis saisissez le code ici.'),
      el('div.inline', code, button('Connecter', () => act(status, async () => {
        const r = await api('POST', '/api/link/confirm', { userCode: code.value });
        code.value = '';
        // The device shows once it collects its session (it asks every few seconds): read the list again then.
        setTimeout(reload, 6000);
        status.textContent = `« ${r.deviceName} » est connecté.`;
      }))),
    ];
  });
}

function keysSection() {
  return section('Mes clés', async ({ reload, status }) => {
    const { services, saved } = await api('GET', '/api/keys/state');
    const byService = new Map(saved.map((s) => [s.service, s]));
    return [
      el('p.muted', 'Elles suivent votre compte sur chacun de vos appareils. Cette page ne les affiche jamais.'),
      ...services.map((service) => {
        const entry = byService.get(service);
        const name = SERVICE_NAMES[service] || service;
        // The field shows only when asked: eleven open fields at once read as a form to fill.
        const editor = el('div.inline', { hidden: true });
        const field = el('input', { type: 'password', autocomplete: 'off', placeholder: `Clé ${name}`, ariaLabel: `Clé ${name}` });
        editor.append(field,
          button('Enregistrer', () => act(status, async () => { await api('PUT', `/api/keys/${service}`, { value: field.value }); field.value = ''; await reload(); })),
          button('Annuler', () => { editor.hidden = true; field.value = ''; }, true));
        const open = button(entry ? 'Remplacer' : 'Ajouter', () => { editor.hidden = false; field.focus(); }, Boolean(entry));
        return el('div.row.wrap',
          el('div.main', el('div.title', name), el('div.detail', entry ? `Enregistrée le ${date(entry.updatedAt)}` : 'Pas encore ajoutée')),
          open,
          entry ? button('Retirer', () => act(status, async () => {
            if (!confirm(`Retirer la clé ${name} de votre compte ? Elle disparaîtra aussi de vos appareils.`)) return;
            await api('DELETE', `/api/keys/${service}`); await reload();
          }), true) : null,
          editor,
        );
      }),
    ];
  });
}

/** Resume points and My List from the account's sync: newest first, tombstones left out. */
async function syncedItems() {
  const latest = new Map();
  let since = 0;
  for (let page = 0; page < 50; page++) {
    const r = await api('GET', `/api/sync?since=${since}`);
    for (const c of r.changes) latest.set(`${c.type}|${c.profile}|${c.key}`, c);
    since = r.cursor;
    if (!r.more) break;
  }
  const live = [...latest.values()].filter((c) => !c.deleted);
  const profiles = new Map(live.filter((c) => c.type === 'profile').map((c) => [c.profile, c.name]));
  return { live, profiles };
}

function historySection() {
  return section('Historique et Ma liste', async () => {
    const { live, profiles } = await syncedItems();
    const who = (c) => (profiles.size > 1 && profiles.get(c.profile) ? ` · ${profiles.get(c.profile)}` : '');
    const resume = live.filter((c) => c.type === 'resume').sort((a, b) => b.updatedAt - a.updatedAt).slice(0, 30);
    const list = live.filter((c) => c.type === 'my_list').sort((a, b) => b.updatedAt - a.updatedAt);
    const progress = (c) => {
      if (c.finished) return 'Vu';
      if (!c.durationMs) return '';
      const percent = Math.round((100 * c.positionMs) / c.durationMs);
      return percent > 0 ? `${percent} %` : '';
    };
    const episode = (c) => (c.season ? `S${c.season}, E${c.episode}${progress(c) ? ' · ' : ''}` : '');
    return [
      el('p.muted', 'Ce que vos appareils ont regardé et ajouté, synchronisé avec votre compte.'),
      resume.length ? null : el('p.muted', 'Rien de regardé pour l’instant.'),
      ...resume.map((c) => el('div.row', el('div.main', el('div.title', c.title || ''),
        el('div.detail', [episode(c) + progress(c), date(c.updatedAt) + who(c)].filter(Boolean).join(' · '))))),
      el('h2', `Ma liste (${list.length})`),
      list.length ? null : el('p.muted', 'Votre liste est vide.'),
      ...list.map((c) => el('div.row', el('div.main', el('div.title', c.title || ''), el('div.detail', `${c.year || ''}${who(c)}`)))),
    ];
  });
}

function membersSection(me) {
  return section('Membres', async ({ reload, status }) => {
    const [members, invites] = await Promise.all([api('GET', '/api/members'), api('GET', '/api/invites')]);
    const email = el('input', { type: 'email', placeholder: 'adresse@exemple.com', autocomplete: 'off', ariaLabel: 'E-mail à inviter' });
    return [
      ...members.map((m) => el('div.row',
        el('div.main', el('div.title', m.name || m.email), el('div.detail', `${m.email} · ${m.devices} appareil${m.devices > 1 ? 's' : ''}`)),
        m.id === me.id ? el('span.tag', 'Vous') : button('Retirer', () => act(status, async () => {
          if (!confirm(`Retirer ${m.name || m.email} ? Son compte, ses appareils, son historique et ses clés seront effacés.`)) return;
          await api('DELETE', `/api/members/${encodeURIComponent(m.id)}`); await reload();
        }), true),
      )),
      el('h2', 'Inviter'),
      el('p.muted', 'Ajoutez aussi cette adresse à la règle « Sokoul » de Cloudflare Access. L’invitation dure 7 jours.'),
      el('div.inline', email, button('Inviter', () => act(status, async () => { await api('POST', '/api/invites', { email: email.value }); email.value = ''; await reload(); }))),
      ...invites.map((i) => el('div.row',
        el('div.main', el('div.title', i.email), el('div.detail', `Invitée jusqu’au ${date(i.expiresAt)}`)),
        button('Annuler', () => act(status, async () => { await api('DELETE', `/api/invites/${encodeURIComponent(i.email)}`); await reload(); }), true),
      )),
    ];
  });
}

/** Owner: which unverified streaming sites members' apps may use. Same rule as the PC server's Sources page. */
function sitesSection() {
  return section('Sites pour les membres', async ({ status }) => {
    const { providers } = await api('GET', '/api/providers');
    const LABELS = { off: 'Personne', owner: 'Moi seulement', all: 'Tous les membres' };
    return [
      el('p.muted', 'Ces sites n’ont pas établi leur droit de diffuser ce qu’ils montrent. Par défaut, vous seul les utilisez.'),
      ...providers.map((p) => {
        const select = el('select', { ariaLabel: `Accès à ${p.name}` });
        for (const [value, label] of Object.entries(LABELS)) select.append(el('option', { value, selected: value === p.access }, label));
        select.addEventListener('change', () => act(status, () => api('PUT', `/api/providers/${encodeURIComponent(p.id)}`, { access: select.value }), `${p.name} : ${LABELS[select.value].toLowerCase()}.`));
        return el('div.row', el('div.main', el('div.title', p.name)), select);
      }),
    ];
  });
}

async function start() {
  try {
    await signIn();
    if (bootstrap.signal.aborted) return;
    const me = await api('GET', '/api/me', undefined, bootstrap.signal);
    if (bootstrap.signal.aborted) return;
    const signOut = button('Se déconnecter de ce navigateur', async () => {
      await api('POST', '/api/auth/logout').catch(() => {});
      token = null; writeToken(null);
      location.assign('/cdn-cgi/access/logout');
    }, true);
    app.replaceChildren(
      el('h1', me.name ? `Bonjour ${me.name}` : 'Mon compte Sokoul'),
      el('p.muted', 'Votre compte, vos appareils et vos clés, que le PC soit allumé ou non.'),
      el('a', { href: '/#/' }, 'Ouvrir le catalogue Sokoul'),
      accountSection(me), devicesSection(), keysSection(), historySection(),
      me.role === 'owner' ? membersSection(me) : null,
      me.role === 'owner' ? sitesSection() : null,
      el('div.inline', { style: 'margin-top:48px' }, signOut),
    );
  } catch (e) {
    if (!bootstrap.signal.aborted) app.replaceChildren(el('h1', 'Sokoul'), el('p', message(e)));
  }
}

start();
