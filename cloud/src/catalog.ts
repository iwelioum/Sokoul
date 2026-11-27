// The web client's catalogue with the PC off (openspec/changes/web-online): the PC server's `/api/catalog/*`
// (Catalog.kt, Editorial.kt) on TMDB, same JSON shapes, so the web client keeps one code path.
//
// One shared TMDB key (Worker secret TMDB_KEY): a v3 API key or a Read Access Token, sent only upstream.
// Public metadata can be cached for six hours where the edge Cache API is available.
// No video, no Real-Debrid, no streaming site here.

import plans from './plans.json';
import { ApiError, Env } from './util';
import { Animation, boundedId, boundedPage } from './animation';
import { Sagas } from './sagas';

type J = Record<string, any>;
type L = { en: string; fr: string };

const IMAGE_BASE = 'https://image.tmdb.org/t/p/';
const IMAGE_PATH = /^\/[A-Za-z0-9_.-]+\.(jpg|jpeg|png|svg|webp)$/i;
const KINDS = new Set(['movie', 'tv']);
const YOUTUBE_KEY = /^[A-Za-z0-9_-]{11}$/;
/** Languages whose script a French or English reader cannot read (ui/SmartPoster.kt). */
const UNREADABLE = new Set(['ja', 'zh', 'cn', 'ko', 'th', 'ar', 'he', 'fa', 'hi', 'ta', 'te', 'ru', 'uk', 'el', 'bg', 'ka']);
const MAX_CONTINUE = 20;
const CACHE_SECONDS = 6 * 60 * 60;
function seasonAt(date: Date) {
  const month = date.getUTCMonth() + 1;
  return { season: month < 4 ? 'WINTER' : month < 7 ? 'SPRING' : month < 10 ? 'SUMMER' : 'FALL', year: date.getUTCFullYear() };
}
function seasonMarker(marker: string) {
  const now = new Date();
  return seasonAt(marker === 'next' ? new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth() + 3, 1)) : now);
}

export interface CatalogItem {
  kind: string; id: number; title: string; year?: number | null; poster?: string | null; backdrop?: string | null;
  resume?: unknown; date?: string | null;
}
export interface ShelfPage { items: CatalogItem[]; more: boolean }

export function image(path: unknown, size: string): string | null {
  const p = typeof path === 'string' ? path.trim() : '';
  return IMAGE_PATH.test(p) ? IMAGE_BASE + size + p : null;
}

/** `fr-FR` or `en-US` from Accept-Language, French by default (TmdbGateway.languageOf). */
export function languageOf(header: string | null): string {
  for (const part of (header ?? '').split(',')) {
    const tag = part.split(';')[0].trim().toLowerCase();
    if (tag.startsWith('fr')) return 'fr-FR';
    if (tag.startsWith('en')) return 'en-US';
  }
  return 'fr-FR';
}

const local = (text: L, lang: string) => (lang.startsWith('fr') ? text.fr : text.en);
const str = (o: J | undefined, k: string): string | null => (o && typeof o[k] === 'string' ? o[k] : null);
const int = (o: J | undefined, k: string): number | null => (o && typeof o[k] === 'number' && Number.isInteger(o[k]) ? o[k] : null);
const arr = (o: J | undefined, k: string): any[] => (o && Array.isArray(o[k]) ? o[k] : []);
const objs = (list: any[]): J[] => list.filter((x) => x && typeof x === 'object' && !Array.isArray(x));
const yearOf = (date: string | null) => decimal(date?.slice(0, 4));
const blank = (s: string | null) => (s && s.trim() ? s : null);

/** TMDB results as cards; [kind] null means each entry's own media_type (Catalog.items). */
export function items(entries: any[], kind: string | null): CatalogItem[] {
  const out: CatalogItem[] = [];
  for (const x of objs(entries)) {
    const k = kind ?? str(x, 'media_type');
    if (!k || !KINDS.has(k)) continue;
    const id = int(x, 'id');
    const movie = k === 'movie';
    const title = str(x, movie ? 'title' : 'name');
    if (id === null || title === null) continue;
    const date = str(x, movie ? 'release_date' : 'first_air_date');
    out.push({ kind: k, id, title, year: yearOf(date), poster: image(x.poster_path, 'w342'), backdrop: image(x.backdrop_path, 'w780'), date });
  }
  return out;
}

const more = (data: J, page: number) => page < Math.min(500, int(data, 'total_pages') ?? page);

export class Tmdb {
  /** Upstream calls (cache misses), for tests. */
  fetches = 0;
  constructor(private readonly env: Env) {}

