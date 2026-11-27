import { api } from '../api.js';
import { t, ago, shortDate } from '../i18n.js';
import * as store from '../store.js';
import { CLOUD_CONSOLE, isCloud } from '../cloud.js';
import { h, icon, avatar, problem, skeletonLines, setTitle, empty, serviceName } from '../ui.js';

function linkRow(label, href) {
  return h('li', h('a.list-row.list-link', { href },
    h('div.list-main', h('div.list-label', label)), icon('chevron', 'list-chevron')));
}

function actionError(error) {
  const messages = {
    incorrect_passphrase: 'incorrectPassphrase',
    passphrase_unchanged: 'passphraseUnchanged',
    weak_passphrase: 'passwordTooShort',
    invalid_email: 'invalidInviteEmail',
    too_many_attempts: 'tooMany',
    busy: 'tooMany',
  };
  return t(messages[error.code] || (error.offline ? 'noAnswer' : 'loadFailed'));
}

function action(label, operation, status, signal, confirmation) {
  const button = h('button.btn-text', { type: 'button', onClick: async () => {
    if (confirmation && !window.confirm(confirmation)) return;
    button.disabled = true;
    status.textContent = '';
    try {
      await operation();
    } catch (error) {
      if (!signal.aborted) status.textContent = actionError(error);
    } finally {
      if (!signal.aborted) button.disabled = false;
    }
  } }, label);
  return button;
}

function listRow(label, detail, button) {
  return h('li.list-row', h('div.list-main', h('div.list-label', label), h('div.list-detail', detail)), button);
}

function listSlot(signal, request, render, emptyKey) {
  const node = h('div.list-slot', skeletonLines(2, 'list-skeleton'));
  async function load() {
    try {
      const rows = render(await request({ signal }));
      if (!signal.aborted) node.replaceChildren(rows.length ? h('ul.list', rows) : empty(t(emptyKey)));
    } catch (error) {
      if (!signal.aborted) node.replaceChildren(problem(error, load));
    }
  }
  return { node, load };
}

/** The owner's view of every key loan, the switch for members, and "take back" on each (onboarding-and-key-loans). */
function loanSection(signal) {
  const status = h('p.field-hint', { role: 'status' });
  const toggle = h('input.switch', { type: 'checkbox', role: 'switch', disabled: true });
  const loans = listSlot(signal, async (opts) => {
    const data = await api.loans(opts);
    toggle.checked = data.membersMayLend;
    toggle.disabled = false;
    return data.all;
  }, (items) => items.map((loan) => listRow(
    t('loanLine', { lender: loan.lenderName, borrower: loan.borrowerName }),
    [serviceName(loan.service), t('lentSince', { date: shortDate(loan.createdAt) })].join(' · '),
    action(t('takeBack'), async () => {
      await api.takeBack(loan.borrowerId, loan.service);
      await loans.load();
    }, status, signal),
  )), 'noLoans');
  toggle.addEventListener('change', async () => {
    toggle.disabled = true;
    status.textContent = '';
    try {
      await api.setLending(toggle.checked);
      await loans.load();
    } catch (error) {
      toggle.checked = !toggle.checked;
      if (!signal.aborted) status.textContent = actionError(error);
    } finally {
      toggle.disabled = false;
    }
  });
  return {
    node: h('section.key-loans', h('h2.section-title', t('keyLoans')), h('p.lead', t('keyLoansIntro')),
      h('label.setting-row', h('span.setting-label', t('membersMayLend')), toggle), loans.node, status),
    load: loans.load,
  };
}

function ownerSections(me, signal) {
  const inviteStatus = h('p.field-hint', { role: 'status' });
  const memberStatus = h('p.field-hint', { role: 'status' });
  const issued = h('div.invite-output', { 'aria-live': 'polite' });
  let issuedId;
  const invites = listSlot(signal, api.invites, (items) => items.map((invite) => listRow(
    invite.email || t('legacyInvitation'), t('inviteCreated', { date: shortDate(invite.expiresAt) }),
    action(t('cancelInvitation'), async () => {
      await api.revokeInvite(invite.id);
      if (invite.id === issuedId) issued.replaceChildren();
      await invites.load();
    },
      inviteStatus, signal, t('confirmCancelInvitation')),
  )), 'noPendingInvites');
  const date = new Intl.DateTimeFormat(document.documentElement.lang, { dateStyle: 'medium' });
  const members = listSlot(signal, api.members, (items) => items.map((member) => listRow(
    member.name, [
      t(member.role === 'owner' ? 'owner' : 'member'),
      t('memberSince', { date: date.format(member.createdAt) }),
      member.lastSeenAt != null ? t('lastUsed', { when: ago(member.lastSeenAt) }) : null,
      t(member.deviceCount === 1 ? 'oneActiveDevice' : 'activeDevices', { count: member.deviceCount }),
    ].filter(Boolean).join(' · '),
    member.id !== me.id && member.role === 'member' ? action(t('removeMember'), async () => {
      await api.removeMember(member.id);
      await members.load();
    }, memberStatus, signal, t('confirmMemberRemoval', { name: member.name })) : null,
  )), 'noMembers');
  const email = h('input.field', { id: 'invite-email', type: 'email', name: 'email', required: true, maxlength: 254 });
  const invite = h('button.btn.btn-secondary', { type: 'submit' }, t('inviteMember'));
  const form = h('form.account-form', { onSubmit: async (event) => {
    event.preventDefault();
    inviteStatus.textContent = '';
    issued.replaceChildren();
    invite.disabled = true;
    try {
      const data = await api.invite(email.value.trim());
      if (signal.aborted) return;
      email.value = '';
      issuedId = data.id;
      issued.replaceChildren(h('p.lead', t('inviteCreated', { date: shortDate(data.expiresAt) })),
        h('label.source-field', t('inviteCode'), h('input.field', {
          readonly: true, value: data.code, onFocus: (event) => event.target.select(),
        })));
      await invites.load();
    } catch (error) {
      if (!signal.aborted) inviteStatus.textContent = actionError(error);
    } finally {
      if (!signal.aborted) invite.disabled = false;
    }
  } }, h('label.field-label', { for: email.id }, t('inviteEmail')), email, invite);
  const loans = loanSection(signal);
  return {
    node: h('div',
      h('section.account-invite', h('h2.section-title', t('invitations')), h('p.lead', t('inviteAccessHint')),
        form, issued, invites.node, inviteStatus),
      h('section', h('h2.section-title', t('members')), members.node, memberStatus), loans.node),
    load: () => Promise.all([invites.load(), members.load(), loans.load()]),
  };
}

