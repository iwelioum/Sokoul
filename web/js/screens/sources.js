import { api } from '../api.js';
import { t, shortDate } from '../i18n.js';
import { user } from '../store.js';
import { h, icon, problem, skeletonLines, setTitle, serviceName } from '../ui.js';

const CONTENT = ['iptv', 'realdebrid', 'subtitles', 'mainapi'];
const SUBTITLES = ['opensubtitles', 'subdl'];
const GLYPHS = { iptv: 'screen', realdebrid: 'film', subtitles: 'layers', mainapi: 'server', tmdb: 'film' };

function state(credential, guide) {
  if (guide.id === 'mainapi') return t('managedServer');
  if (!guide.editable) return t('noKeyRequired');
  if (!credential && guide.lentBy) return t('lentBy', { name: guide.lentBy });
  if (!credential) return t('notSet');
  if (credential.verdict === 'accepted') return t('verdictAccepted', { date: shortDate(credential.checkedAt) });
  if (credential.verdict === 'refused') return t('verdictRefused');
  return t('verdictUnreachable', { date: shortDate(credential.checkedAt) });
}

function sourceCard(guide, credential) {
  const name = guide.id === 'iptv' ? t('channelsTv') : guide.name;
  return h('a.source-card', { href: '#/sources/' + guide.id },
    icon(GLYPHS[guide.id] || 'settings'),
    h('div.source-summary',
      h('div.source-title', h('strong', name),
        h('span.source-state', credential?.hint && credential.verdict === 'accepted' ? credential.hint : state(credential, guide))),
      h('p', guide.adds)));
}

/** Owner only: who may use each site whose rights are not established (Phase 3). */
function webSourcesPanel(signal) {
  const list = h('ul.list', skeletonLines(3, 'list-skeleton'));
  const status = h('p.field-hint', { role: 'status' });
  const choice = (provider) => {
    const select = h('select.setting-select', { 'aria-label': t('whoMayUse', { name: label(provider) }) },
      ['off', 'owner', 'all'].map((value) => h('option', { value, selected: provider.access === value }, t('access_' + value))));
    select.addEventListener('change', async () => {
      select.disabled = true;
      status.textContent = '';
      try {
        await api.setProviderAccess(provider.id, select.value);
        status.textContent = t('accessSaved', { name: label(provider) });
      } catch (error) {
        select.value = provider.access;
        status.textContent = t('accessFailed');
      } finally {
        select.disabled = false;
      }
      provider.access = select.value;
    });
    return h('span.setting-value', select, icon('chevron', 'setting-updown'));
  };
  const label = (p) => (p.id === 'streamed' ? t('sportsStreams') : p.name);
  (async () => {
    try {
      const providers = (await api.providers({ signal })).filter((p) => p.rights === 'unverified_site');
      if (signal.aborted) return;
      list.replaceChildren(...providers.map((p) => h('li.list-row',
        h('div.list-main', h('div.list-label', label(p)), h('div.list-detail', t('unverifiedRights'))), choice(p))));
    } catch (error) {
      if (!signal.aborted) list.replaceChildren(problem(error));
    }
  })();
  return h('section.sources-group.web-sources', h('h2.section-title', t('webSources')),
    h('p.lead', t('webSourcesIntro')), list, status);
}

function field(label, input) {
  return h('label.source-field', h('span.field-label', label), input);
}

