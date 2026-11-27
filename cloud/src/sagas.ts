import curated from './curated_sagas.json';
import all from './all_sagas.json';
import { ApiError } from './util';
import { image, items, Tmdb, type CatalogItem } from './catalog';

type Saga = { id: string; title: string; poster: string | null; collections: number[]; extras: number[]; series: number[]; order: number[] };
function sagaPoster(value: unknown): string | null {
  if (typeof value !== 'string' || value.length > 2048) return null;
  if (value.startsWith('https://assets.fanart.tv/fanart/') && !/\s/.test(value)) return value;
  try {
    const url = new URL(value); if (url.hostname !== 'image.tmdb.org') return null;
    const filename = url.pathname.split('/').pop() ?? '';
    return /^[A-Za-z0-9_.-]+\.(?:jpg|jpeg|png|svg|webp)$/i.test(filename) ? image(`/${filename}`, 'w342') : null;
  } catch { return null; }
}
const curatedRows = (curated as any).sagas as any[];
const featured = new Set(curatedRows.flatMap((x) => Array.isArray(x.collectionIds) ? x.collectionIds : []));
const sagas: Saga[] = [
  ...curatedRows.flatMap((x) => typeof x.key === 'string' && typeof x.name === 'string' ? [{
    id: x.key, title: x.nameFr || x.name, poster: sagaPoster(x.logo),
    collections: x.collectionIds ?? [], extras: x.extraMovieIds ?? [], series: x.relatedSeriesTmdbIds ?? [], order: x.chronologicalOrderIds ?? [],
  }] : []),
  ...((all as any).sagas as any[]).flatMap((x) => Number.isInteger(x.id) && !featured.has(x.id) ? [{ id: String(x.id), title: String(x.name), poster: null, collections: [x.id], extras: [], series: [], order: [] }] : []),
];

export class Sagas {
  constructor(private readonly tmdb: Tmdb) {}
  async list(lang: string, page: number, limit = 30) {
    const size = Math.max(1, Math.min(30, limit));
    const entries = sagas.slice((page - 1) * size, page * size);
    const items = await Promise.all(entries.map(async (x, index) => {
      const collection = x.collections[0]; let backdrop: string | null = null;
      // Keep a cold 30-tile page under the Worker free subrequest budget: 12 direct fetches, no cache match/put.
      if (collection && index < 12) try { const o = await this.tmdb.get(`collection/${collection}`, {}, lang, false); backdrop = image(o.backdrop_path, 'w780'); } catch { /* Artwork is optional. */ }
      return { id: x.id, title: lang.startsWith('fr') ? x.title : (curatedRows.find((c) => c.key === x.id)?.name ?? x.title), poster: x.poster, backdrop };
    }));
    return { items, more: page * size < sagas.length };
  }
  async detail(lang: string, id: string) {
    const saga = sagas.find((x) => x.id === id);
    if (!saga) {
      if (!/^\d{1,10}$/.test(id) || Number(id) < 1) throw new ApiError(404, 'not_found');
      const data = await this.tmdb.get(`collection/${Number(id)}`, {}, lang);
      if (typeof data.name !== 'string') throw new ApiError(404, 'not_found');
      return { title: data.name, items: items(Array.isArray(data.parts) ? data.parts : [], 'movie').sort((a,b) => (a.date ?? '').localeCompare(b.date ?? '')) };
    }
    const chunks = await Promise.all([
      ...saga.collections.map(async (id) => items((await this.tmdb.get(`collection/${id}`, {}, lang)).parts ?? [], 'movie')),
      ...saga.extras.map(async (id) => items([await this.tmdb.get(`movie/${id}`, {}, lang)], 'movie')),
      ...saga.series.map(async (id) => items([await this.tmdb.get(`tv/${id}`, {}, lang)], 'tv')),
    ]);
    const order = new Map(saga.order.map((id, index) => [id, index]));
    const list = chunks.flat().filter((x, i, xs) => xs.findIndex((y) => y.kind === x.kind && y.id === x.id) === i)
      .sort((a,b) => (a.kind === 'movie' ? 0 : 1) - (b.kind === 'movie' ? 0 : 1) || (order.get(a.id) ?? Infinity) - (order.get(b.id) ?? Infinity) || (a.year ?? Infinity) - (b.year ?? Infinity));
    return { title: lang.startsWith('fr') ? saga.title : (curatedRows.find((c) => c.key === saga.id)?.name ?? saga.title), items: list as CatalogItem[] };
  }
}