  async get(path: string, params: Record<string, string>, language: string, useCache = true): Promise<J> {
    const key = this.env.TMDB_KEY;
    if (!key) throw new ApiError(503, 'catalog_unavailable');
    const sorted = Object.keys(params).sort().map((k) => [k, params[k]] as const);
    const query = new URLSearchParams([['language', language], ...sorted]);
    // Search text is sent to TMDB for the request, but is never retained in a shared cache key.
    const cacheUrl = `https://tmdb.cache.sokoul/3/${path}?${query}`;
    const shared = useCache && (!path.startsWith('search/') || path === 'search/keyword');
    const cache = shared && typeof caches !== 'undefined' ? caches.default : null;
    try {
      const hit = await cache?.match(cacheUrl);
      if (hit) return await hit.json<J>();
    } catch { /* Cache API may be unavailable under Cloudflare Access. */ }
    this.fetches++;
    let res: Response;
    try {
      // A v3 API key (32 hex characters, what the apps use) goes in the query; a Read Access Token in the header.
      // Either way it is only in this upstream request, never in a cache key, a log or an answer.
      const v3 = /^[0-9a-f]{32}$/i.test(key);
      const upstream = `https://api.themoviedb.org/3/${path}?${query}${v3 ? `&api_key=${encodeURIComponent(key)}` : ''}`;
      res = await fetch(upstream, {
        headers: v3 ? { accept: 'application/json' } : { accept: 'application/json', authorization: `Bearer ${key}` },
        redirect: 'manual',
      });
    } catch {
      throw new ApiError(502, 'tmdb_unavailable');
    }
    if (res.status === 404) throw new ApiError(404, 'not_found');
    if (!res.ok) throw new ApiError(502, 'tmdb_unavailable');
    const text = await res.text();
    let body: J;
    try { body = JSON.parse(text); } catch { throw new ApiError(502, 'tmdb_unavailable'); }
    if (!body || typeof body !== 'object' || Array.isArray(body)) throw new ApiError(502, 'tmdb_unavailable');
    try {
      await cache?.put(cacheUrl, new Response(text, { headers: { 'content-type': 'application/json', 'cache-control': `public, max-age=${CACHE_SECONDS}` } }));
    } catch { /* The catalogue must still work when the cache is unavailable. */ }
    return body;
  }
}

// --- Catalog.kt ------------------------------------------------------------------------------------------------------

function artworkOf(o: J, language: string) {
  const images = o.images as J | undefined;
  const logos = objs(arr(images, 'logos'));
  const english = logos.find((l) => str(l, 'iso_639_1') === 'en');
  const chosen = UNREADABLE.has(str(o, 'original_language') ?? '')
    ? english
    : logos.find((l) => str(l, 'iso_639_1') === language.slice(0, 2)) ?? english ?? logos[0];
  const logoPath = str(chosen, 'file_path')?.replace('.svg', '.png');
  const clean = str(objs(arr(images, 'posters')).find((p) => p.iso_639_1 == null), 'file_path');
  const backdrop = str(objs(arr(images, 'backdrops')).find((p) => p.iso_639_1 == null), 'file_path') ?? str(o, 'backdrop_path');
  return { cleanPoster: clean, backdrop, logo: logoPath ? image(logoPath, 'w500') : null };
}

function certification(o: J, movie: boolean): string | null {
  const countries = objs(arr(o[movie ? 'release_dates' : 'content_ratings'], 'results'));
  for (const country of ['FR', 'US']) {
    const entry = countries.find((c) => str(c, 'iso_3166_1') === country);
    if (!entry) continue;
    const value = movie
      ? objs(arr(entry, 'release_dates')).map((d) => blank(str(d, 'certification'))).find((v) => v)
      : str(entry, 'rating');
    if (value && value.trim()) return value;
  }
  return null;
}

/** AlertRules (core/pc/data): what a followed title has new. Kept to the marker the title page shows. */
function newsMarker(kind: string, o: J, today: string): string | null {
  if (kind === 'movie') {
    return hasAired(str(o, 'release_date'), today) ? 'released' : null;
  }
  const latest = o.last_episode_to_air as J | undefined;
  const date = str(latest, 'air_date');
  const s = int(latest, 'season_number');
  const e = int(latest, 'episode_number');
  return hasAired(date, today) && s !== null && e !== null ? `S${s}E${e}` : null;
}

function hasAired(date: string | null, today: string): boolean {
  if (!date || date > today || !/^\d{4}-\d{2}-\d{2}$/.test(date)) return false;
  const parsed = new Date(`${date}T00:00:00Z`);
  return Number.isFinite(parsed.getTime()) && parsed.toISOString().slice(0, 10) === date;
}

export class Catalog {
  constructor(readonly tmdb: Tmdb, private readonly env: Env) {}