function editForm(guide, credential, signal, onChange) {
  const status = h('p.form-error.source-feedback', { role: 'status' });
  const submit = h('button.btn.btn-primary', { type: 'submit' }, h('span', t('checkAndSave')));
  const remove = h('button.btn.btn-secondary', { type: 'button', hidden: !credential }, h('span', t('removeKey')));
  const fields = h('div.source-fields');
  const input = (attrs) => h('input.field', { autocomplete: 'off', spellcheck: 'false', autocapitalize: 'none', required: true, ...attrs });
  const key = input({ type: 'password', maxlength: 256 });
  const address = input({ type: 'url', maxlength: 2048 });
  const username = input({ type: 'text', maxlength: 256 });
  const password = input({ type: 'password', maxlength: 256 });
  const playlist = input({ type: 'password', inputmode: 'url', maxlength: 2048 });
  const mode = h('select.field',
    h('option', { value: 'xtream' }, t('xtreamLogin')),
    h('option', { value: 'playlist' }, t('playlistUrl')));
  const isIptv = guide.id === 'iptv';

  const setFields = () => {
    if (!isIptv) fields.replaceChildren(field(t('apiKey'), key));
    else if (mode.value === 'playlist') fields.replaceChildren(field(t('playlistUrl'), playlist));
    else fields.replaceChildren(field(t('serverAddress'), address), field(t('username'), username), field(t('password'), password));
  };
  mode.addEventListener('change', setFields);
  setFields();
  const form = h('form.source-form', isIptv ? field(t('iptvFormat'), mode) : null, fields,
    h('div.form-actions', submit, remove), status);

  async function update(action, message) {
    submit.disabled = true;
    remove.disabled = true;
    mode.disabled = true;
    for (const control of [key, address, username, password, playlist]) control.disabled = true;
    status.textContent = t('checking');
    try {
      const result = await action();
      if (signal.aborted) return;
      form.reset();
      for (const control of [key, address, username, password, playlist]) control.value = '';
      setFields();
      remove.hidden = !result;
      onChange(result);
      status.textContent = t(message);
    } catch (error) {
      if (signal.aborted) return;
      const messageKey = {
        refused: 'credentialRefused', bad_format: 'credentialFormat', unreachable: 'credentialUnavailable',
        too_many_requests: 'credentialRateLimit',
      }[error.code];
      status.textContent = t(messageKey || (error.offline ? 'noAnswer' : 'loadFailed'));
    } finally {
      submit.disabled = false;
      remove.disabled = false;
      mode.disabled = false;
      for (const control of [key, address, username, password, playlist]) control.disabled = false;
    }
  }

  form.addEventListener('submit', (event) => {
    event.preventDefault();
    let value = key.value.trim();
    if (isIptv) {
      value = mode.value === 'playlist' ? playlist.value.trim() :
        JSON.stringify({ server: address.value.trim(), username: username.value.trim(), password: password.value });
    }
    update(() => api.saveCredential(guide.id, value, { signal }), 'credentialSaved');
  });
  remove.addEventListener('click', () => {
    if (window.confirm(t('confirmRemoveKey', { service: guide.name }))) {
      update(() => api.removeCredential(guide.id, { signal }), 'credentialRemoved');
    }
  });
  return form;
}

/** A key's form and its how-to, without the page title: Sources and keys, and the first-run step on the browsing pages. */
export function keySetup(guide, credential, signal, onAccepted) {
  const status = h('p.lead');
  const showState = (value) => {
    status.textContent = [state(value, guide), value?.hint].filter(Boolean).join(' · ');
    if (value?.verdict === 'accepted') onAccepted?.(value);
  };
  status.textContent = [state(credential, guide), credential?.hint].filter(Boolean).join(' · ');
  return [
    status,
    guide.editable ? editForm(guide, credential, signal, showState) : null,
    h('div.source-guide',
      h('h2.section-title', t('getCredential')),
      h('ol', guide.steps.map((step) => h('li', step))),
      guide.link ? h('a.btn.btn-secondary', { href: guide.link, target: '_blank', rel: 'noopener noreferrer' }, guide.linkLabel || guide.name) : null,
      h('p.lead', guide.cost), h('p.lead', guide.privacy)),
  ];
}

/** The PC app's database is on the server's disk, so the import only runs from that PC (the server refuses otherwise). */
export function onServerPc() {
  return ['127.0.0.1', 'localhost', '[::1]', '::1'].includes(location.hostname);
}

export function canImportPcKeys() {
  return user()?.role === 'owner' && onServerPc();
}

