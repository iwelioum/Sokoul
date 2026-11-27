import { describe, expect, it, vi } from 'vitest';
import { Animation, boundedId, boundedPage, queryText } from '../src/animation';

const anime = (extra: object = {}) => ({ id: 1, type: 'ANIME', isAdult: false, title: { english: 'A Test', romaji: 'Test' }, seasonYear: 2024, coverImage: { extraLarge: 'https://s4.anilist.co/file/anilistcdn/media/anime/cover/large/bx1.jpg' }, ...extra });
const chapterId = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa';

describe('optional AniList and MangaDex catalogue', () => {
  it('bounds ids and pages before any provider request', () => {
    expect(boundedId('2147483647')).toBe(2147483647);
    expect(() => boundedId('2147483648')).toThrowError(expect.objectContaining({ code: 'invalid_id' }));
    expect(() => boundedPage('501')).toThrowError(expect.objectContaining({ code: 'invalid_page' }));
  });

  it('builds AniList variables on Page and Media with the requested anime or manga type', () => {
    const q = queryText({ kind: 'MANGA', page: 3, perPage: 24, search: 'Example', sort: 'SEARCH_MATCH', season: 'WINTER', year: 2027, country: 'JP' });
    expect(q.query).toContain('Page(page:$page,perPage:$perPage)');
    expect(q.query).toContain('media(type:$type,isAdult:false,search:$search,sort:$sort,season:$season,seasonYear:$year,countryOfOrigin:$country)');
    expect(q.query).not.toContain('media(page:');
    expect(q.variables).toEqual({ page: 3, perPage: 24, type: 'MANGA', search: 'Example', sort: 'SEARCH_MATCH', season: 'WINTER', year: 2027, country: 'JP' });
  });

  it('maps search results and filters adult or invalid catalogue entries', async () => {
    const fetcher = vi.fn(async (_url: string | URL | Request, init?: RequestInit) => {
      expect(init?.redirect).toBe('manual');
      const payload = JSON.parse(String(init?.body));
      expect(payload.query).toContain('isAdult:false');
      return Response.json({ data: { Page: { media: [anime(), anime({ id: 2, isAdult: true }), { id: 3, title: {} }] } } });
    });
    const result = await new Animation(fetcher as typeof fetch).search('anime', 'test', 1);
    expect(result).toEqual({ items: [{ kind: 'anime', id: 1, title: 'A Test', year: 2024,
      poster: 'https://s4.anilist.co/file/anilistcdn/media/anime/cover/large/bx1.jpg', backdrop: null }], more: false });
  });

  it('returns MangaDex chapter references and only approved direct image URLs', async () => {
    const fetcher = vi.fn(async (input: string | URL | Request) => {
      const url = String(input);
      if (url === 'https://graphql.anilist.co') return Response.json({ data: { Media: { ...anime({ type: 'MANGA' }), title: { english: 'A Test', romaji: 'Test' } } } });
      if (url.startsWith('https://api.mangadex.org/manga?')) return Response.json({ data: [{ id: chapterId, attributes: { links: { al: '1' } } }] });
      if (url.includes('/feed?')) {
        expect(url).toContain('includes%5B%5D=scanlation_group');
        return Response.json({ data: [{ id: chapterId, attributes: { chapter: '1', title: 'Start', pages: 2, translatedLanguage: 'en' }, relationships: [{ id: 'cccccccc-cccc-4ccc-8ccc-cccccccccccc', type: 'scanlation_group', attributes: { name: 'Test Group' } }] }], total: 1 });
      }
      if (url.includes('/at-home/server/')) return Response.json({ baseUrl: 'https://uploads.mangadex.org', chapter: { hash: '0123456789abcdef0123456789abcdef', data: ['page-1.jpg', 'page-2.jpg', '../private.jpg'] } });
      throw new Error('unexpected provider host');
    });
    const api = new Animation(fetcher as typeof fetch);
    expect(await api.chapters(1, 'en-US')).toEqual([{ id: chapterId, mangaId: chapterId, number: '1', volume: null, title: 'Start', language: 'en', pages: 2, group: 'Test Group', groupId: 'cccccccc-cccc-4ccc-8ccc-cccccccccccc', groups: [{ id: 'cccccccc-cccc-4ccc-8ccc-cccccccccccc', name: 'Test Group' }] }]);
    expect(await api.pages(1, chapterId, 'en-US')).toEqual([
      `https://uploads.mangadex.org/data/0123456789abcdef0123456789abcdef/page-1.jpg`,
      `https://uploads.mangadex.org/data/0123456789abcdef0123456789abcdef/page-2.jpg`,
    ]);
    await expect(api.pages(1, 'not-a-uuid', 'en-US')).rejects.toMatchObject({ status: 404 });
    expect(fetcher.mock.calls.every(([input]) => String(input).startsWith('https://graphql.anilist.co') || String(input).startsWith('https://api.mangadex.org/'))).toBe(true);
  });

  it('uses a stable optional-provider error when AniList fails', async () => {
    const api = new Animation(async () => new Response('unavailable', { status: 503 }));
    await expect(api.search('anime', '', 1)).rejects.toMatchObject({ status: 502, code: 'anime_unavailable' });
  });

  it('credits every scanlation group and excludes a chapter if any co-publisher is blocked', async () => {
    const first = 'cccccccc-cccc-4ccc-8ccc-cccccccccccc';
    const second = 'dddddddd-dddd-4ddd-8ddd-dddddddddddd';
    const fetcher = vi.fn(async (input: string | URL | Request) => {
      const url = String(input);
      if (url === 'https://graphql.anilist.co') return Response.json({ data: { Media: { ...anime({ type: 'MANGA' }), title: { english: 'A Test', romaji: 'Test' } } } });
      if (url.startsWith('https://api.mangadex.org/manga?')) return Response.json({ data: [{ id: chapterId, attributes: { links: { al: '1' } } }] });
      if (url.includes('/feed?')) return Response.json({ data: [{ id: chapterId, attributes: { chapter: '1', pages: 1, translatedLanguage: 'en' }, relationships: [
        { id: first, type: 'scanlation_group', attributes: { name: 'First Group' } },
        { id: second, type: 'scanlation_group', attributes: { name: 'Second Group' } },
      ] }], total: 1 });
      throw new Error('unexpected provider host');
    });
    const allowed = await new Animation(fetcher as typeof fetch).chapters(1, 'en');
    expect(allowed[0].groups).toEqual([{ id: first, name: 'First Group' }, { id: second, name: 'Second Group' }]);
    const blocked = await new Animation(fetcher as typeof fetch, new Set([second])).chapters(1, 'en');
    expect(blocked).toEqual([]);
  });
  it('does not return manga image URLs from an unapproved host and preserves provider retry hints', async () => {
    const fetcher = vi.fn(async (input: string | URL | Request) => {
      const url = String(input);
      if (url === 'https://graphql.anilist.co') return Response.json({ data: { Media: { ...anime({ type: 'MANGA' }), title: { english: 'A Test', romaji: 'Test' } } } });
      if (url.startsWith('https://api.mangadex.org/manga?')) return Response.json({ data: [{ id: chapterId, attributes: { links: { al: '1' } } }] });
      if (url.includes('/feed?')) return Response.json({ data: [{ id: chapterId, attributes: { chapter: '1', pages: 1, translatedLanguage: 'en' }, relationships: [{ id: 'cccccccc-cccc-4ccc-8ccc-cccccccccccc', type: 'scanlation_group', attributes: { name: 'Test Group' } }] }] });
      if (url.includes('/at-home/server/')) return Response.json({ baseUrl: 'https://s4.anilist.co', chapter: { hash: '0123456789abcdef0123456789abcdef', data: ['page.jpg'] } });
      throw new Error('unexpected provider host');
    });
    const blocked = new Animation(fetcher as typeof fetch, new Set(['cccccccc-cccc-4ccc-8ccc-cccccccccccc']));
    expect(await blocked.chapters(1, 'en')).toEqual([]);
    await expect(blocked.pages(1, chapterId, 'en')).rejects.toMatchObject({ status: 404 });
    const unapprovedHost = new Animation(fetcher as typeof fetch);
    expect(await unapprovedHost.pages(1, chapterId, 'en')).toEqual([]);
    const limited = new Animation(async () => new Response('limited', { status: 429, headers: { 'retry-after': '18' } }));
    await expect(limited.search('anime', '', 1)).rejects.toMatchObject({ status: 429, code: 'anime_unavailable', retryAfter: 18 });
  });

});