  async title(lang: string, kind: string, id: number) {
    const movie = kind === 'movie';
    const o = await this.tmdb.get(`${kind}/${id}`, {
      append_to_response: `credits,images,videos,recommendations,watch/providers,${movie ? 'release_dates' : 'content_ratings'}`,
      include_image_language: `${lang.slice(0, 2)},en,null`, include_video_language: `${lang.slice(0, 2)},en`,
    }, lang);
    const art = artworkOf(o, lang);
    const credits = o.credits as J | undefined;
    const cast = objs(arr(credits, 'cast')).slice(0, 10).flatMap((c) => {
      const name = str(c, 'name');
      return name ? [{ name, character: blank(str(c, 'character')), photo: image(c.profile_path, 'w185'), id: int(c, 'id') }] : [];
    });
    const seasons = movie ? null : objs(arr(o, 'seasons')).flatMap((s) => {
      const n = int(s, 'season_number');
      return n === null ? [] : [{ number: n, name: str(s, 'name') ?? `Saison ${n}`, episodeCount: int(s, 'episode_count'), poster: image(s.poster_path, 'w342'), airDate: str(s, 'air_date') }];
    }).sort((a, b) => (a.number === 0 ? 1 : 0) - (b.number === 0 ? 1 : 0) || a.number - b.number);
    const region = ((o['watch/providers'] as J | undefined)?.results as J | undefined)?.FR as J | undefined;
    const seen = new Set<string>();
    const watch = ['flatrate', 'free', 'ads', 'rent', 'buy'].flatMap((offer) => objs(arr(region, offer)).flatMap((p) => {
      const name = str(p, 'provider_name');
      if (!name || seen.has(`${name}|${offer}`)) return [];
      seen.add(`${name}|${offer}`);
      return [{ name, type: offer, logo: image(p.logo_path, 'w92') }];
    }));
    const trailerTypes = new Set(['Trailer', 'Teaser', 'Featurette', 'Behind the Scenes']);
    const keys = new Set<string>();
    const trailers = objs(arr(o.videos, 'results')).flatMap((v) => {
      const key = str(v, 'key'); const type = str(v, 'type');
      if (!key || !YOUTUBE_KEY.test(key) || !type || !trailerTypes.has(type) || str(v, 'site') !== 'YouTube' || keys.has(key)) return [];
      keys.add(key);
      return [{ key, name: str(v, 'name') ?? type, type }];
    }).sort((a, b) => (a.type === 'Trailer' ? 0 : 1) - (b.type === 'Trailer' ? 0 : 1)).slice(0, 16);
    const jobs = new Set(['Director', 'Writer', 'Screenplay']);
    const crewIds = new Set<number | null>();
    const crew = objs(arr(credits, 'crew')).flatMap((p) => {
      const job = str(p, 'job'); const name = str(p, 'name'); const pid = int(p, 'id');
      if (!job || !jobs.has(job) || !name || crewIds.has(pid)) return [];
      crewIds.add(pid);
      return [{ name, character: job, photo: image(p.profile_path, 'w185'), id: pid }];
    }).slice(0, 8);
    const box = o.belongs_to_collection as J | undefined;
    const collection = int(box, 'id') !== null && str(box, 'name') ? { id: int(box, 'id'), title: str(box, 'name') } : null;
    const brandNames = new Set<string>();
    const brands = objs([...arr(o, 'networks'), ...arr(o, 'production_companies')])
      .flatMap((b) => (str(b, 'name') ? [{ name: str(b, 'name')!, logo: image(b.logo_path, 'w300') }] : []))
      .sort((a, b) => (b.logo ? 1 : 0) - (a.logo ? 1 : 0))
      .filter((b) => (brandNames.has(b.name) ? false : (brandNames.add(b.name), true))).slice(0, 4);
    const original = str(o, 'original_language');
    const spoken = [...new Set(objs(arr(o, 'spoken_languages')).map((l) => str(l, 'iso_639_1')).filter((l): l is string => !!l && l !== original))].slice(0, 4);
    const release = str(o, movie ? 'release_date' : 'first_air_date');
    const runtime = movie ? int(o, 'runtime') : (arr(o, 'episode_run_time').find((r) => typeof r === 'number') ?? null);
    const rating = typeof o.vote_average === 'number' && o.vote_average > 0 ? o.vote_average : null;
    const link = str(region, 'link');
    return {
      kind, id,
      title: str(o, movie ? 'title' : 'name') ?? str(o, movie ? 'original_title' : 'original_name') ?? '',
      originalTitle: str(o, movie ? 'original_title' : 'original_name'),
      overview: blank(str(o, 'overview')),
      year: yearOf(release),
      runtime: runtime && runtime > 0 ? runtime : null,
      genres: objs(arr(o, 'genres')).map((g) => str(g, 'name')).filter(Boolean),
      rating,
      backdrop: art.backdrop ? image(art.backdrop, 'w1280') : null,
      poster: image(o.poster_path, 'w500'),
      logo: art.logo,
      cast, seasons, releaseDate: release, originalLanguage: original,
      certification: certification(o, movie),
      crew, trailers,
      similar: items(arr(o.recommendations, 'results'), kind).slice(0, 20),
      watch,
      watchLink: link && link.startsWith('https://www.themoviedb.org/') ? link : null,
      collection,
      alertMarker: newsMarker(kind, o, today()),
      tagline: blank(str(o, 'tagline')),
      brands, spokenLanguages: spoken,
      seasonCount: movie ? null : ((int(o, 'number_of_seasons') ?? 0) > 0 ? int(o, 'number_of_seasons') : null),
      director: movie
        ? str(objs(arr(credits, 'crew')).find((c) => str(c, 'job') === 'Director'), 'name')
        : str(objs(arr(o, 'created_by'))[0], 'name'),
      cleanPoster: art.cleanPoster ? image(art.cleanPoster, 'w500') : null,
    };
  }

