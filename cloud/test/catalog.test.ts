import { describe, expect, it, vi } from 'vitest';
import { Tmdb, catalogRoute, items } from '../src/catalog';
import plans from '../src/plans.json';
import { E, call, webSession } from './helpers';

/** TMDB answers by path, recorded in TMDB's shapes; the requests asked are kept to check them. */
class FakeTmdb extends Tmdb {
  asked: { path: string; params: Record<string, string>; language: string; useCache: boolean }[] = [];
  constructor(private readonly answers: Record<string, unknown>) { super(E); }
  override async get(path: string, params: Record<string, string>, language: string, useCache = true): Promise<any> {
    this.asked.push({ path, params, language, useCache });
    return (this.answers[path] ?? { results: [], total_pages: 1 }) as any;
  }
}

const film = (id: number, extra: object = {}) => ({
  id, title: `Film ${id}`, release_date: '2024-05-01', poster_path: `/p${id}.jpg`, backdrop_path: `/b${id}.jpg`, ...extra,
});

function get(path: string, tmdb: FakeTmdb, user = 'u1', lang = 'fr'): Promise<any> {
  const [p, query = ''] = path.split('?');
  const request = new Request(`https://account.example/api/catalog/${p}?${query}`, { headers: { 'accept-language': lang } });
  return catalogRoute(request, E, user, p.split('/'), tmdb) as Promise<any>;
}

