// node --test web-plugin/dev/test/*.test.js   (port of the app's AdminCleanup rules)
const test = require('node:test');
const assert = require('node:assert/strict');
globalThis.HaiMedia = { lang: 'en', t: (nl, en) => en };
const C = require('../../web/hm-cleanup.js');

const now = new Date(2026, 11, 1, 12, 0);
const daysAgo = (d) => new Date(now.getTime() - d * 86400000);
const title = (id, name, added, isSeries = false) => ({ id, name, isSeries, year: 2020, added: added == null ? null : daysAgo(added) });

test('never: nobody started it, oldest first, recent additions left out', () => {
  const r = C.build([title('a', 'New', 5), title('b', 'Old', 900), title('c', 'Mid', 400), title('d', 'Watched', 1000)],
    [{ titleId: 'd', user: 'Hai', at: daysAgo(3) }], now, {}, false);
  assert.deepEqual(r.never.map((x) => x.title.name), ['Old', 'Mid']);
  assert.deepEqual(r.stale.map((x) => x.title.name), ['Watched']);
});

test('stale: most recent of both sources counts, plays from the history, seasons per show', () => {
  const show = title('s', 'Show', 800, true), movie = title('m', 'Movie', 800);
  const r = C.build([show, movie], [
    { titleId: 'm', user: 'Hai', at: daysAgo(2) },
    { titleId: 'm', user: 'Sam', at: daysAgo(300), plays: 3, fromHistory: true },
    { titleId: 's', user: 'Sam', at: daysAgo(400), season: 1, plays: 2, fromHistory: true },
    { titleId: 's', user: 'Hai', at: daysAgo(90), season: 2 },
  ], now, { s: [{ number: 2, id: 's2' }, { number: 1, id: 's1' }, { number: 3, id: 's3' }] }, true);
  assert.deepEqual(r.stale.map((x) => x.title.name), ['Show', 'Movie']);
  const m = r.stale[1]; assert.equal(m.plays, 3); assert.equal(m.fromHistory, false); assert.equal(m.lastBy, 'Hai');
  const s = r.stale[0]; assert.deepEqual(s.seasons.map((x) => x.number), [1, 2, 3]);
  assert.equal(s.seasons[0].lastBy, 'Sam'); assert.equal(s.seasons[2].lastWatched, null);
  assert.equal(r.withHistory, true);
});

test('popular: by number of different viewers, then plays', () => {
  const p = C.popular([{ titleId: 'a', user: 'x' }, { titleId: 'a', user: 'y' }, { titleId: 'b', user: 'x', plays: 9 }, { titleId: 'c', user: 'x' }]);
  assert.equal(p[0].id, 'a'); assert.equal(p[0].viewers, 2); assert.equal(p[1].id, 'b');
});

test('parseHistory: Playback Reporting answer', () => {
  const rows = C.parseHistory(['ItemId', 'UserName', 'LastPlayed', 'Plays'],
    [['E4BA1BC287B60E1BBFDB91BFA06EB71D', 'kijker', '2026-12-01 00:54:01.7084862', '4'], ['nope', 'x', '2026-01-01 00:00:00', '1']]);
  assert.equal(rows.length, 1);
  assert.equal(rows[0].itemId, 'e4ba1bc287b60e1bbfdb91bfa06eb71d');
  assert.equal(rows[0].at.getHours(), 0); assert.equal(rows[0].at.getMinutes(), 54); assert.equal(rows[0].plays, 4);
});

test('bytes and ago', () => {
  assert.equal(C.bytes(350e6), '350 MB'); assert.equal(C.bytes(4.2e9), '4.2 GB'); assert.equal(C.bytes(57e9), '57 GB'); assert.equal(C.bytes(1.5e12), '1.5 TB');
  assert.equal(C.ago(daysAgo(400), now), 'over a year ago');
});