  async artwork(lang: string, kind: string, id: number) {
    const o = await this.tmdb.get(`${kind}/${id}`, { append_to_response: 'images', include_image_language: `${lang.slice(0, 2)},en,null` }, lang);
    const art = artworkOf(o, lang);
    return {
      cleanPoster: art.cleanPoster ? image(art.cleanPoster, 'w342') : null,
      backdrop: art.backdrop ? image(art.backdrop, 'w780') : null,
      logo: art.logo,
      genre: objs(arr(o, 'genres')).map((g) => str(g, 'name')).find(Boolean) ?? null,
    };
  }

  async season(lang: string, id: number, season: number) {
    const o = await this.tmdb.get(`tv/${id}/season/${season}`, {}, lang);
    const episodes = objs(arr(o, 'episodes')).flatMap((e) => {
      const n = int(e, 'episode_number');
      return n === null ? [] : [{ number: n, name: str(e, 'name'), overview: blank(str(e, 'overview')), still: image(e.still_path, 'w300'), runtime: int(e, 'runtime'), airDate: str(e, 'air_date') }];
    });
    return { id, season, name: str(o, 'name'), episodes };
  }

  async search(lang: string, query: string, page: number, filter: string | null) {
    const q = query.trim();
    if (!q) return { items: [], people: [], more: false };
    const search = filter ?? 'multi';
    const params: Record<string, string> = { query: q, include_adult: 'false' };
    if (page > 1) params.page = String(page);
    const o = await this.tmdb.get(`search/${search}`, params, lang);
    const people = objs(arr(o, 'results')).flatMap((x) => {
      if (search !== 'person' && str(x, 'media_type') !== 'person') return [];
      const id = int(x, 'id'); const name = str(x, 'name');
      return id === null || !name ? [] : [{ name, character: str(x, 'known_for_department'), photo: image(x.profile_path, 'w185'), id }];
    });
    const titles = search === 'person' ? [] : items(arr(o, 'results'), filter);
    return { items: titles, people, more: more(o, page) };
  }

  async person(lang: string, id: number) {
    const body = await this.tmdb.get(`person/${id}`, { append_to_response: 'combined_credits' }, lang);
    const credits = body.combined_credits as J | undefined;
    const jobs = new Set(['Director', 'Writer', 'Creator', 'Screenplay']);
    const all = [...arr(credits, 'cast'), ...objs(arr(credits, 'crew')).filter((c) => jobs.has(str(c, 'job') ?? ''))];
    const ranked = objs(all).sort((a, b) => (typeof b.popularity === 'number' ? b.popularity : 0) - (typeof a.popularity === 'number' ? a.popularity : 0));
    const titles = distinct(items(ranked, null).filter((i) => i.poster || i.backdrop)).slice(0, 72);
    return { name: str(body, 'name') ?? '', photo: image(body.profile_path, 'w342'), biography: str(body, 'biography'), knownFor: str(body, 'known_for_department'), titles };
  }

  async browse(lang: string, section: string, page: number) {
    const choice: Record<string, [string, Record<string, string>]> = {
      movies: ['movie', { region: 'FR' }],
      series: ['tv', {}],
      anime: ['tv', { with_genres: '16', with_origin_country: 'JP' }],
    };
    if (!Object.hasOwn(choice, section)) throw new ApiError(404, 'not_found');
    const c = choice[section];
    const data = await this.tmdb.get(`discover/${c[0]}`, { ...c[1], page: String(page), include_adult: 'false', sort_by: 'popularity.desc' }, lang);
    return { items: items(arr(data, 'results'), c[0]), more: more(data, page) };
  }

  async collection(lang: string, id: string) {
    const n = decimal(id);
    if (n === null || n <= 0 || n > 2_147_483_647) throw new ApiError(404, 'not_found');
    const data = await this.tmdb.get(`collection/${n}`, {}, lang);
    const title = str(data, 'name');
    if (title === null) throw new ApiError(404, 'not_found');
    const films = items(arr(data, 'parts'), 'movie').sort((a, b) => (a.date ?? '').localeCompare(b.date ?? ''));
    return { title, items: films };
  }

  /** What [profile] started and did not finish, most recent first, one entry per title (Catalog.continueWatching). */
  async continueWatching(userId: string, profile: string): Promise<CatalogItem[]> {
    const rows = await this.env.DB.prepare(
      'SELECT kind, tmdb_id, season, episode, position_ms, duration_ms, title, subtitle, image FROM sync_resume ' +
      'WHERE user_id = ? AND profile_id = ? AND deleted = 0 AND (finished IS NULL OR finished = 0) AND position_ms > 0 ' +
      "AND kind IN ('movie', 'tv') AND tmdb_id IS NOT NULL ORDER BY updated_at DESC LIMIT 100",
    ).bind(userId, profile).all<J>();
    return distinct((rows.results ?? []).map((r) => ({
      kind: r.kind, id: r.tmdb_id, title: r.title ?? '',
      backdrop: imageUrl(r.image, 'w780'),
      resume: { season: r.season ?? null, episode: r.episode ?? null, positionMs: r.position_ms, durationMs: r.duration_ms ?? 0, subtitle: r.subtitle ?? null },
    }))).slice(0, MAX_CONTINUE);
  }

