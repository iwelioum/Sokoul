// Sign-in: name + passphrase. Also the landing of "#/link?code=…": the TV's code is confirmed on the server's /link page.

import { api, session, ApiError } from '../api.js';
import { t } from '../i18n.js';
import * as store from '../store.js';
import { h, setTitle } from '../ui.js';
// The owner account can only be created from the PC that runs the server (the server refuses it otherwise).
import { onServerPc } from './sources.js';
import { isCloud, signInWithAccess } from '../cloud.js';

export function deviceName() {
  const ua = navigator.userAgent;
  const what = /iPhone/.test(ua) ? 'iPhone' : /iPad/.test(ua) ? 'iPad' : /Macintosh/.test(ua) ? 'Mac' : /Android/.test(ua) ? 'Android' : /Windows/.test(ua) ? 'Windows' : '';
  const browser = /Edg\//.test(ua) ? 'Edge' : /Chrome\//.test(ua) ? 'Chrome' : /Firefox\//.test(ua) ? 'Firefox' : /Safari\//.test(ua) ? 'Safari' : t('deviceName');
  const standalone = window.matchMedia('(display-mode: standalone)').matches || navigator.standalone;
  return [standalone ? 'Sokoul' : browser, what].filter(Boolean).join(' · ').slice(0, 60);
}


export function render(ctx) {
  const { root, query, path, signal } = ctx;
  root.classList.add('screen-center', 'screen-signin');
  if (isCloud()) {
    if (path === 'link') {
      const code = query.get('code');
      location.replace(code ? '/web/link?code=' + encodeURIComponent(code) : '/web/link');
      return;
    }
    accessSignIn(ctx);
    return;
  }
  if (path === 'link' && query.get('code')) {
    renderForm(ctx, 'signin');
    return;
  }
  // Ask the server first, so the screen shows the one step that applies instead of three choices.
  api.setupStatus({ signal }).then((status) => {
    if (signal.aborted) return;
    if (status?.needsOwner) {
      if (onServerPc()) renderForm(ctx, 'setup');
      else renderNotReady(ctx);
    } else {
      renderForm(ctx, path === 'join' ? 'join' : 'signin');
    }
  }).catch(() => {
    if (!signal.aborted) renderForm(ctx, path === 'join' ? 'join' : 'signin');
  });
}

/** On the account cloud, Cloudflare Access already knows the e-mail: no form, a session straight away. */
async function accessSignIn({ root, query, signal, go }) {
  const heading = t('cloudSigningIn');
  setTitle(heading);
  const card = h('div.form-card', h('img.signin-logo', { src: 'icons/icon-192.png', alt: '', width: 72, height: 72 }), h('h1.page-title', heading));
  root.replaceChildren(card);
  try {
    await signInWithAccess(deviceName(), signal);
    if (signal.aborted) return;
    const next = query.get('next');
    go(next && next.startsWith('#/') && !next.startsWith('#/signin') ? next : '#/home', true);
  } catch (e) {
    if (signal.aborted) return;
    const retry = h('button.btn.btn-primary.btn-block', { type: 'button' }, h('span', t('retry')));
    retry.addEventListener('click', () => accessSignIn({ root, query, signal, go }));
    card.append(h('p.lead', { role: 'status' }, t(e.code === 'not_invited' ? 'cloudNotInvited' : 'loadFailed')), e.code === 'not_invited' ? null : retry);
  }
}

function renderNotReady({ root, signal, go }) {
  const heading = t('notReadyTitle');
  setTitle(heading);
  const retry = h('button.btn.btn-primary.btn-block', { type: 'button' }, h('span', t('retry')));
  retry.addEventListener('click', () => { if (!signal.aborted) go('#/signin', true); });
  root.replaceChildren(h('div.form-card',
    h('img.signin-logo', { src: 'icons/icon-192.png', alt: '', width: 72, height: 72 }),
    h('h1.page-title', heading),
    h('p.lead', t('notReadyIntro')),
    h('ol.signin-steps',
      h('li', t('notReadyStep1'), ' ', h('strong', 'http://127.0.0.1:25570')),
      h('li', t('notReadyStep2')),
      h('li', t('notReadyStep3')),
    ),
    retry,
  ));
}

