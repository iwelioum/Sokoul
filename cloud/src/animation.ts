// Optional catalogue metadata from AniList and MangaDex. Manga page bytes stay on MangaDex's image hosts.
import { ApiError } from './util';
import type { CatalogItem } from './catalog';

type J = Record<string, any>;
type Query = { kind: 'ANIME' | 'MANGA'; search?: string; sort?: string; genre?: string; tag?: string; genres?: string[]; tags?: string[]; season?: string; year?: number; status?: string; format?: string; country?: string; page: number; perPage: number };
const CARD_FIELDS = 'id type title{romaji english native} coverImage{extraLarge} bannerImage format seasonYear startDate{year} episodes chapters isAdult';
const FIELDS = `${CARD_FIELDS} status volumes averageScore popularity genres description(asHtml:false) countryOfOrigin nextAiringEpisode{airingAt episode} studios(isMain:true){nodes{name}} tags{name rank isMediaSpoiler isGeneralSpoiler}`;
const UUID = /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i;
const IMAGE_HOSTS = ['anilist.co', 'mangadex.org', 'mangadex.network'];
const aniCache = new Map<string, { expires: number; data: J }>();
const aniPending = new Map<string, Promise<J>>();
let aniCooldownUntil = 0;
const s = (o: J | undefined, k: string): string | null => typeof o?.[k] === 'string' && o[k].trim() ? o[k] : null;
const n = (o: J | undefined, k: string): number | null => Number.isInteger(o?.[k]) ? o[k] : null;
const list = (o: J | undefined, k: string): any[] => Array.isArray(o?.[k]) ? o[k] : [];
function clean(text: string | null) { return text?.replace(/<br\s*\/?>/gi, ' ').replace(/<[^>]*>/g, '').replace(/\((?:Source|Sources?)\s*:[^)]*\)/gi, '').replace(/\[Written by[^\]]*]/gi, '').replace(/&amp;/g, '&').replace(/&quot;/g, '"').replace(/&#39;/g, "'").replace(/\s+/g, ' ').trim().slice(0, 6000) || null; }
function safeImage(raw: unknown): string | null {
  if (typeof raw !== 'string' || raw.length > 2048) return null;
  try { const u = new URL(raw); return u.protocol === 'https:' && !u.username && !u.password && !u.port && IMAGE_HOSTS.some((h) => u.hostname === h || u.hostname.endsWith(`.${h}`)) ? u.toString() : null; } catch { return null; }
}
function safeMangaBase(raw: unknown): string | null {
  if (typeof raw !== 'string' || raw.length > 2048) return null;
  try {
    const u = new URL(raw);
    const allowed = ['mangadex.org', 'mangadex.network'];
    return u.protocol === 'https:' && !u.username && !u.password && !u.port && !u.search && !u.hash &&
      allowed.some((h) => u.hostname === h || u.hostname.endsWith(`.${h}`)) ? `${u.origin}/` : null;
  } catch { return null; }
}
function title(o: J, force?: 'anime' | 'manga'): CatalogItem | null {
  if (!o || o.isAdult || !Number.isInteger(o.id) || o.id < 1) return null;
  const names = o.title ?? {};
  const name = s(names, 'english') ?? s(names, 'romaji') ?? s(names, 'native');
  if (!name) return null;
  return { kind: force ?? (o.type === 'MANGA' ? 'manga' : 'anime'), id: o.id, title: name, year: n(o, 'seasonYear') ?? n(o.startDate, 'year'), poster: safeImage(s(o.coverImage, 'extraLarge')), backdrop: safeImage(s(o, 'bannerImage')) };
}
export function queryText(q: Query) {
  const vars = ['$page:Int', '$perPage:Int', '$type:MediaType'];
  const pageArgs = ['page:$page', 'perPage:$perPage']; const mediaArgs = ['type:$type', 'isAdult:false'];
  const values: Record<string, unknown> = { page: q.page, perPage: q.perPage, type: q.kind };
  const defs: [keyof Query, string, string, string][] = [
    ['search','String','search','search'], ['sort','[MediaSort]','sort','sort'], ['season','MediaSeason','season','season'],
    ['year','Int','year','seasonYear'], ['status','MediaStatus','status','status'], ['format','MediaFormat','format','format'],
    ['country','CountryCode','country','countryOfOrigin'],
  ];
  for (const [key, type, variable, argument] of defs) {
    const value = q[key]; if (value === undefined || value === '') continue;
    vars.push(`$${variable}:${type}`); mediaArgs.push(`${argument}:$${variable}`); values[variable] = value;
  }
  const genres = [...(q.genre ? [q.genre] : []), ...(q.genres ?? [])];
  if (genres.length) { vars.push('$genres:[String]'); mediaArgs.push('genre_in:$genres'); values.genres = genres; }
  const tags = [...(q.tag ? [q.tag] : []), ...(q.tags ?? [])];
  if (tags.length) { vars.push('$tags:[String]'); mediaArgs.push('tag_in:$tags'); values.tags = tags; }
  return { query: `query(${vars.join(',')}){Page(${pageArgs.join(',')}){media(${mediaArgs.join(',')}){${CARD_FIELDS}}}}`, variables: values };
}

function parisDayStart(date: Date): number {
  const format = new Intl.DateTimeFormat('en-US', { timeZone: 'Europe/Paris', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23' });
  const parts = (value: Date) => Object.fromEntries(format.formatToParts(value).map((p) => [p.type, p.value]));
  const local = parts(date); const wall = Date.UTC(+local.year, +local.month - 1, +local.day);
  let candidate = wall;
  for (let i = 0; i < 2; i++) {
    const at = parts(new Date(candidate));
    const represented = Date.UTC(+at.year, +at.month - 1, +at.day, +at.hour, +at.minute, +at.second);
    candidate = wall - (represented - candidate);
  }
  return Math.floor(candidate / 1000);
}

export class Animation {
  constructor(private readonly request: typeof fetch = (...args) => fetch(...args), private readonly blockedGroups: ReadonlySet<string> = new Set()) {}
  private async get(url: string, code: string, init?: RequestInit): Promise<J> {
    let res: Response; try { res = await this.request(url, { ...init, redirect: 'manual', signal: AbortSignal.timeout(10000), headers: { accept: 'application/json', ...init?.headers } }); } catch { throw new ApiError(502, code); }
    if (res.status === 404) throw new ApiError(404, 'not_found');
    if (res.status === 429) {
      const retry = Number(res.headers.get('retry-after'));
      const reset = Number(res.headers.get('x-ratelimit-reset'));
      const seconds = Number.isInteger(retry) && retry > 0 ? retry : Number.isFinite(reset) && reset > Date.now() / 1000 ? Math.ceil(reset - Date.now() / 1000) : 60;
      if (code === 'anime_unavailable') aniCooldownUntil = Date.now() + Math.min(seconds, 300) * 1000;
      throw new ApiError(429, code, Math.min(seconds, 300));
    }
    if (!res.ok) throw new ApiError(502, code);
    const length = Number(res.headers.get('content-length') || 0); if (length > 1_000_000) throw new ApiError(502, code);
    let body: J;
    try {
      const reader = res.body?.getReader(); if (!reader) throw new Error();
      const chunks: Uint8Array[] = []; let total = 0;
      for (;;) {
        const next = await reader.read(); if (next.done) break;
        total += next.value.byteLength;
        if (total > 1_000_000) { await reader.cancel(); throw new Error(); }
        chunks.push(next.value);
      }
      const bytes = new Uint8Array(total); let offset = 0;
      for (const chunk of chunks) { bytes.set(chunk, offset); offset += chunk.byteLength; }
      body = JSON.parse(new TextDecoder().decode(bytes));
    } catch { throw new ApiError(502, code); }
    if (!body || Array.isArray(body) || typeof body !== 'object') throw new ApiError(502, code);
    return body;
  }
  private async ani(query: string, variables: J): Promise<J> {
    const remaining = Math.ceil((aniCooldownUntil - Date.now()) / 1000);
    if (remaining > 0) throw new ApiError(429, 'anime_unavailable', remaining);
    const search = typeof variables.search === 'string' && variables.search.length > 0;
    const key = JSON.stringify({ query, variables });
    if (!search) {
      const cached = aniCache.get(key);
      if (cached && cached.expires > Date.now()) return cached.data;
      const pending = aniPending.get(key); if (pending) return pending;
    }
    const request = this.get('https://graphql.anilist.co', 'anime_unavailable', { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ query, variables }) })
      .then((body) => { if (body.errors?.length) throw new ApiError(502, 'anime_unavailable'); return body; });
    if (!search) aniPending.set(key, request);
    try {
      const body = await request;
      if (!search) {
        aniCache.set(key, { expires: Date.now() + 5 * 60_000, data: body });
        while (aniCache.size > 200) aniCache.delete(aniCache.keys().next().value!);
      }
      return body;
    } finally { if (!search) aniPending.delete(key); }
  }
  async shelf(q: Query) {
    const { query, variables } = queryText(q); const body = await this.ani(query, variables);
    const media = list(body.data?.Page, 'media').map((x) => title(x, q.kind === 'MANGA' ? 'manga' : 'anime')).filter(Boolean);
    return { items: media, more: media.length >= q.perPage };
  }
  async search(kind: string | null, text: string, page: number) {
    const selected = kind === 'manga' ? 'MANGA' : 'ANIME'; const q = text.trim();
    if (q.length > 100) throw new ApiError(400, 'query_too_long');
    return this.shelf({ kind: selected, search: q || undefined, sort: q ? 'SEARCH_MATCH' : 'POPULARITY_DESC', page, perPage: 24 });
  }
  async calendar() {
    const from = parisDayStart(new Date()); const to = parisDayStart(new Date((from + 7 * 86400) * 1000));
    const query = `query($from:Int,$to:Int,$page:Int){Page(page:$page,perPage:50){airingSchedules(airingAt_greater:$from,airingAt_lesser:$to,sort:TIME){airingAt episode media{${CARD_FIELDS}}}}}`;
    const out: { at: number; episode: number; item: CatalogItem }[] = [];
    for (let page = 1; page <= 4; page++) {
      const body = await this.ani(query, { from, to, page }); const entries = list(body.data?.Page, 'airingSchedules');
      for (const x of entries) { if (!x || typeof x !== 'object') continue; const item = title(x.media, 'anime'); if (item && Number.isInteger(x.airingAt) && Number.isInteger(x.episode)) out.push({ at: x.airingAt * 1000, episode: x.episode, item }); }
      if (entries.length < 50) break;
    }
    return out;
  }
  async work(id: number) {
    const media = await this.media(id); const item = title(media);
    if (!item) throw new ApiError(404, 'not_found');
    const related = list(media.relations, 'edges').flatMap((e) => e && typeof e === 'object' ? [title(e.node)].filter(Boolean) : []);
    const links = list(media, 'externalLinks').filter((l) => l && typeof l === 'object' && ['INFO','STREAMING'].includes(l.type)).flatMap((l) => { try { const u = new URL(l.url); return u.protocol === 'https:' && !u.username && !u.password ? [{ name: String(l.site).slice(0,100), url: u.toString(), type: l.type }] : []; } catch { return []; } });
    return { item, overview: clean(s(media, 'description')), genres: list(media, 'genres').filter((x) => typeof x === 'string').slice(0, 20), format: s(media, 'format'), episodes: n(media, 'episodes'), chapters: n(media, 'chapters'), related: related.slice(0, 30), links: links.slice(0, 30), watch: null };
  }
  private async media(id: number): Promise<J> {
    const query = `query($id:Int){Media(id:$id){${FIELDS} externalLinks{site url language type} relations{edges{relationType node{${FIELDS}}}}}}`;
    const body = await this.ani(query, { id }); const media = body.data?.Media;
    if (!media || typeof media !== 'object') throw new ApiError(404, 'not_found'); return media;
  }
  private async mangaId(id: number) {
    const media = await this.media(id); if (media.type !== 'MANGA') throw new ApiError(404, 'not_found');
    const names = [s(media.title,'english'), s(media.title,'romaji'), s(media.title,'native')].filter((x): x is string => !!x);
    for (const name of names.slice(0,2)) {
      const url = new URL('https://api.mangadex.org/manga'); url.searchParams.set('title', name); url.searchParams.set('limit', '10'); url.searchParams.append('contentRating[]','safe'); url.searchParams.append('contentRating[]','suggestive');
      const body = await this.get(url.toString(), 'manga_unavailable', { headers: { 'user-agent': 'Sokoul/1.0' } });
      const data = list(body,'data');
      const match = data.find((m) => m && UUID.test(m.id ?? '') && m.attributes?.links?.al === String(id));
      if (match) return match.id as string;
      const wanted = names.map((x) => x.toLowerCase().replace(/[^\p{L}\p{N}]+/gu,''));
      const exact = data.find((m) => m && UUID.test(m.id ?? '') && [m.attributes?.title, ...(m.attributes?.altTitles ?? [])].some((x) => Object.values(x ?? {}).some((v) => wanted.includes(String(v).toLowerCase().replace(/[^\p{L}\p{N}]+/gu,'')))));
      if (exact) return exact.id as string;
    }
    return null;
  }
  async chapters(id: number, language: string) {
    const manga = await this.mangaId(id); if (!manga) return [];
    const langs = language.toLowerCase().startsWith('fr') ? ['fr','en'] : ['en','fr']; const chapters: J[] = [];
    for (let offset = 0; offset < 1000; offset += 500) {
      const url = new URL(`https://api.mangadex.org/manga/${manga}/feed`); url.searchParams.set('limit','500'); url.searchParams.set('offset',String(offset)); url.searchParams.set('order[chapter]','asc'); url.searchParams.set('includeExternalUrl','0');
      for (const l of langs) url.searchParams.append('translatedLanguage[]',l); url.searchParams.append('contentRating[]','safe'); url.searchParams.append('contentRating[]','suggestive'); url.searchParams.append('includes[]','scanlation_group');
      const body = await this.get(url.toString(), 'manga_unavailable', { headers: { 'user-agent': 'Sokoul/1.0' } }); const entries = list(body,'data'); chapters.push(...entries);
      if (entries.length < 500 || chapters.length >= Math.min(n(body,'total') ?? 1000, 1000)) break;
    }
    const parsed = chapters.flatMap((c) => {
      if (!c || typeof c !== 'object') return [];
      const a = c.attributes ?? {}; const pages = n(a,'pages') ?? 0; const lang = s(a,'translatedLanguage');
      if (!UUID.test(c.id) || a.externalUrl || pages < 1 || !langs.includes(lang ?? '')) return [];
      const groups = list(c,'relationships').filter((r) => r && r.type === 'scanlation_group').flatMap((group) => {
        const id = typeof group.id === 'string' && UUID.test(group.id) ? group.id.toLowerCase() : null;
        if (!id) return [];
        return [{ id, name: s(group.attributes,'name') }];
      });
      if ((this.blockedGroups.size > 0 && groups.length === 0) || groups.some((group) => this.blockedGroups.has(group.id))) return [];
      const primary = groups.find((group) => group.name);
      return [{ id:c.id, mangaId:manga, number:s(a,'chapter'), volume:s(a,'volume'), title:s(a,'title'), language:lang, pages,
        group:primary?.name ?? null, groupId:primary?.id ?? null, groups }];
    });
    const best = new Map<string, any>(); for (const c of parsed) { const key=c.number ?? c.id; const old=best.get(key); if (!old || langs.indexOf(c.language)<langs.indexOf(old.language)) best.set(key,c); }
    return [...best.values()].sort((a,b) => (Number(a.number) || Infinity) - (Number(b.number) || Infinity));
  }
  async pages(id: number, chapter: string, language: string) {
    if (!UUID.test(chapter) || !(await this.chapters(id, language)).some((c: any) => c.id === chapter)) throw new ApiError(404,'not_found');
    const body = await this.get(`https://api.mangadex.org/at-home/server/${chapter}?forcePort443=true`, 'manga_unavailable', { headers: { 'user-agent': 'Sokoul/1.0' } });
    const base = safeMangaBase(s(body,'baseUrl')); const data = body.chapter; const hash = s(data,'hash');
    if (!base || !hash || !/^[a-f0-9]{32}$/i.test(hash)) return [];
    return list(data,'data').slice(0,500).flatMap((file) => typeof file === 'string' && /^(?!\.{1,2}$)[A-Za-z0-9][A-Za-z0-9._-]{0,179}$/.test(file) ? [`${base}data/${hash}/${file}`] : []);
  }
}

export function boundedId(value: string | undefined) { if (!value || !/^\d{1,10}$/.test(value)) throw new ApiError(400,'invalid_id'); const id=Number(value); if (!Number.isSafeInteger(id) || id < 1 || id > 2_147_483_647) throw new ApiError(400,'invalid_id'); return id; }
export function boundedPage(value: string | null) { if (value === null) return 1; if (!/^\d{1,3}$/.test(value)) throw new ApiError(400,'invalid_page'); const page=Number(value); if (page < 1 || page > 500) throw new ApiError(400,'invalid_page'); return page; }