  async followedNews(userId: string, lang: string, profile: string) {
    const rows = await this.env.DB.prepare(
      'SELECT kind, tmdb_id, told FROM sync_title_alerts WHERE user_id=? AND profile_id=? ' +
      "AND deleted=0 AND kind IN ('movie','tv') ORDER BY updated_at DESC LIMIT 40",
    ).bind(userId, profile).all<J>();
    const now = today();
    const out = await Promise.all((rows.results ?? []).map(async (a) => {
      if (a.kind === 'movie' && a.told === 'released') return null;
      try {
        // Up to 40 lookups plus D1 in one request. A cache miss would also
        // cost a match and a put, beyond the free Worker's 50-subrequest cap.
        const info = await this.tmdb.get(`${a.kind}/${a.tmdb_id}`, {}, lang, false);
        const marker = newsMarker(a.kind, info, now);
        if (!marker) return null;
        const m = /^S(\d+)E(\d+)$/.exec(marker);
        // Only forward (AlertRules.series): a catalogue that briefly knows less never announces an old episode again.
        const told = /^S(\d+)E(\d+)$/.exec(a.told ?? '');
        if (m && told && (+told[1] > +m[1] || (+told[1] === +m[1] && +told[2] >= +m[2]))) return null;
        return { kind: a.kind, id: a.tmdb_id, marker, season: m ? +m[1] : null, episode: m ? +m[2] : null };
      } catch (e) {
        if (e instanceof ApiError && e.status !== 503) return null;
        throw e;
      }
    }));
    return out.filter(Boolean);
  }
}

/** A synced image: a TMDB path or a TMDB CDN address as the apps store it; anything else is not shown. */
export function imageUrl(raw: unknown, size: string): string | null {
  const v = typeof raw === 'string' ? raw.trim() : '';
  if (v.startsWith('/')) return image(v, size);
  if (v.startsWith(IMAGE_BASE)) return /\s/.test(v) ? null : v;
  return null;
}

function distinct<T extends { kind: string; id: number }>(list: T[]): T[] {
  const seen = new Set<string>();
  return list.filter((i) => (seen.has(`${i.kind}:${i.id}`) ? false : (seen.add(`${i.kind}:${i.id}`), true)));
}

function today(): string {
  return new Date().toISOString().slice(0, 10);
}

// --- Editorial.kt ----------------------------------------------------------------------------------------------------

type Row = J & { id: string; type: string };
const SECTIONS = plans.sections as unknown as Record<string, Row[]>;

function plan(section: string): Row[] {
  if (!Object.hasOwn(SECTIONS, section)) throw new ApiError(404, 'not_found');
  return SECTIONS[section];
}

function genreLinks(kind: string, lang: string) {
  if (!KINDS.has(kind)) return [];
  const list = (plans.genres as unknown as Record<string, { id: string; title: L }[]>)[kind] ?? [];
  return list.map((g) => ({ title: local(g.title, lang), route: `shelf/genre/${kind}-${g.id}` }));
}

export class Editorial {
  private readonly animation: Animation;
  private readonly sagas: Sagas;
  constructor(private readonly catalog: Catalog, private readonly env: Env) {
    const blocked = new Set((env.MANGADEX_BLOCKED_GROUPS ?? '').split(',').map((x) => x.trim().toLowerCase()).filter((x) => /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(x)));
    this.animation = new Animation((...args) => fetch(...args), blocked);
    this.sagas = new Sagas(catalog.tmdb);
  }
  private get tmdb() { return this.catalog.tmdb; }

  collections(lang: string, page: number) { return this.sagas.list(lang, page); }
  collection(lang: string, id: string) { return this.sagas.detail(lang, id); }
  animationSearch(kind: string, query: string, page: number) { return this.animation.search(kind, query, page); }
  airingCalendar() { return this.animation.calendar(); }
  animationWork(id: number) { return this.animation.work(id); }
  chapters(id: number, lang: string) { return this.animation.chapters(id, lang); }
  chapterPages(id: number, chapter: string, lang: string) { return this.animation.pages(id, chapter, lang); }