/** "Bring over the PC app's keys": one button; [onDone] runs when at least one key was added. */
export function pcImportPanel(signal, onDone) {
  const status = h('p.form-error.source-feedback', { role: 'status' });
  const button = h('button.btn.btn-primary', { type: 'button' }, h('span', t('pcImportButton')));
  button.addEventListener('click', async () => {
    button.disabled = true;
    status.textContent = t('pcImportRunning');
    try {
      const result = await api.importPcKeys({ signal });
      if (signal.aborted) return;
      if (!result.found || result.entries.every((e) => e.result === 'missing')) {
        status.textContent = t('pcImportNone');
        return;
      }
      const count = (test) => result.entries.filter((e) => test(e.result)).length;
      const stored = count((r) => r === 'stored');
      status.textContent = t('pcImportDone', {
        stored, kept: count((r) => r === 'kept'), failed: count((r) => !['stored', 'kept', 'missing'].includes(r)),
      });
      if (stored) onDone?.(result);
    } catch (error) {
      if (signal.aborted) return;
      status.textContent = error.code === 'import_local_only' ? t('pcImportLocalOnly')
        : error.status === 429 ? t('credentialRateLimit') : t(error.offline ? 'noAnswer' : 'loadFailed');
    } finally {
      button.disabled = false;
    }
  });
  return h('section.pc-import',
    h('h2.section-title', t('pcImportTitle')), h('p.lead', t('pcImportIntro')),
    h('div.form-actions', button), status);
}

/** Lend this key to another account, and take it back at any time (onboarding-and-key-loans). */
function lendPanel(guide, loans, signal) {
  const status = h('p.field-hint', { role: 'status' });
  const given = h('ul.list');
  const showGiven = () => given.replaceChildren(...loans.given.filter((loan) => loan.service === guide.id).map((loan) =>
    h('li.list-row', h('div.list-main', h('div.list-label', loan.borrowerName), h('div.list-detail', t('lentSince', { date: shortDate(loan.createdAt) }))),
      h('button.btn-text', { type: 'button', onClick: async (event) => {
        event.currentTarget.disabled = true;
        try {
          await api.takeBack(loan.borrowerId, guide.id);
          loans.given = loans.given.filter((l) => l !== loan);
          showGiven();
          status.textContent = t('loanTakenBack', { name: loan.borrowerName });
        } catch (error) {
          if (!signal.aborted) status.textContent = t('loadFailed');
          event.currentTarget.disabled = false;
        }
      } }, t('takeBack')))));
  showGiven();
  const people = h('select.field', { 'aria-label': t('lendTo') });
  const lend = h('button.btn.btn-secondary', { type: 'submit' }, h('span', t('lendKey')));
  const form = h('form.account-form', { onSubmit: async (event) => {
    event.preventDefault();
    const borrower = people.selectedOptions[0];
    if (!borrower?.value) return;
    const risky = guide.id === 'realdebrid' || guide.id === 'iptv';
    if (!window.confirm(t(risky ? 'confirmLendRisky' : 'confirmLend', { service: guide.name, name: borrower.textContent }))) return;
    lend.disabled = true;
    status.textContent = '';
    try {
      await api.lend(borrower.value, guide.id);
      loans.given.push({ service: guide.id, borrowerId: borrower.value, borrowerName: borrower.textContent, createdAt: Date.now() });
      showGiven();
      status.textContent = t('loanMade', { name: borrower.textContent });
    } catch (error) {
      if (!signal.aborted) status.textContent = t({ already_lent: 'alreadyLent', lending_off: 'lendingOff', no_own_key: 'noOwnKey' }[error.code] || 'loadFailed');
    } finally {
      lend.disabled = false;
    }
  } }, h('label.field-label', t('lendTo')), people, lend);
  (async () => {
    try {
      const list = await api.people({ signal });
      if (signal.aborted) return;
      if (!list.length) form.replaceWith(h('p.field-hint', t('nobodyToLend')));
      else people.replaceChildren(...list.map((p) => h('option', { value: p.id }, p.name)));
    } catch (error) {
      if (!signal.aborted) form.hidden = true;
    }
  })();
  return h('section.lend-panel', h('h2.section-title', t('lendThisKey')), h('p.lead', t('lendIntro')), form, given, status);
}

