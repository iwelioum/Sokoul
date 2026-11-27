import { api } from '../api.js';
import { t, ago } from '../i18n.js';
import * as store from '../store.js';
import { isCloud } from '../cloud.js';
import { h, icon, problem, skeletonLines, setTitle, empty } from '../ui.js';

/*
 * The owner's control centre (openspec/changes/control-centre): state, alerts, members, backups, the emergency
 * switches and the owner's own action log. PC server only; a member never reaches it (the server answers 403).
 */

/** "1 compte" / "3 comptes": the `One` key for exactly one. */
const count = (key, n, name = 'count') => t(n === 1 ? `${key}One` : key, { [name]: n });

const PART_LABELS = { database: 'adminPartDatabase', vault: 'adminPartVault', disk: 'adminPartDisk' };

function row(label, detail, extra = null) {
  return h('li.list-row', h('div.list-main', h('div.list-label', label), detail ? h('div.list-detail', detail) : null), extra);
}

function alertText(alert) {
  if (alert.id === 'domain_soon') return alert.days === 0 ? t('adminAlertDomainToday') : count('adminAlertDomainSoon', alert.days, 'days');
  if (alert.id === 'domain_expired') return count('adminAlertDomainExpired', alert.days, 'days');
  if (alert.id === 'logins_locked') return count('adminAlertLoginsLocked', alert.count);
  if (alert.id === 'providers_failing') return count('adminAlertProvidersFailing', alert.count);
  const keys = { vault_missing: 'adminAlertVault', disk_low: 'adminAlertDisk', no_recent_backup: 'adminAlertBackup' };
  return t(keys[alert.id] || 'adminAlertOther');
}

// Readable targets only: a site and its access, a switch, a date, a count. Member and invite ids stay hidden.
const SHOWN_TARGETS = new Set(['site_access', 'provider_switch', 'lending', 'domain_date', 'revoke_all']);

function logText(entry, siteName) {
  const key = `adminLog_${entry.action}`;
  const text = t(key);
  const label = text === key ? entry.action : text;
  if (!SHOWN_TARGETS.has(entry.action) || !entry.target) return label;
  if (entry.action === 'provider_switch') {
    const [id, access] = entry.target.split('=');
    return `${label} · ${siteName(id)} : ${t(access === 'off' ? 'adminProviderOff' : 'adminProviderOn')}`;
  }
  if (entry.action === 'site_access') {
    const [site, access] = entry.target.split('=');
    return `${label} · ${siteName(site)} : ${t(`access_${access}`)}`;
  }
  if (entry.action === 'lending') return `${label} · ${t(entry.target === 'on' ? 'adminOn' : 'adminOff')}`;
  if (entry.action === 'revoke_all') return `${label} (${Number(entry.target)})`;
  return `${label} · ${entry.target}`;
}

function uptime(seconds) {
  const days = Math.floor(seconds / 86400);
  const hours = Math.floor((seconds % 86400) / 3600);
  return days > 0 ? t('adminUptimeDays', { days, hours }) : t('adminUptimeHours', { hours, minutes: Math.floor((seconds % 3600) / 60) });
}

function switchButton(label, confirmation, operation, status, signal) {
  const button = h('button.btn.btn-secondary', { type: 'button', onClick: async () => {
    if (confirmation && !window.confirm(confirmation)) return;
    button.disabled = true;
    status.textContent = '';
    try {
      await operation();
    } catch (error) {
      if (!signal.aborted) status.textContent = t(error.offline ? 'noAnswer' : 'loadFailed');
    } finally {
      if (!signal.aborted) button.disabled = false;
    }
  } }, label);
  return button;
}

/** What a provider is doing now, in a few words. */
function providerState(provider) {
  if (provider.access === 'off') return t(provider.rights === 'unverified_site' ? 'access_off' : 'adminProviderOff');
  if (provider.resting) return t('adminProviderResting');
  if (provider.rights === 'unverified_site') return t(`access_${provider.access}`);
  return t('adminProviderOn');
}