  /** The shelf plans of a page, with optional editorial metadata where the source is available. */
  async plan(section: string, lang: string) {
    const L_ = (en: string, fr: string) => local({ en, fr }, lang);
    const rows = plan(section);
    const sagaPage = rows.some((row) => row.type === 'sagas') ? await this.sagas.list(lang, 1, 12) : { items: [], more: false };
    return rows.flatMap((row) => {
      const links = (title: string, values: unknown[]) => [{ id: row.id, title, style: 'Poster', links: values }];
      switch (row.type) {
        case 'titles': return [{ id: row.id, title: local(row.title, lang), style: row.style, links: [] }];
        case 'because': return [{ id: row.id, title: L_('Because You Watched', 'Parce que vous avez regardé'), style: 'Landscape', links: [] }];
        case 'moods': return links(L_('Moods', 'Ambiances'), plans.moods.map((m) => ({ title: local(m.title, lang), route: `shelf/mood/${row.kind}-${m.slug}` })));
        case 'categories': return links(L_('Genres', 'Genres'), genreLinks(row.kind, lang));
        case 'platforms': return links(L_('Platforms', 'Plateformes'), plans.platforms.map((p) => ({ title: p.label, route: `shelf/platform/${row.kind ?? 'movie'}-${p.slug}` })));
        case 'studios': return links(L_('Studios', 'Studios'), plans.studios.map((s) => ({ title: s.label, route: `shelf/studio/${s.slug}` })));
        case 'sagas': return links(L_('Collections', 'Collections'), sagaPage.items.map((x) => ({ title: x.title, route: `collections/${x.id}`, image: x.poster, backdrop: x.backdrop })));
        case 'anime-tools': return links(L_('Anime and manga', 'Animés et mangas'), [
          { title: L_('Airing calendar', 'Calendrier des épisodes'), route: 'anime-calendar' },
          { title: L_('Manga', 'Mangas'), route: 'manga' },
        ]);
        case 'anime-genres': return links(L_('Anime genres', 'Genres d’animés'), plans.animeGenres.map((g) => ({ title: local(g.title, lang), route: `shelf/anime/${g.slug}` })));
        case 'books': return [{ id: row.id, title: local(row.title, lang), style: row.style ?? 'Poster', links: [] }];
        case 'reading': return [];
        case 'discover': return links(L_('Discover', 'Découvrir'), [
          { title: L_('Release Calendar', 'Calendrier des sorties'), route: 'discover/releases' },
          { title: L_('Pick For Me', 'Choisir pour moi'), route: 'discover/pick' },
          { title: L_('Viewing History', 'Historique'), route: 'history' },
        ]);
      default: return [];
      }
    });
  }

  async brandTiles(lang: string, kind: string) {
    const regions = await Promise.all(['FR', 'US'].map(async (region) => {
      const data = await this.tmdb.get(`watch/providers/${kind}`, { watch_region: region }, lang).catch(() => ({} as J));
      return new Map(objs(arr(data, 'results')).flatMap((p) => (int(p, 'provider_id') === null ? [] : [[int(p, 'provider_id')!, image(p.logo_path, 'w300')] as const])));
    }));
    const [fr, us] = regions;
    const logo = (id: number) => fr.get(id) ?? us.get(id) ?? null;
    const studios = await Promise.all(plans.studios.map(async (s) => {
      const data = await this.tmdb.get(`company/${s.companyId}`, {}, lang).catch(() => ({} as J));
      return [s.slug, { logo: str(data, 'logo_path') ? image(str(data, 'logo_path'), 'w300') : null }] as const;
    }));
    return {
      platforms: Object.fromEntries(plans.platforms.map((p) => [p.slug, { logo: logo(p.providerId), color: p.color, accent: p.accent }])),
      studios: Object.fromEntries(studios),
    };
  }

  async row(userId: string, lang: string, section: string, id: string, page: number, profile: string | null): Promise<ShelfPage> {
    const row = plan(section).find((r) => r.id === id);
    if (row?.type === 'titles') return this.titleRow(userId, lang, row, page, profile);
    if (row?.type === 'because') return this.recommendations(userId, lang, profile, row.kind ?? null);
    if (row?.type === 'books') return this.animation.shelf({ ...row.query, kind: 'MANGA', page, perPage: Math.min(24, row.query?.perPage ?? 24) });
    throw new ApiError(404, 'not_found');
  }

  private async titleRow(userId: string, lang: string, row: Row, page: number, profile: string | null): Promise<ShelfPage> {
    const s = row.source as J;
    let result: ShelfPage;
    switch (s.type) {
      case 'trending':
        if (page !== 1) return { items: [], more: false };
        result = await this.fetch(lang, s.kind, `trending/${s.kind}/week`, {}, 1);
        break;
      case 'list': result = await this.fetch(lang, s.kind, `${s.kind}/${s.name}`, {}, page); break;
      case 'discover': result = await this.spec(lang, s as Spec, page); break;
      case 'platform':
        if (s.value == null) return { items: [], more: false };
        result = await this.discover(lang, s.kind, { [s.field]: s.value }, page);
        break;
      case 'forYou': result = await this.recommendations(userId, lang, profile, null); break;
      case 'ghibli': result = await this.discover(lang, 'movie', { with_companies: '10342' }, page); break;
      case 'anime': return this.animation.shelf({ ...s.query, kind: 'ANIME', page, perPage: Math.min(24, s.query?.perPage ?? 24), ...(s.query?.season === 'current' || s.query?.season === 'next' ? seasonMarker(s.query.season) : {}) });
      case 'animeToday': return { items: (await this.animation.calendar()).filter((x) => new Date(x.at).toDateString() === new Date().toDateString()).map((x) => x.item).filter((x, i, xs) => xs.findIndex((y) => y.id === x.id) === i).slice(0,24), more: false };
      default: return { items: [], more: false };
    }
    const top10 = row.style === 'Top10';
    const shown = distinct(result.items.filter((i) => i.poster || i.backdrop));
    return { items: shown.slice(0, top10 ? 10 : 24), more: result.more && !top10 };
  }

  private async spec(lang: string, spec: Spec, page: number): Promise<ShelfPage> {
    const ids = (await Promise.all(spec.keywords.map(async (name) => {
      const data = await this.tmdb.get('search/keyword', { query: name }, lang);
      return int(objs(arr(data, 'results')).find((k) => str(k, 'name')?.toLowerCase() === name.toLowerCase()), 'id');
    }))).filter((id): id is number => id !== null);
    if (spec.keywords.length && !ids.length) return { items: [], more: false };
    const params = { ...spec.params };
    if (ids.length) params.with_keywords = ids.join('|');
    return this.discover(lang, spec.kind, params, page);
  }

