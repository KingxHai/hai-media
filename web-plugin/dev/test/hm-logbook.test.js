// node --test web-plugin/dev/test/*.test.js   (port of LogboekModelTest rules)
const test = require('node:test');
const assert = require('node:assert/strict');
globalThis.HaiMedia = { lang: 'nl', t: (nl) => nl };
const L = require('../../web/hm-logbook.js');

const H = 60 * L.TICKS_PER_MINUTE; // ticks per hour
let n = 0;
const ep = (day, hours, o = {}) => Object.assign({ id: 'e' + (++n), isEpisode: true, title: 'x', seriesName: 'Show', seriesId: 's1', runtimeTicks: hours * H, played: true, positionTicks: 0, lastPlayed: new Date(day + 'T20:00:00'), day, genres: [] }, o);
const mv = (day, hours, o = {}) => ep(day, hours, Object.assign({ isEpisode: false, seriesName: null, seriesId: null }, o));

test('toEntry: needs LastPlayedDate and movie/episode', () => {
  assert.equal(L.toEntry({ Type: 'Movie', UserData: {} }), null);
  assert.equal(L.toEntry({ Type: 'Series', UserData: { LastPlayedDate: '2026-01-01T10:00:00Z' } }), null);
  const e = L.toEntry({ Id: 'a', Type: 'Episode', Name: 'Pilot', SeriesName: 'S', SeriesId: 's', ParentIndexNumber: 1, IndexNumber: 2, RunTimeTicks: 2 * H, UserData: { LastPlayedDate: '2026-03-04T10:00:00Z', Played: true, PlayCount: 3 }, Genres: ['Drama'] });
  assert.equal(e.isEpisode, true); assert.equal(L.minutes(e), 120); assert.equal(e.season, 1);
});

test('minutes: finished counts once (PlayCount ignored), partial to resume point', () => {
  assert.equal(L.minutes(mv('2026-01-01', 2)), 120);
  assert.equal(L.minutes(mv('2026-01-01', 2, { played: false, positionTicks: 30 * L.TICKS_PER_MINUTE })), 30);
});

test('merge: played wins, partial needs a resume point, newest first', () => {
  const a = mv('2026-01-01', 1, { id: 'a' });
  const a2 = mv('2026-01-05', 1, { id: 'a', played: false, positionTicks: 5 });
  const b = mv('2026-01-03', 1, { id: 'b', played: false, positionTicks: 0 });
  const c = mv('2026-01-04', 1, { id: 'c', played: false, positionTicks: 10 });
  assert.deepEqual(L.merge([a], [a2, b, c]).map((x) => x.id), ['c', 'a']);
});

test('periodStart: Monday weeks, month, year', () => {
  assert.equal(L.periodStart('WEEK', '2026-11-25'), '2026-11-23'); // Wednesday → Monday
  assert.equal(L.periodStart('WEEK', '2026-11-29'), '2026-11-23'); // Sunday
  assert.equal(L.periodStart('WEEK', '2026-11-23'), '2026-11-23');
  assert.equal(L.periodStart('MONTH', '2026-11-25'), '2026-11-01');
  assert.equal(L.periodStart('YEAR', '2026-11-25'), '2026-01-01');
  assert.equal(L.periodStart('ALL', '2026-11-25'), null);
});

test('hoursText', () => {
  assert.equal(L.hoursText(84.4), '84');
  assert.equal(L.hoursText(3.4), '3,5');
  assert.equal(L.hoursText(3.2), '3');
  assert.equal(L.hoursText(0.1), '0');
  globalThis.HaiMedia.lang = 'en';
  assert.equal(L.hoursText(3.6), '3.5');
  globalThis.HaiMedia.lang = 'nl';
});

test('stats: counts, top series by episodes, genres by hours', () => {
  const all = [
    ep('2026-11-24', 1, { genres: ['Drama'] }), ep('2026-11-24', 1, { genres: ['Drama'] }),
    ep('2026-11-20', 0.5, { seriesId: 's2', seriesName: 'Other', genres: ['Comedy'] }),
    ep('2026-11-25', 1, { played: false, positionTicks: 0.5 * H, genres: ['Drama'] }),
    mv('2026-11-23', 2, { genres: ['Action', 'Action'] }),
    mv('2025-05-01', 2),
  ];
  const w = L.stats(all, 'WEEK', '2026-11-25');
  assert.equal(w.hours, 1 + 1 + 0.5 + 2);
  assert.equal(w.films, 1); assert.equal(w.episodes, 2); assert.equal(w.series, 1);
  assert.deepEqual(w.topSeries.map((s) => [s.name, s.episodes]), [['Show', 3]]);
  assert.deepEqual(w.topGenres.map((g) => g.name), ['Drama', 'Action']);
  assert.equal(w.topGenres[1].count, 1);
  assert.equal(w.bars.length, 7); assert.equal(w.bars[0].label, 'ma'); assert.equal(w.bars[0].hours, 2); assert.equal(w.bars[1].hours, 2);
  const m = L.stats(all, 'MONTH', '2026-11-25');
  assert.equal(m.series, 2); assert.equal(m.bars.length, 30); assert.equal(m.bars[0].label, '1'); assert.equal(m.bars[1].label, ''); assert.equal(m.bars[4].label, '5');
  const y = L.stats(all, 'YEAR', '2026-11-25');
  assert.equal(y.bars.length, 12); assert.equal(y.bars[10].hours, m.hours);
  const a = L.stats(all, 'ALL', '2026-11-25');
  assert.equal(a.films, 2);
  assert.equal(a.bars.length, 19); // May 2025 … Nov 2026, per month
  assert.equal(a.barsUnit, 'per maand');
});

test('bars ALL: minimum 6 months, per year beyond 2 years', () => {
  const recent = [mv('2026-11-01', 1)];
  assert.equal(L.stats(recent, 'ALL', '2026-11-25').bars.length, 6);
  const old = [mv('2021-03-01', 1), mv('2026-11-01', 1)];
  const s = L.stats(old, 'ALL', '2026-11-25');
  assert.deepEqual(s.bars.map((b) => b.label), ["'21", "'22", "'23", "'24", "'25", "'26"]);
  assert.equal(s.barsUnit, 'per jaar');
});