function renderForm({ root, query, signal, go }, mode) {
  const joining = mode === 'join';
  const setup = mode === 'setup';
  const creating = joining || setup;
  const heading = t(joining ? 'joinTitle' : setup ? 'welcomeTitle' : 'signinTitle');
  setTitle(heading);
  root.replaceChildren();

  const code = query.get('code');
  if (mode === 'signin' && code && location.hash.startsWith('#/link')) {
    root.append(h('div.form-card',
      h('img.signin-logo', { src: 'icons/icon-192.png', alt: '', width: 72, height: 72 }),
      h('h1.page-title', t('linkTitle')),
      h('p.lead', t('linkIntro', { code })),
      h('a.btn.btn-primary.btn-block', { href: `/link?code=${encodeURIComponent(code)}` }, h('span', t('linkButton'))),
    ));
    return;
  }

  const next = query.get('next');
  const invitation = h('input.field', { id: 'signin-invite', type: 'text', autocomplete: 'off',
    value: code || '', maxlength: 20, required: true, autocapitalize: 'characters' });
  const nameInput = h('input.field', {
    id: 'signin-name', name: 'username', type: 'text', autocomplete: 'username', autocapitalize: 'none',
    autocorrect: 'off', spellcheck: 'false', enterkeyhint: 'next', required: true, maxlength: 64,
  });
  const passInput = h('input.field', {
    id: 'signin-pass', name: 'password', type: 'password', autocomplete: creating ? 'new-password' : 'current-password', enterkeyhint: 'go',
    required: true, maxlength: 1024, 'aria-describedby': creating ? 'signin-pass-hint' : null,
  });
  const reveal = h('button.btn-text.field-reveal', { type: 'button', 'aria-controls': 'signin-pass', 'aria-pressed': 'false' }, t('showPassword'));
  reveal.addEventListener('click', () => {
    const shown = passInput.type === 'password';
    passInput.type = shown ? 'text' : 'password';
    reveal.setAttribute('aria-pressed', String(shown));
    reveal.textContent = t(shown ? 'hidePassword' : 'showPassword');
  });
  const error = h('p.form-error', { role: 'alert', 'aria-live': 'polite' });
  const submitLabel = t(creating ? 'createMyAccount' : 'signinButton');
  const submit = h('button.btn.btn-primary.btn-block', { type: 'submit' }, h('span', submitLabel));
  // Setup has no alternative: nobody can sign in or be invited before the owner exists.
  const alternate = setup ? null : h('div.signin-alternate', joining
    ? h('a.btn-text', { href: '#/signin' }, t('haveAccount'))
    : h('a.btn-text', { href: '#/join' }, t('haveInvite')));

  const form = h('form.form-card', { novalidate: true },
    h('img.signin-logo', { src: 'icons/icon-192.png', alt: '', width: 72, height: 72 }),
    h('h1.page-title', heading),
    h('p.lead', t(joining ? 'joinIntro' : setup ? 'welcomeIntro' : 'signinIntro')),
    joining ? h('label.field-label', { for: 'signin-invite' }, t('inviteCode')) : null,
    joining ? invitation : null,
    joining ? h('p.field-hint', t('inviteCodeHint')) : null,
    h('label.field-label', { for: 'signin-name' }, t(creating ? 'yourName' : 'name')),
    nameInput,
    creating ? h('p.field-hint', t('nameHint')) : null,
    h('div.field-label-row', h('label.field-label', { for: 'signin-pass' }, t('passphrase')), reveal),
    passInput,
    creating ? h('p.field-hint', { id: 'signin-pass-hint' }, t('passwordHint')) : null,
    error,
    submit, alternate,
  );

  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    const name = nameInput.value.trim();
    const passphrase = passInput.value;
    if (!name || !passphrase || joining && !invitation.value.trim()) {
      error.textContent = t('missingFields');
      return;
    }
    if (creating && passphrase.length < 12) {
      error.textContent = t('passwordTooShort');
      return;
    }
    error.textContent = '';
    submit.disabled = true;
    submit.firstChild.textContent = t('signingIn');
    try {
      const res = joining ? await api.join(invitation.value.trim(), name, passphrase, deviceName())
        : setup ? await api.setupOwner(name, passphrase, deviceName()) : await api.login(name, passphrase, deviceName());
      if (signal.aborted) return;
      session.set(res.token);
      store.reset();
      // A new member starts with Getting started: their own keys come first.
      const landing = joining ? `#/profiles?next=${encodeURIComponent('#/welcome')}` : '#/profiles';
      go(next && next.startsWith('#/') && !next.startsWith('#/signin') ? next : landing, true);
    } catch (err) {
      const status = err instanceof ApiError ? err.status : 0;
      if (signal.aborted) return;
      error.textContent = status === 429 ? t('tooMany') : setup ? t('setupFailed')
        : joining ? t(err.code === 'invite_email_mismatch' ? 'inviteEmailMismatch' : 'joinFailed')
        : status === 401 ? t('wrongCredentials') : t('noAnswer');
      submit.disabled = false;
      submit.firstChild.textContent = submitLabel;
      // Keep what was typed (product principle 3); select the passphrase so it can be retyped at once.
      if (status === 401) passInput.select();
    }
  });

  root.append(form);
  if (window.matchMedia('(pointer: fine)').matches) (joining && !invitation.value ? invitation : nameInput).focus();
}