  async filter(lang: string, family: string, id: string, page: number): Promise<ShelfPage> {
    const dash = id.indexOf('-');
    const kind = dash < 0 ? id : id.slice(0, dash);
    const slug = dash < 0 ? '' : id.slice(dash + 1);
    switch (family) {
      case 'anime': {
        const genre = plans.animeGenres.find((g) => g.slug === id.toLowerCase());
        if (!genre) throw new ApiError(404, 'not_found');
        return this.animation.shelf({ kind: 'ANIME', genre: genre.title.en, sort: 'POPULARITY_DESC', page, perPage: 24 });
      }
      case 'genre': {
        const g = genreLinks(kind, lang).find((l) => l.route.endsWith(`/${id}`));
        if (!g) throw new ApiError(404, 'not_found');
        return this.discover(lang, kind, { with_genres: g.route.slice(g.route.lastIndexOf('-') + 1) }, page);
      }
      case 'mood': {
        const mood = plans.moods.find((m) => m.slug === slug.toLowerCase());
        if (!KINDS.has(kind) || !mood) throw new ApiError(404, 'not_found');
        return this.spec(lang, (mood as J)[kind] as Spec, page);
      }
      case 'studio': {
        const studio = plans.studios.find((s) => s.slug === id.toLowerCase());
        if (!studio) throw new ApiError(404, 'not_found');
        const parts = await Promise.all([...KINDS].map((t) => this.discover(lang, t, { with_companies: String(studio.companyId) }, page)));
        return { items: parts.flatMap((p) => p.items), more: parts.some((p) => p.more) };
      }
      case 'platform': {
        const p = plans.platforms.find((x) => x.slug === slug.toLowerCase());
        if (!KINDS.has(kind) || !p) throw new ApiError(404, 'not_found');
        return this.discover(lang, kind, { with_watch_providers: String(p.providerId), watch_region: 'FR' }, page);
      }
      default: throw new ApiError(404, 'not_found');
    }
  }

  private async recommendations(userId: string, lang: string, profile: string | null, kind: string | null): Promise<ShelfPage> {
    if (!profile) return { items: [], more: false };
    const rows = await this.env.DB.prepare(
      'SELECT kind, tmdb_id FROM sync_resume WHERE user_id=? AND profile_id=? AND deleted=0 ' +
      "AND (finished=1 OR position_ms > 300000) AND kind IN ('movie','tv') ORDER BY updated_at DESC LIMIT 40",
    ).bind(userId, profile).all<{ kind: string; tmdb_id: number }>();
    const viewed = distinct((rows.results ?? []).map((r) => ({ kind: r.kind, id: r.tmdb_id })));
    const seen = new Set(viewed.map((v) => `${v.kind}:${v.id}`));
    const choices = viewed.filter((v) => kind === null || v.kind === kind).slice(0, 4);
    const related = await Promise.all(choices.map((c) => this.fetch(lang, c.kind, `${c.kind}/${c.id}/recommendations`, {}, 1).then((p) => p.items)));
    return { items: distinct(related.flatMap((r) => r.slice(0, 12)).filter((i) => !seen.has(`${i.kind}:${i.id}`))).slice(0, 24), more: false };
  }

  upcoming(lang: string, page: number) {
    const now = new Date();
    const year = now.getUTCFullYear();
    const month = now.getUTCMonth() + 2;
    const lastDay = new Date(Date.UTC(year, month + 1, 0)).getUTCDate();
    const later = new Date(Date.UTC(year, month, Math.min(lastDay, now.getUTCDate())));
    return this.discover(lang, 'movie', {
      'primary_release_date.gte': now.toISOString().slice(0, 10), 'primary_release_date.lte': later.toISOString().slice(0, 10),
      sort_by: 'primary_release_date.asc', with_release_type: '2|3', region: 'FR',
    }, page);
  }

  private discover(lang: string, kind: string, filters: Record<string, string>, page: number) {
    return this.fetch(lang, kind, `discover/${kind}`, { include_adult: 'false', sort_by: 'popularity.desc', ...filters }, page);
  }

  private async fetch(lang: string, kind: string, path: string, filters: Record<string, string>, page: number): Promise<ShelfPage> {
    const data = await this.tmdb.get(path, { ...filters, page: String(page) }, lang);
    return { items: items(arr(data, 'results'), kind), more: more(data, page) };
  }
}

type Spec = { kind: string; params: Record<string, string>; keywords: string[] };

// --- routes ----------------------------------------------------------------------------------------------------------

