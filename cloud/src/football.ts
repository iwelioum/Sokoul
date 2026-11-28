import { ApiError } from './util';

/**
 * Public football schedule for the account website, read from the OpenFootball dataset (public domain, CC0).
 * The reply follows the home server's `SportScoreBody` so web/js/screens/live.js renders both hosts the same way.
 */

interface Match { round?: string; date?: string; time?: string; team1?: string; team2?: string; score?: { ft?: unknown } }

export interface ScoreBody {
  title: string; league: string; start: number; state: 'Scheduled' | 'Finished'; clock: null;
  homeScore: string | null; awayScore: string | null; broadcasters: string[]; usualBroadcasts: boolean;
  provenance: { providerId: string; externalEventId: string; fetchedAt: number; freshness: 'Fresh' | 'Stale' | 'Unknown' }[];
}

const DAY_MS = 86_400_000;
const SOURCE = 'https://raw.githubusercontent.com/openfootball/football.json/master/';
const LEAGUES = [{ file: 'fr.1', label: 'Ligue 1' }, { file: 'fr.2', label: 'Ligue 2' }];
const MAX_MATCHES = 600;

/** Season label "2026-27": a season starts in July. */
export function seasonOf(now: number): string {
  const d = new Date(now);
  const year = d.getUTCFullYear() - (d.getUTCMonth() < 6 ? 1 : 0);
  return year + '-' + String(year + 1).slice(-2);
}

/** OpenFootball times are local French kick-off times; turn "YYYY-MM-DD" + "HH:MM" into epoch milliseconds. */
export function parisTime(day: string, time: string | undefined): number {
  const [y, m, d] = day.split('-').map(Number);
  const hm = typeof time === 'string' && /^\d{2}:\d{2}$/.test(time) ? time.split(':').map(Number) : [12, 0];
  const asUtc = Date.UTC(y, m - 1, d, hm[0], hm[1]);
  const parts = new Intl.DateTimeFormat('en-GB', {
    timeZone: 'Europe/Paris', hourCycle: 'h23', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit',
  }).formatToParts(new Date(asUtc));
  const get = (type: string) => Number(parts.find(p => p.type === type)?.value);
  const shown = Date.UTC(get('year'), get('month') - 1, get('day'), get('hour'), get('minute'));
  return asUtc - (shown - asUtc);
}

async function seasonMatches(season: string, file: string): Promise<Match[]> {
  const response = await fetch(SOURCE + season + '/' + file + '.json', {
    redirect: 'error',
    signal: AbortSignal.timeout(6000),
    cf: { cacheTtlByStatus: { '200-299': 3600, '400-599': 60 }, cacheEverything: true },
  });
  if (!response.ok) throw new ApiError(503, 'calendar_unavailable');
  const body = await response.json<{ matches?: unknown }>();
  if (!Array.isArray(body.matches) || body.matches.length > MAX_MATCHES) throw new ApiError(503, 'calendar_unavailable');
  return body.matches as Match[];
}

/** Matches from three days ago to two weeks ahead, both leagues, sorted by kick-off. */
export function toScores(matches: Match[], label: string, now: number): ScoreBody[] {
  const first = new Date(now - 3 * DAY_MS).toISOString().slice(0, 10);
  const last = new Date(now + 14 * DAY_MS).toISOString().slice(0, 10);
  return matches.flatMap((m, index) => {
    if (!m || typeof m.date !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(m.date) || m.date < first || m.date > last) return [];
    if (typeof m.team1 !== 'string' || typeof m.team2 !== 'string') return [];
    const home = m.team1.trim().slice(0, 80);
    const away = m.team2.trim().slice(0, 80);
    if (!home || !away) return [];
    const ft = m.score?.ft;
    const final = Array.isArray(ft) && ft.length === 2 && ft.every(n => Number.isInteger(n) && (n as number) >= 0);
    return [{
      title: home + ' – ' + away,
      league: label,
      start: parisTime(m.date, m.time),
      state: final ? 'Finished' : 'Scheduled',
      clock: null,
      homeScore: final ? String((ft as number[])[0]) : null,
      awayScore: final ? String((ft as number[])[1]) : null,
      broadcasters: [],
      usualBroadcasts: false,
      provenance: [{ providerId: 'openfootball', externalEventId: label + ':' + m.date + ':' + index, fetchedAt: now, freshness: 'Fresh' }],
    } satisfies ScoreBody];
  });
}

export async function calendar(now: number): Promise<ScoreBody[]> {
  const season = seasonOf(now);
  const results = await Promise.allSettled(LEAGUES.map(async l => toScores(await seasonMatches(season, l.file), l.label, now)));
  if (results.every(r => r.status === 'rejected')) throw new ApiError(503, 'calendar_unavailable');
  return results.flatMap(r => r.status === 'fulfilled' ? r.value : []).sort((a, b) => a.start - b.start);
}