function details(guide, credential, signal, loans) {
  const borrowed = loans?.received.find((loan) => loan.service === guide.id);
  // Real-Debrid allows one public IP at a time: a lent account gets its owner banned (KeyLoans.NOT_LENDABLE).
  const canLend = loans?.mayLend && credential?.verdict === 'accepted' && guide.id !== 'mainapi' && guide.id !== 'realdebrid';
  return [h('h1.page-title', guide.name), h('p.lead', guide.adds),
    borrowed && !credential ? h('p.lead.borrowed-note', t('usingLentKey', { name: borrowed.lenderName })) : null,
    ...keySetup(guide, credential, signal),
    canLend ? lendPanel(guide, loans, signal) : null,
    guide.id === 'realdebrid' && credential?.verdict === 'accepted' ? h('p.field-hint', t('realDebridNotLendable')) : null];
}

export async function render({ root, params, signal }) {
  const service = params.service;
  setTitle(t('sources'));
  const page = h('div.page' + (service ? '.page-narrow' : ''));
  root.append(page);

  async function load() {
    page.replaceChildren(h('h1.page-title', t('sources')), skeletonLines(6));
    try {
      const [guides, credentials, loans] = await Promise.all([api.guides({ signal }), api.credentials({ signal }),
        api.loans({ signal }).catch(() => null)]);
      if (signal.aborted) return;
      for (const loan of loans?.received || []) {
        const guide = guides.find((g) => g.id === loan.service);
        if (guide) guide.lentBy = loan.lenderName;
      }
      const byService = new Map(credentials.map((credential) => [credential.service, credential]));
      const byId = new Map(guides.map((guide) => [guide.id, guide]));
      if (service === 'subtitles') {
        setTitle(t('subtitles'));
        page.replaceChildren(h('h1.page-title', t('subtitles')), h('div.sources-grid',
          SUBTITLES.map((id) => byId.get(id)).filter(Boolean).map((guide) => sourceCard(guide, byService.get(guide.id)))));
        return;
      }
      if (service) {
        const guide = guides.find((guide) => guide.id === service);
        if (guide) {
          setTitle(guide.name);
          page.replaceChildren(...details(guide, byService.get(service), signal, loans));
        } else page.replaceChildren(h('h1.page-title', t('sources')), h('a.btn.btn-secondary', { href: '#/sources' }, t('back')));
        return;
      }
      const group = (label, entries) => h('section.sources-group', h('h2.section-title', t(label)),
        h('div.sources-grid', entries.map((guide) => sourceCard(guide, byService.get(guide.id)))));
      byId.set('subtitles', { id: 'subtitles', name: t('subtitles'), adds: t('subtitleSources'), editable: true });
      const subtitleCredential = SUBTITLES.map((id) => byService.get(id)).find(Boolean);
      if (subtitleCredential) byService.set('subtitles', { ...subtitleCredential, hint: null });
      page.replaceChildren(h('h1.page-title', t('sources')), h('p.lead', t('sourcesIntro')),
        canImportPcKeys() ? pcImportPanel(signal, () => load()) : null,
        group('contentSources', CONTENT.map((id) => byId.get(id)).filter(Boolean)),
        group('expertKeys', guides.filter((guide) => !CONTENT.includes(guide.id) && !SUBTITLES.includes(guide.id))),
        user()?.role === 'owner' ? webSourcesPanel(signal) : null);
    } catch (error) {
      if (!signal.aborted) page.replaceChildren(h('h1.page-title', t('sources')), problem(error, load));
    }
  }

  await load();
}
