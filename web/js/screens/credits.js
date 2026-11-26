import { t } from '../i18n.js';
import { h, setTitle } from '../ui.js';

// The notices the providers' terms ask for (docs/providers/PROVIDER_COMPLIANCE.md). TMDB's sentence is required as is.
const CREDITS = [
  ['TMDB', 'https://www.themoviedb.org', 'creditTmdb'],
  ['AniList', 'https://anilist.co', 'creditAnilist'],
  ['MangaDex', 'https://mangadex.org', 'creditMangadex'],
  ['OpenSubtitles', 'https://www.opensubtitles.com', 'creditOpensubtitles'],
  ['Subdl', 'https://subdl.com', 'creditSubdl'],
  ['fanart.tv', 'https://fanart.tv', 'creditFanart'],
  ['OMDb', 'https://www.omdbapi.com', 'creditOmdb'],
  ['TheTVDB', 'https://thetvdb.com', 'creditTvdb'],
  ['TVmaze', 'https://www.tvmaze.com', 'creditTvmaze'],
  ['ESPN', 'https://www.espn.com', 'creditEspn'],
];

export async function render({ root }) {
  setTitle(t('credits'));
  root.append(h('div.page.page-narrow.credits',
    h('h1.page-title', t('credits')),
    h('p.lead', t('creditsIntro')),
    h('ul.list', CREDITS.map(([name, url, key]) => h('li.list-row',
      h('div.list-main',
        h('div.list-label', h('a', { href: url, target: '_blank', rel: 'noopener noreferrer' }, name)),
        h('div.list-detail', t(key)))))),
    h('p.field-hint', t('creditsPrivate'))));
}
