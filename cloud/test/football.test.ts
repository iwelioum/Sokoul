import { describe, expect, it } from 'vitest';
import { parisTime, seasonOf, toScores } from '../src/football';

const now = Date.UTC(2026, 10, 28, 12);

describe('football calendar', () => {
  it('names the season that started in July', () => {
    expect(seasonOf(now)).toBe('2026-27');
    expect(seasonOf(Date.UTC(2027, 2, 1))).toBe('2026-27');
  });

  it('reads kick-off times as Paris time', () => {
    expect(parisTime('2026-11-29', '21:00')).toBe(Date.UTC(2026, 10, 29, 20)); // winter, UTC+1
    expect(parisTime('2026-08-15', '21:00')).toBe(Date.UTC(2026, 7, 15, 19)); // summer, UTC+2
  });

  it('keeps the window, shapes rows like the home server and drops malformed ones', () => {
    const rows = toScores([
      { date: '2026-11-26', time: '20:45', team1: 'Lyon', team2: 'Nice', score: { ft: [2, 1] } },
      { date: '2026-11-29', time: '21:00', team1: 'PSG', team2: 'OM' },
      { date: '2026-10-01', team1: 'Old', team2: 'Match' },
      { date: '2026-11-30', team1: ' ', team2: 'Lens' },
      { date: 'soon', team1: 'A', team2: 'B' },
      { date: '2026-11-30', team1: 'A', team2: 'B', score: { ft: [1, -1] } },
    ], 'Ligue 1', now);
    expect(rows.map(r => r.title)).toEqual(['Lyon – Nice', 'PSG – OM', 'A – B']);
    expect(rows[0]).toMatchObject({ state: 'Finished', homeScore: '2', awayScore: '1', league: 'Ligue 1', broadcasters: [] });
    expect(rows[1]).toMatchObject({ state: 'Scheduled', homeScore: null, start: Date.UTC(2026, 10, 29, 20) });
    expect(rows[2].state).toBe('Scheduled');
  });
});