describe('the web catalogue with the PC off', () => {
  it('sends the TMDB credential only in the request header and does not cache member queries', async () => {
    const token = 'test-only-tmdb-token';
    const fetch = vi.fn(async (_url, _init) => Response.json({ results: [] }));
    const match = vi.fn();
    const put = vi.fn();
    vi.stubGlobal('fetch', fetch);
    vi.stubGlobal('caches', { default: { match, put } });
    try {
      const tmdb = new Tmdb({ ...E, TMDB_KEY: token });
      const params = { query: 'Member search text' };
      await tmdb.get('search/multi', params, 'en-US');
      await tmdb.get('search/multi', params, 'en-US');
      expect(fetch.mock.calls).toEqual(Array.from({ length: 2 }, () => [
        'https://api.themoviedb.org/3/search/multi?language=en-US&query=Member+search+text',
        { headers: { accept: 'application/json', authorization: `Bearer ${token}` }, redirect: 'manual' },
      ]));
      expect(match).not.toHaveBeenCalled();
      expect(put).not.toHaveBeenCalled();
    } finally {
      vi.unstubAllGlobals();
    }
  });

  it('reads and writes only public metadata in a cache without containing the credential', async () => {
    const token = 'test-only-tmdb-token';
    const data = { id: 350, title: 'Fixture' };
    const fetch = vi.fn(async () => Response.json(data));
    const match = vi.fn().mockRejectedValueOnce(new Error('cache unavailable')).mockResolvedValueOnce(Response.json(data));
    const put = vi.fn().mockRejectedValueOnce(new Error('cache unavailable'));
    vi.stubGlobal('fetch', fetch);
    vi.stubGlobal('caches', { default: { match, put } });
    try {
      const tmdb = new Tmdb({ ...E, TMDB_KEY: token });
      expect(await tmdb.get('movie/350', {}, 'fr-FR')).toEqual(data);
      expect(await tmdb.get('movie/350', {}, 'fr-FR')).toEqual(data);
      expect(fetch).toHaveBeenCalledTimes(1);
      const cacheKey = 'https://tmdb.cache.sokoul/3/movie/350?language=fr-FR';
      expect(match.mock.calls).toEqual([[cacheKey], [cacheKey]]);
      expect(put.mock.calls[0][0]).toBe(cacheKey);
      const payload = put.mock.calls[0][1] as Response;
      expect(await payload.json()).toEqual(data);
      expect(payload.headers.get('cache-control')).toBe('public, max-age=21600');
    } finally {
      vi.unstubAllGlobals();
    }
  });

  it('needs the shared key: without TMDB_KEY it says the catalogue is unavailable', async () => {
    const token = await webSession('owner@example.com');
    expect(await call('GET', '/api/catalog/title/movie/603', { token })).toEqual({ status: 503, body: { error: 'catalog_unavailable' } });
    expect((await call('GET', '/api/catalog/title/movie/603')).status).toBe(401);
  });

  it('gives cards in the PC shapes: CDN images only, no card without an id or a title', () => {
    const cards = items([film(1), { id: 2 }, { title: 'x' }, film(3, { poster_path: 'https://evil.example/x.jpg' })], 'movie');
    expect(cards).toEqual([
      { kind: 'movie', id: 1, title: 'Film 1', year: 2024, poster: 'https://image.tmdb.org/t/p/w342/p1.jpg', backdrop: 'https://image.tmdb.org/t/p/w780/b1.jpg', date: '2024-05-01' },
      { kind: 'movie', id: 3, title: 'Film 3', year: 2024, poster: null, backdrop: 'https://image.tmdb.org/t/p/w780/b3.jpg', date: '2024-05-01' },
    ]);
  });

  it("serves the apps' own page plan, French by default", async () => {
    const plan = await get('sections/home', new FakeTmdb({}));
    // Same order as PagePlans.home; the saga row uses the shared curated list.
    expect(plan.map((r: any) => r.id)).toEqual((plans.sections.home as any[]).filter((r) => r.type !== 'reading').map((r) => r.id));
    expect(plan.find((r: any) => r.id === 'moods').links[0]).toEqual({ title: 'Frissons', route: 'shelf/mood/movie-chills' });
    expect((await get('sections/home', new FakeTmdb({}), 'u1', 'en'))[0].title).toBe('Top 10 Films');
  });

  it('resolves a row from its exported request: keywords to ids, then discover', async () => {
    const tmdb = new FakeTmdb({
      'search/keyword': { results: [{ id: 9, name: 'Plot Twist' }] },
      'discover/movie': { results: [film(1), film(1), film(2, { poster_path: null, backdrop_path: null })], total_pages: 3 },
    });
    const page = await get('shelf/mood/movie-puzzle', tmdb);
    expect(page.more).toBe(true);
    expect(page.items).toHaveLength(3);
    const discover = tmdb.asked.find((a) => a.path === 'discover/movie')!;
    expect(discover.params.with_keywords).toBe('9');
    expect(discover.params['vote_average.gte']).toBe('7.0');
    // A titles row drops cards without art and repeats; a Top 10 stops at ten with no next page.
    const row = await get('sections/home/rows/spec-m-action', tmdb);
    expect(row.items.map((i: any) => i.id)).toEqual([1]);
    const top = await get('sections/home/rows/top-movie', new FakeTmdb({
      'trending/movie/week': { results: Array.from({ length: 14 }, (_, i) => film(i + 1)), total_pages: 9 },
    }));
    expect(top.more).toBe(false);
    expect(top.items).toHaveLength(10);
  });

  it("puts the profile's own resume points in Continue watching, and only that account's", async () => {
    await E.DB.exec("INSERT OR IGNORE INTO users (id, email, role, created_at) VALUES ('u-cat', 'cat@example.com', 'member', 0)");
    await E.DB.prepare('INSERT OR REPLACE INTO sync_resume (user_id, profile_id, item_key, updated_at, deleted, seq, kind, tmdb_id, position_ms, duration_ms, finished, title, image) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)')
      .bind('u-cat', 'p1', 'movie:603', 10, 0, 1, 'movie', 603, 60_000, 7_200_000, 0, 'Matrix', '/m.jpg').run();
    const tmdb = new FakeTmdb({ 'trending/all/week': { results: [{ ...film(5), media_type: 'movie' }, { id: 6, media_type: 'person', name: 'X' }] } });
    const home = await get('home?profile=p1', tmdb, 'u-cat');
    expect(home.rows[0]).toEqual({ id: 'continue', title: 'Reprendre', items: [{
      kind: 'movie', id: 603, title: 'Matrix', backdrop: 'https://image.tmdb.org/t/p/w780/m.jpg',
      resume: { season: null, episode: null, positionMs: 60000, durationMs: 7200000, subtitle: null },
    }] });
    expect(home.rows[1].items.map((i: any) => i.id)).toEqual([5]);
    const other = await get('home?profile=p1', tmdb, 'someone-else');
    expect(other.rows.find((r: any) => r.id === 'continue')).toBeUndefined();
  });

  it('builds recommendations only from the selected profile in the caller’s account', async () => {
    const owner = 'u-recommendation';
    await E.DB.exec("INSERT OR IGNORE INTO users (id, email, role, created_at) VALUES ('u-recommendation', 'recommendation@example.com', 'member', 0)");
    await E.DB.prepare('INSERT OR REPLACE INTO sync_resume (user_id, profile_id, item_key, updated_at, deleted, seq, kind, tmdb_id, position_ms, duration_ms, finished) VALUES (?,?,?,?,?,?,?,?,?,?,?)')
      .bind(owner, 'p1', 'movie:603', 10, 0, 1, 'movie', 603, 360_000, 7_200_000, 0).run();
    const tmdb = new FakeTmdb({ 'movie/603/recommendations': { results: [film(603), film(6), film(6)] } });
    const row = (plans.sections.home as any[]).find((r) => r.type === 'because')!.id;
    expect(await get(`sections/home/rows/${row}?profile=p1`, tmdb, 'someone-else')).toEqual({ items: [], more: false });
    expect(await get(`sections/home/rows/${row}?profile=p2`, tmdb, owner)).toEqual({ items: [], more: false });
    expect(tmdb.asked).toHaveLength(0);
    expect(await get(`sections/home/rows/${row}?profile=p1`, tmdb, owner)).toEqual({
      items: [expect.objectContaining({ id: 6, kind: 'movie' })], more: false,
    });
    expect(tmdb.asked).toHaveLength(1);
  });

  it('builds a title page as the PC does, and refuses bad ids and kinds', async () => {
    const tmdb = new FakeTmdb({ 'movie/603': {
      id: 603, title: 'Matrix', original_title: 'The Matrix', overview: ' ', release_date: '1999-03-31', runtime: 136, vote_average: 8.2,
      original_language: 'en', genres: [{ name: 'Action' }], poster_path: '/p.jpg', backdrop_path: '/b.jpg', tagline: 'Free your mind',
      images: { logos: [{ iso_639_1: 'fr', file_path: '/fr.svg' }, { iso_639_1: 'en', file_path: '/en.png' }], posters: [{ iso_639_1: null, file_path: '/clean.jpg' }], backdrops: [] },
      credits: { cast: [{ id: 1, name: 'Keanu', character: 'Neo', profile_path: '/k.jpg' }], crew: [{ id: 2, name: 'Lana', job: 'Director' }, { id: 2, name: 'Lana', job: 'Writer' }] },
      videos: { results: [
        { key: 'abcdefghijk', site: 'YouTube', type: 'Teaser', name: 'T' },
        { key: 'bad', site: 'YouTube', type: 'Trailer' },
        { key: 'zyxwvutsrqp', site: 'YouTube', type: 'Trailer', name: 'BA' },
      ] },
      'watch/providers': { results: { FR: { link: 'https://www.themoviedb.org/movie/603/watch', flatrate: [{ provider_name: 'Netflix', logo_path: '/n.jpg' }] } } },
      belongs_to_collection: { id: 12, name: 'Matrix Collection' },
      release_dates: { results: [{ iso_3166_1: 'FR', release_dates: [{ certification: '' }, { certification: '12' }] }] },
      recommendations: { results: [film(7)] },
    } });
    const t = await get('title/movie/603', tmdb);
    expect(t).toMatchObject({
      kind: 'movie', id: 603, title: 'Matrix', overview: null, year: 1999, runtime: 136, rating: 8.2, genres: ['Action'],
      logo: 'https://image.tmdb.org/t/p/w500/fr.png', cleanPoster: 'https://image.tmdb.org/t/p/w500/clean.jpg',
      backdrop: 'https://image.tmdb.org/t/p/w1280/b.jpg', certification: '12', director: 'Lana', tagline: 'Free your mind',
      cast: [{ name: 'Keanu', character: 'Neo', photo: 'https://image.tmdb.org/t/p/w185/k.jpg', id: 1 }],
      crew: [{ name: 'Lana', character: 'Director', id: 2, photo: null }],
      trailers: [{ key: 'zyxwvutsrqp', name: 'BA', type: 'Trailer' }, { key: 'abcdefghijk', name: 'T', type: 'Teaser' }],
      watch: [{ name: 'Netflix', type: 'flatrate', logo: 'https://image.tmdb.org/t/p/w92/n.jpg' }],
      similar: [expect.objectContaining({ id: 7 })], alertMarker: 'released', seasons: null,
      collection: { id: 12, title: 'Matrix Collection' },
    });
    await expect(get('title/person/603', tmdb)).rejects.toMatchObject({ status: 400, code: 'invalid_kind' });
    await expect(get('title/movie/-1', tmdb)).rejects.toMatchObject({ status: 400, code: 'invalid_id' });
    await expect(get('animation/0', tmdb)).rejects.toMatchObject({ status: 400, code: 'invalid_id' });
  });

  it('searches titles and people, and never sends an empty or oversized query to TMDB', async () => {
    const tmdb = new FakeTmdb({ 'search/multi': { results: [
      { ...film(1), media_type: 'movie' },
      { id: 4, media_type: 'person', name: 'Keanu', known_for_department: 'Acting' },
    ], total_pages: 2 } });
    expect(await get('search?q=matrix', tmdb)).toEqual({
      items: [expect.objectContaining({ id: 1 })], people: [{ name: 'Keanu', character: 'Acting', photo: null, id: 4 }], more: true,
    });
    expect(await get('search?q=%20', tmdb)).toEqual({ items: [], people: [], more: false });
    await expect(get(`search?q=${'x'.repeat(101)}`, tmdb)).rejects.toMatchObject({ code: 'query_too_long' });
    expect(tmdb.asked).toHaveLength(1);
  });

  it('serves curated sagas and opens TMDB collections linked on title pages', async () => {
    const tmdb = new FakeTmdb({ 'collection/12': {
      name: 'Collection', parts: [film(3), film(1, { release_date: '2004-08-05' }), film(2, { release_date: '2016-12-12' })],
    } });
    const collection = await get('collections/12', tmdb);
    expect(collection.title).toBe('Collection');
    expect(collection.items.map((item: any) => item.id)).toEqual([1, 2, 3]);
    const saga = await get('collections/star-wars', tmdb);
    expect(saga.title).toBe('Star Wars');
    expect(tmdb.asked[0]).toEqual({ path: 'collection/12', params: {}, language: 'fr-FR', useCache: true });
  });

  it('preserves the PC artwork, season and filmography response contracts', async () => {
    const tmdb = new FakeTmdb({
      'movie/2': { backdrop_path: '/bg.jpg', genres: [{ name: 'Science-fiction' }], images: {
        posters: [{ iso_639_1: null, file_path: '/textless.jpg' }],
      } },
      'tv/8/season/0': { name: 'Specials', episodes: [{ episode_number: 1, name: 'Pilot', still_path: '/still.jpg', runtime: 19 }] },
      'person/4': { name: 'Actor', profile_path: '/actor.jpg', biography: 'Bio', known_for_department: 'Acting',
        combined_credits: { cast: [{ ...film(2), media_type: 'movie', popularity: 3 }, { ...film(2), media_type: 'movie' }], crew: [] } },
    });
    expect(await get('artwork/movie/2', tmdb)).toEqual({
      cleanPoster: 'https://image.tmdb.org/t/p/w342/textless.jpg',
      backdrop: 'https://image.tmdb.org/t/p/w780/bg.jpg', logo: null, genre: 'Science-fiction',
    });
    expect(await get('season/8/0', tmdb)).toEqual({ id: 8, season: 0, name: 'Specials',
      episodes: [{ number: 1, name: 'Pilot', overview: null, still: 'https://image.tmdb.org/t/p/w300/still.jpg', runtime: 19, airDate: null }],
    });
    expect(await get('person/4', tmdb)).toEqual({ name: 'Actor', photo: 'https://image.tmdb.org/t/p/w342/actor.jpg',
      biography: 'Bio', knownFor: 'Acting', titles: [expect.objectContaining({ id: 2, kind: 'movie' })],
    });
  });

  it('returns shelf and browse pagination, brands, and the upcoming cinema calendar', async () => {
    const tmdb = new FakeTmdb({
      'watch/providers/movie': { results: [{ provider_id: plans.platforms[0].providerId, logo_path: '/platform.jpg' }] },
      [`company/${plans.studios[0].companyId}`]: { logo_path: '/studio.jpg' },
      'discover/movie': { results: [film(2)], total_pages: 5 },
    });
    expect(await get('browse/movies?page=2', tmdb)).toEqual({ items: [expect.objectContaining({ id: 2 })], more: true });
    expect(await get('upcoming?page=5', tmdb)).toEqual({ items: [expect.objectContaining({ id: 2 })], more: false });
    expect(tmdb.asked.slice(0, 2).map((a) => a.params)).toEqual([
      { page: '2', region: 'FR', include_adult: 'false', sort_by: 'popularity.desc' },
      expect.objectContaining({ page: '5', region: 'FR', with_release_type: '2|3', sort_by: 'primary_release_date.asc' }),
    ]);
    const brands = await get('brand-tiles/movie', tmdb);
    expect(brands.platforms[plans.platforms[0].slug].logo).toBe('https://image.tmdb.org/t/p/w300/platform.jpg');
    expect(brands.studios[plans.studios[0].slug].logo).toBe('https://image.tmdb.org/t/p/w300/studio.jpg');
    expect(tmdb.asked).toHaveLength(4 + plans.studios.length);
  });

  it('bounds route parameters before fetching and refuses unsupported plans', async () => {
    const tmdb = new FakeTmdb({});
    for (const path of ['browse/movies?page=0', 'upcoming?page=501', 'search?q=film&page=1.0', 'shelf/mood/movie-puzzle?page=0x1']) {
      await expect(get(path, tmdb)).rejects.toMatchObject({ status: 400, code: 'invalid_page' });
    }
    await expect(get('title/movie/0xA', tmdb)).rejects.toMatchObject({ code: 'invalid_id' });
    await expect(get('season/4/1e2', tmdb)).rejects.toMatchObject({ code: 'invalid_season' });
    await expect(get('search?type=', tmdb)).rejects.toMatchObject({ code: 'invalid_kind' });
    await expect(get('sections/__proto__', tmdb)).rejects.toMatchObject({ status: 404 });
    expect(tmdb.asked).toHaveLength(0);
  });

  it('keeps followed news private and does not re-announce an earlier episode', async () => {
    await E.DB.exec("INSERT OR IGNORE INTO users (id, email, role, created_at) VALUES ('u-news', 'news@example.com', 'member', 0)");
    for (const [id, told] of [[101, 'S2E3'], [102, 'S2E1']] as const) {
      await E.DB.prepare('INSERT OR REPLACE INTO sync_title_alerts (user_id, profile_id, item_key, updated_at, deleted, seq, kind, tmdb_id, told) VALUES (?,?,?,?,?,?,?,?,?)')
        .bind('u-news', 'p1', `tv:${id}`, 10, 0, id, 'tv', id, told).run();
    }
    const recent = { last_episode_to_air: { air_date: '2000-01-01', season_number: 2, episode_number: 2 } };
    const tmdb = new FakeTmdb({ 'tv/101': recent, 'tv/102': recent });
    expect(await get('followed/news?profile=p1', tmdb, 'someone-else')).toEqual([]);
    expect(await get('followed/news?profile=other', tmdb, 'u-news')).toEqual([]);
    expect(tmdb.asked).toHaveLength(0);
    expect(await get('followed/news?profile=p1', tmdb, 'u-news')).toEqual([
      { kind: 'tv', id: 102, marker: 'S2E2', season: 2, episode: 2 },
    ]);
    expect(tmdb.asked).toHaveLength(2);
    expect(tmdb.asked.every((a) => !a.useCache)).toBe(true);
  });

  it('serves anime page plans, search, shelves and bounded manga routes', async () => {
    const variables: any[] = [];
    const fetch = vi.fn(async (_url: string | URL | Request, init?: RequestInit) => { variables.push(JSON.parse(String(init?.body)).variables); return Response.json({ data: { Page: { media: [{ id: 91, type: 'ANIME', isAdult: false,
      title: { english: 'Cloud Anime', romaji: 'Cloud Anime' }, seasonYear: 2025,
      coverImage: { extraLarge: 'https://s4.anilist.co/file/anilistcdn/media/anime/cover/large/bx91.jpg' } }] } } }); });
    vi.stubGlobal('fetch', fetch);
    try {
      const tmdb = new FakeTmdb({});
      const plan = await get('sections/anime', tmdb);
      expect(plan.some((row: any) => row.id === 'anime-top')).toBe(true);
      expect(plan.find((row: any) => row.id === 'anime-tools').links).toEqual([
        { title: 'Calendrier des épisodes', route: 'anime-calendar' }, { title: 'Mangas', route: 'manga' },
      ]);
      const row = await get('sections/anime/rows/anime-top?page=1', tmdb);
      expect(row.items[0]).toMatchObject({ id: 91, kind: 'anime', title: 'Cloud Anime' });
      await get('sections/anime/rows/anime-next?page=1', tmdb);
      expect(variables.at(-1)).toMatchObject({ season: expect.any(String), year: expect.any(Number) });
      expect(['WINTER', 'SPRING', 'SUMMER', 'FALL']).toContain(variables.at(-1).season);
      expect(variables.at(-1).season).not.toBe('next');
      expect((await get('animation/search?kind=manga&q=Cloud', tmdb)).items[0]).toMatchObject({ id: 91, kind: 'manga' });
      await expect(get('animation/search?kind=unknown', tmdb)).rejects.toMatchObject({ status: 400, code: 'invalid_kind' });
      await expect(get('animation/99999999999', tmdb)).rejects.toMatchObject({ status: 400, code: 'invalid_id' });
    } finally { vi.unstubAllGlobals(); }
  });

  it('keeps a cold saga page under the free Worker subrequest budget', async () => {
    const tmdb = new FakeTmdb({});
    const page = await get('collections?page=1', tmdb);
    expect(page.items).toHaveLength(30);
    expect(tmdb.asked.length).toBeLessThanOrEqual(12);
    expect(tmdb.asked.every((call) => call.useCache === false)).toBe(true);
    const home = await get('sections/home', new FakeTmdb({}));
    expect(home.find((row: any) => row.id === 'sagas').links.some((link: any) => link.image?.startsWith('https://'))).toBe(true);
  });
});
