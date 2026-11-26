import { api } from '../api.js';
import { t } from '../i18n.js';
import { h, icon, problem, skeletonLines, setTitle } from '../ui.js';

// Every member brings their own keys (owner's decision, 2026-11-26): this page leads from an empty account to a
// working one. The guides themselves live on each service's page (#/sources/<id>).
const TIERS = [
  ['essential', ['tmdb']],
  ['recommended', ['realdebrid', 'opensubtitles', 'subdl', 'iptv']],
  ['optional', ['fanart', 'omdb', 'tvdb', 'watchmode', 'tastedive', 'motn']],
];

function stateOf(id, own, received) {
  if (own.get(id)?.verdict === 'accepted') return ['done', t('startOwnKey')];
  const loan = received.find((l) => l.service === id);
  if (loan) return ['lent', t('lentBy', { name: loan.lenderName })];
  if (own.get(id)) return ['todo', t('verdictRefused')];
  return ['todo', t('startTodo')];
}

export async function render({ root, signal }) {
  setTitle(t('startTitle'));
  const page = h('div.page.page-narrow.start');
  root.append(page);

  async function load() {
    page.replaceChildren(h('h1.page-title', t('startTitle')), skeletonLines(6));
    try {
      const [guides, credentials, loans] = await Promise.all([api.guides({ signal }), api.credentials({ signal }),
        api.loans({ signal }).catch(() => ({ received: [] }))]);
      if (signal.aborted) return;
      const byId = new Map(guides.map((g) => [g.id, g]));
      const own = new Map(credentials.map((c) => [c.service, c]));
      const received = loans.received || [];
      const essentials = TIERS[0][1];
      const ready = essentials.filter((id) => stateOf(id, own, received)[0] !== 'todo').length;
      const row = (id) => {
        const guide = byId.get(id);
        if (!guide) return null;
        const [kind, text] = stateOf(id, own, received);
        return h('li', h('a.start-row', { href: '#/sources/' + id },
          h('span.start-mark.start-' + kind, { 'aria-hidden': 'true' }, kind === 'todo' ? '' : '\u2713'),
          h('span.start-main', h('strong', guide.name), h('span.start-detail', guide.adds),
            h('span.start-detail.start-state', [text, guide.cost].filter(Boolean).join(' \u00b7 '))),
          icon('chevron', 'start-chevron')));
      };
      page.replaceChildren(
        h('h1.page-title', t('startTitle')),
        h('p.lead', t('startIntro')),
        h('p.start-progress', { role: 'status' }, t(ready === essentials.length ? 'startReady' : 'startProgress',
          { done: ready, total: essentials.length })),
        ...TIERS.map(([tier, ids]) => h('section.start-tier',
          h('h2.section-title', t('tier_' + tier)), h('p.field-hint', t('tierHint_' + tier)),
          h('ul.start-list', ids.map(row).filter(Boolean)))),
        ready === essentials.length ? h('div.page-actions', h('a.btn.btn-primary', { href: '#/home' }, h('span', t('startDone')))) : null);
    } catch (error) {
      if (!signal.aborted) page.replaceChildren(h('h1.page-title', t('startTitle')), problem(error, load));
    }
  }
  await load();
}