function decimal(value?: string | null): number | null {
  return value && /^[+-]?\d+$/.test(value) ? Number(value) : null;
}
function idParam(v: string | undefined): number {
  const n = decimal(v);
  if (n === null || n <= 0 || n > 2_147_483_647) throw new ApiError(400, 'invalid_id');
  return n;
}
function kindParam(v: string | undefined): string {
  if (!v || !KINDS.has(v)) throw new ApiError(400, 'invalid_kind');
  return v;
}
function pageParam(url: URL): number {
  const n = decimal(url.searchParams.get('page') ?? '1');
  if (n === null || n < 1 || n > 500) throw new ApiError(400, 'invalid_page');
  return n;
}
function profileParam(url: URL): string | null {
  const p = url.searchParams.get('profile');
  if (!p) return null;
  if (p.length > 64 || !/^[A-Za-z0-9_-]+$/.test(p)) throw new ApiError(400, 'invalid_profile');
  return p;
}

/** `/api/catalog/...` after "catalog": [parts]. */
export async function catalogRoute(request: Request, env: Env, userId: string, parts: string[], tmdb = new Tmdb(env)): Promise<unknown> {
  if (request.method !== 'GET') throw new ApiError(405, 'method_not_allowed');
  const url = new URL(request.url);
  const lang = languageOf(request.headers.get('accept-language'));
  const catalog = new Catalog(tmdb, env);
  const editorial = new Editorial(catalog, env);
  const [a, b, c, d] = parts;
  const n = parts.length;
  if (a === 'home' && n === 1) {
    // The PC's home answer (Catalog.home), for older web pages; today the web reads sections/home.
    const profile = profileParam(url);
    const fr = lang.startsWith('fr');
    const lists: [string, string, string, Record<string, string>, string | null][] = [
      ['trending', fr ? 'Tendances' : 'Trending', 'trending/all/week', {}, null],
      ['popular_movies', fr ? 'Films populaires' : 'Popular films', 'movie/popular', { region: 'FR' }, 'movie'],
      ['popular_tv', fr ? 'Séries populaires' : 'Popular series', 'tv/popular', {}, 'tv'],
      ['top_rated', fr ? 'Les mieux notés' : 'Top rated', 'movie/top_rated', { region: 'FR' }, 'movie'],
    ];
    const rows = await Promise.all(lists.map(async ([id, title, path, params, kind]) => ({ id, title, items: items(arr(await tmdb.get(path, params, lang), 'results'), kind) })));
    const resume = profile ? await catalog.continueWatching(userId, profile) : [];
    return { rows: [...(resume.length ? [{ id: 'continue', title: fr ? 'Reprendre' : 'Continue watching', items: resume }] : []), ...rows.filter((r) => r.items.length)] };
  }
  if (a === 'title' && n === 3) return catalog.title(lang, kindParam(b), idParam(c));
  if (a === 'artwork' && n === 3) return catalog.artwork(lang, kindParam(b), idParam(c));
  if (a === 'season' && n === 3) {
    const s = decimal(c);
    if (s === null || s < 0 || s > 999) throw new ApiError(400, 'invalid_season');
    return catalog.season(lang, idParam(b), s);
  }
  if (a === 'search' && n === 1) {
    const q = url.searchParams.get('q') ?? '';
    if (q.length > 100) throw new ApiError(400, 'query_too_long');
    const type = url.searchParams.get('type');
    if (type !== null && !['movie', 'tv', 'person'].includes(type)) throw new ApiError(400, 'invalid_kind');
    return catalog.search(lang, q, pageParam(url), type);
  }
  if (a === 'person' && n === 2) return catalog.person(lang, idParam(b));
  if (a === 'followed' && b === 'news' && n === 2) {
    const profile = profileParam(url);
    if (!profile) throw new ApiError(400, 'invalid_profile');
    return catalog.followedNews(userId, lang, profile);
  }
  if (a === 'browse' && n === 2) return catalog.browse(lang, b, pageParam(url));
  if (a === 'collections' && n === 1) return editorial.collections(lang, pageParam(url));
  if (a === 'collections' && n === 2) return editorial.collection(lang, b);
  if (a === 'animation' && b === 'search' && n === 2) {
    const kind = url.searchParams.get('kind') ?? 'anime';
    if (!['anime','manga'].includes(kind)) throw new ApiError(400,'invalid_kind');
    return editorial.animationSearch(kind, url.searchParams.get('q') ?? '', pageParam(url));
  }
  if (a === 'animation' && b === 'calendar' && n === 2) return editorial.airingCalendar();
  if (a === 'animation' && n === 5 && c === 'chapters' && parts[4] === 'pages') {
    return editorial.chapterPages(idParam(b), d, lang);
  }
  if (a === 'animation' && n === 3 && b !== 'search' && c === 'chapters') return editorial.chapters(idParam(b), lang);
  if (a === 'animation' && n === 2 && b !== 'search' && b !== 'calendar') return editorial.animationWork(idParam(b));
  if (a === 'brand-tiles' && n === 2) return editorial.brandTiles(lang, kindParam(b));
  if (a === 'sections' && n === 2) return editorial.plan(b, lang);
  if (a === 'sections' && c === 'rows' && n === 4) return editorial.row(userId, lang, b, d, pageParam(url), profileParam(url));
  if (a === 'shelf' && n === 3) return editorial.filter(lang, b, c, pageParam(url));
  if (a === 'upcoming' && n === 1) return editorial.upcoming(lang, pageParam(url));
  // Curated sagas, anime and manga come in lot 2.
  throw new ApiError(404, 'not_found');
}