function passwordSection(signal, reloadDevices) {
  const status = h('p.field-hint', { role: 'status' });
  const current = h('input.field', { id: 'account-password-current', type: 'password', autocomplete: 'current-password',
    required: true, maxlength: 1024 });
  const next = h('input.field', { id: 'account-password-next', type: 'password', autocomplete: 'new-password',
    required: true, minlength: 12, maxlength: 1024, 'aria-describedby': 'account-password-hint' });
  const submit = h('button.btn.btn-secondary', { type: 'submit' }, t('changePassphrase'));
  return h('section', h('h2.section-title', t('passwordSection')), h('form.account-form', { onSubmit: async (event) => {
    event.preventDefault();
    status.textContent = '';
    submit.disabled = true;
    try {
      await api.changePassphrase(current.value, next.value);
      if (signal.aborted) return;
      event.target.reset();
      status.textContent = t('passwordChanged');
      await reloadDevices();
    } catch (error) {
      if (!signal.aborted) status.textContent = actionError(error);
    } finally {
      if (!signal.aborted) submit.disabled = false;
    }
  } }, h('label.field-label', { for: current.id }, t('currentPassphrase')), current,
  h('label.field-label', { for: next.id }, t('newPassphrase')), next,
  h('p.field-hint', { id: 'account-password-hint' }, t('passwordHint')), submit, status));
}

export async function render({ root, signal, signOut }) {
  setTitle(t('account'));
  const me = store.user();
  const profile = store.currentProfile();
  const deviceStatus = h('p.field-hint', { role: 'status' });
  const revokeOthers = action(t('revokeOtherDevices'), async () => {
    await api.revokeOtherSessions();
    if (signal.aborted) return;
    deviceStatus.textContent = t('otherDevicesRevoked');
    await devices.load();
  }, deviceStatus, signal, t('confirmRevokeOtherDevices'));
  revokeOthers.hidden = true;
  const devices = listSlot(signal, api.sessions, ({ sessions }) => {
    revokeOthers.hidden = isCloud() || !sessions.some((s) => !s.current);
    return sessions.map((s) => listRow(s.deviceName || t('deviceName'),
      s.current ? t('thisDevice') : t('lastUsed', { when: ago(s.lastUsedAt) }),
      s.current ? null : action(t('revoke'), async () => { await api.revokeSession(s.id); await devices.load(); },
        deviceStatus, signal)));
  }, 'noDevices');
  const owner = !isCloud() && me?.role === 'owner' ? ownerSections(me, signal) : null;
  root.append(h('div.page.page-narrow',
    h('h1.page-title', t('account')),
    h('div.account-head', profile ? avatar(profile, 'avatar-medium') : null,
      h('div', h('div.account-name', me?.name || ''),
        h('div.account-role', t(me?.role === 'owner' ? 'owner' : 'member')))),
    h('ul.list', linkRow(t('switchProfile'), '#/profiles'),
      isCloud() ? linkRow(t('cloudConsole'), CLOUD_CONSOLE) : linkRow(t('sources'), '#/sources'),
      linkRow(t('linkTv'), isCloud() ? '/web/link' : '/link'), linkRow(t('credits'), '#/credits')),
    h('section', h('h2.section-title', t('devices')), devices.node, revokeOthers, deviceStatus),
    isCloud() ? null : passwordSection(signal, devices.load), owner?.node,
    h('div.page-actions', h('button.btn.btn-secondary', { type: 'button', onClick: signOut }, t('signOut')))));
  await Promise.all([devices.load(), owner?.load()]);
}