/** Calls and failures over the last day, or why there is no count. */
function providerUse(provider) {
  if (provider.calls == null) return t('adminProviderUncounted');
  if (provider.calls === 0) return t('adminProviderNoCalls');
  const calls = count('adminProviderCalls', provider.calls);
  return provider.failures ? `${calls} · ${count('adminProviderFailures', provider.failures)}` : calls;
}

export async function render({ root, signal }) {
  setTitle(t('adminTitle'));
  const page = h('div.page.page-narrow.admin-page', h('h1.page-title', t('adminTitle')));
  root.append(page);
  if (isCloud()) {
    page.append(h('p.lead', t('adminAtHome')));
    return;
  }
  if (store.user()?.role !== 'owner') {
    page.append(empty(t('adminOwnerOnly')));
    return;
  }
  const body = h('div.admin-body', skeletonLines(6, 'list-skeleton'));
  page.append(body);

  // A message that must outlive the reload that follows an action ("3 appareils déconnectés.").
  let notice = '';

  async function load() {
    let data;
    let sites = [];
    try {
      [data, sites] = await Promise.all([api.adminOverview({ signal }), api.providers({ signal }).catch(() => [])]);
    } catch (error) {
      if (!signal.aborted) body.replaceChildren(problem(error, load));
      return;
    }
    if (signal.aborted) return;
    const { health, alerts, members, backups, domain, remoteOff, log } = data;
    const providers = data.providers || [];
    const names = new Map([...sites, ...providers].map((site) => [site.id, site.name]));
    const siteName = (id) => names.get(id) || id;
    const date = new Intl.DateTimeFormat(document.documentElement.lang, { dateStyle: 'medium', timeStyle: 'short' });

    const state = h('section', h('h2.section-title', t('adminState')), h('ul.list',
      row(t(health.status === 'ok' ? 'adminStatusOk' : 'adminStatusDegraded'),
        [t('adminVersion', { version: health.version }), t('adminApi', { api: health.api }), uptime(health.uptimeSeconds)].join(' · ')),
      ...health.parts.map((part) => row(t(PART_LABELS[part.name] || part.name),
        part.name === 'disk' ? t('adminDiskFree', { gib: parseInt(part.detail, 10) || 0 }) : null,
        h('span.admin-mark', { 'data-ok': String(part.ok) }, part.ok ? t('adminOk') : t('adminCheck')))),
      row(t('adminResting'), health.openCircuits.length ? health.openCircuits.map(siteName).join(', ') : t('adminNoneResting'))));

    const alertList = h('section', h('h2.section-title', t('adminAlerts')), alerts.length
      ? h('ul.list', alerts.map((alert) => row(alertText(alert), t(alert.level === 'critical' ? 'adminCritical' : 'adminWarning'))))
      : empty(t('adminNoAlerts')));

    const dateStatus = h('p.field-hint', { role: 'status' });
    const dateField = h('input.field', { id: 'admin-domain', type: 'date', value: domain.renewBy || '' });
    const domainForm = h('form.account-form', { onSubmit: async (event) => {
      event.preventDefault();
      dateStatus.textContent = '';
      try {
        await api.adminDomain(dateField.value || null);
        if (!signal.aborted) await load();
      } catch (error) {
        if (!signal.aborted) dateStatus.textContent = t(error.code === 'invalid_date' ? 'adminInvalidDate' : 'loadFailed');
      }
    } }, h('label.field-label', { for: dateField.id }, t('adminDomainDate')), dateField,
    h('button.btn.btn-secondary', { type: 'submit' }, t('adminSave')));
    const domainSection = h('section', h('h2.section-title', t('adminDomain')),
      h('p.lead', domain.daysLeft == null ? t('adminDomainUnset') : domain.daysLeft < 0 ? t('adminDomainPassed')
        : domain.daysLeft === 0 ? t('adminAlertDomainToday') : count('adminDomainLeft', domain.daysLeft, 'days')),
      domainForm, dateStatus);

    const people = h('section', h('h2.section-title', t('adminPeople')), h('ul.list',
      row(count('adminMembersCount', members.total), count('adminDevicesCount', members.devices)),
      row(count('adminInvitesCount', members.invites), null),
      // The app versions in use (Sokoul-Client), newest devices first; a device that never said is "unknown".
      ...(data.clients || []).map((c) => row(c.client ? c.client.replace('/', ' ') : t('adminClientUnknown'), count('adminDevicesCount', c.devices))),
      h('li', h('a.list-row.list-link', { href: '#/account' }, h('div.list-main', h('div.list-label', t('adminManageMembers'))), icon('chevron', 'list-chevron')))));

    const backupSection = h('section', h('h2.section-title', t('adminBackups')), h('ul.list',
      row(backups.newestAt ? t('adminBackupNewest', { when: ago(backups.newestAt) }) : t('adminBackupNone'),
        count('adminBackupCount', backups.count))),
      h('p.lead', t('adminBackupHow')), h('pre.admin-command', '.\\tools\\server.ps1 backup'));

    const emergencyStatus = h('p.field-hint', { role: 'status' }, notice);
    notice = '';
    const emergency = h('section.admin-emergency', h('h2.section-title', t('adminEmergency')),
      h('p.lead', t(remoteOff ? 'adminRemoteIsOff' : 'adminRemoteIsOn')),
      h('div.page-actions',
        switchButton(t(remoteOff ? 'adminRemoteRestore' : 'adminRemoteCut'),
          remoteOff ? null : `${t('adminConfirmCut')}${data.viaTunnel ? `\n\n${t('adminConfirmCutAway')}` : ''}`,
          async () => { await api.adminRemote(!remoteOff); if (!signal.aborted) await load(); }, emergencyStatus, signal),
        switchButton(t('adminRevokeAll'), t('adminConfirmRevokeAll'), async () => {
          const { revoked } = await api.adminRevokeAll();
          if (signal.aborted) return;
          notice = count('adminRevoked', revoked);
          await load();
        }, emergencyStatus, signal)),
      emergencyStatus);

    // Each outside service: its state, its use over a day, and the switch. A licensed service is on or off for
    // everyone; a site keeps its three choices (off, only me, all members), the same as in Sources.
    const providerStatus = h('p.field-hint', { role: 'status' });
    const providerRow = (provider) => {
      let control;
      if (provider.rights === 'unverified_site') {
        control = h('select.setting-select', { 'aria-label': t('whoMayUse', { name: provider.name }) },
          ['off', 'owner', 'all'].map((value) => h('option', { value, selected: value === provider.access }, t(`access_${value}`))));
        control.addEventListener('change', async () => {
          control.disabled = true;
          providerStatus.textContent = '';
          try {
            await api.setProviderAccess(provider.id, control.value);
            if (!signal.aborted) await load();
          } catch (error) {
            if (signal.aborted) return;
            control.value = provider.access;
            control.disabled = false;
            providerStatus.textContent = t(error.offline ? 'noAnswer' : 'loadFailed');
          }
        });
      } else {
        const off = provider.access === 'off';
        control = switchButton(t(off ? 'adminProviderRestore' : 'adminProviderCut'),
          off ? null : t('adminConfirmProviderCut', { name: provider.name }),
          async () => { await api.setProviderAccess(provider.id, off ? 'all' : 'off'); if (!signal.aborted) await load(); },
          providerStatus, signal);
      }
      return row(provider.name, [providerState(provider), providerUse(provider)].join(' · '), control);
    };
    const providerSection = providers.length ? h('section', h('h2.section-title', t('adminProviders')),
      h('p.lead', t('adminProvidersHint')),
      h('ul.list', providers.map(providerRow)), providerStatus) : null;

    const journal = h('section', h('h2.section-title', t('adminLog')), h('p.lead', t('adminLogHint')), log.length
      ? h('ul.list', log.map((entry) => row(logText(entry, siteName), date.format(entry.at))))
      : empty(t('adminLogEmpty')));

    body.replaceChildren(...[alertList, state, emergency, providerSection, people, domainSection, backupSection, journal].filter(Boolean));
  }
  await load();
}

