// node --test web-plugin/dev/test/   (port of SeerrExploreTest / SeerrTest / NetflixTop10Test rules)
const test = require('node:test');
const assert = require('node:assert/strict');
globalThis.HaiMedia = { lang: 'en', t: (nl, en) => en };
const S = require('../../web/hm-seerr.js');

const res = (id, type, status = 1, extra = {}) => Object.assign({ id, mediaType: type, title: 'T' + id, name: 'N' + id, mediaInfo: status ? { status } : undefined }, extra);

test('parseResult: persons out, titles, status, year', () => {
  assert.equal(S.parseResult({ id: 1, mediaType: 'person', name: 'X' }), null);
  const m = S.parseResult({ id: 5, mediaType: 'movie', title: 'Alien', releaseDate: '1979-05-25', voteAverage: 8.1, mediaInfo: { status: 5, jellyfinMediaId: 'ABCDEF0123456789abcdef0123456789' } });
  assert.equal(m.key, 'movie-5'); assert.equal(m.year, '1979'); assert.equal(m.status, S.Status.AVAILABLE);
  assert.equal(S.playableId(m), 'abcdef0123456789abcdef0123456789');
  const tv = S.parseResult({ id: 7, mediaType: 'tv', name: 'Dark', firstAirDate: '' });
  assert.equal(tv.title, 'Dark'); assert.equal(tv.year, null); assert.equal(tv.status, S.Status.UNKNOWN);
  assert.equal(S.playableId(tv), null);
});

test('parseDiscover removes duplicates and persons', () => {
  const r = S.parseDiscover({ results: [res(1, 'movie'), res(1, 'movie'), { id: 2, mediaType: 'person', name: 'p' }, res(1, 'tv')] });
  assert.deepEqual(r.map((x) => x.key), ['movie-1', 'tv-1']);
});

test('encodeQuery is strict RFC 3986', () => {
  assert.equal(S.encodeQuery('bob\'s burgers+1'), 'bob%27s%20burgers%2B1');
  assert.equal(S.encodeQuery('Amélie'), 'Am%C3%A9lie');
  assert.equal(S.encodeQuery('a-b_c.d~'), 'a-b_c.d~');
});

test('parseSeasons: requests raise unknown to pending, declined ignored, specials out', () => {
  const tv = {
    seasons: [{ seasonNumber: 0, episodeCount: 3 }, { seasonNumber: 2, episodeCount: 8 }, { seasonNumber: 1, episodeCount: 10 }, { seasonNumber: 3, episodeCount: 8 }],
    mediaInfo: { seasons: [{ seasonNumber: 1, status: 5 }], requests: [{ status: 2, seasons: [{ seasonNumber: 2 }] }, { status: 3, seasons: [{ seasonNumber: 3 }] }] },
  };
  const s = S.parseSeasons(tv);
  assert.deepEqual(s.map((x) => [x.number, x.status]), [[1, 5], [2, 2], [3, 1]]);
  assert.deepEqual(s.map((x) => x.requestable), [false, false, true]);
});

test('newSeasons: only shows with something there and open aired seasons, newest first', () => {
  const mk = (id, seasons, last) => ({ result: S.parseResult(res(id, 'tv')), seasons, lastAirDate: last });
  const se = (n, status, ep = 8, air = '2020-01-01') => ({ number: n, status, episodes: ep, airDate: air });
  const today = '2026-11-25';
  const out = S.newSeasons([
    mk(1, [se(1, 5), se(2, 1)], '2025-01-01'),
    mk(2, [se(1, 1), se(2, 1)], '2026-01-01'), // nothing on the server: unknown, not "new"
    mk(3, [se(1, 5), se(2, 1, 8, '2027-01-01')], '2026-06-01'), // future
    mk(4, [se(1, 4), se(2, 1), se(3, 7, 6, null)], '2026-10-01'),
    mk(5, [se(1, 5), se(2, 1, 0)], '2026-10-02'), // no episodes
  ], today);
  assert.deepEqual(out.map((x) => [x.result.tmdbId, x.open]), [[4, [2, 3]], [1, [2]]]);
  assert.equal(out[1].label, 'NEW S2');
  assert.equal(out[0].label, '+2 SEASONS');
});

test('similarSource: defining genres first, max 2 genres, max 10 keywords; path encodes , and |', () => {
  const src = S.similarSource('tv', 32726, [35, 16, 18], [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 1]);
  assert.deepEqual(src.genres, [16, 35]);
  assert.equal(src.keywords.length, 10);
  const p = S.sourcePath(src, 1, 'en', '2026-11-25');
  assert.equal(p, 'discover/tv?page=1&sortBy=popularity.desc&genre=16%2C35&keywords=1%7C2%7C3%7C4%7C5%7C6%7C7%7C8%7C9%7C10');
  assert.equal(S.sourceKeep(src, { tmdbId: 32726 }), false);
});

test('discover/movies|tv paths carry no language (it filters on original language in Jellyseerr)', () => {
  assert.equal(S.sourcePath({ kind: 'network', id: 49, sort: 'POPULAR' }, 2, 'nl', '2026-11-25'), 'discover/tv?page=2&network=49&sortBy=popularity.desc');
  assert.equal(S.sourcePath({ kind: 'list', name: 'MOVIES' }, 1, 'nl'), 'discover/movies?page=1');
  assert.equal(S.sourcePath({ kind: 'list', name: 'UPCOMING' }, 1, 'nl'), 'discover/movies/upcoming?page=1&language=nl');
  assert.equal(S.sourcePath({ kind: 'trending', type: null }, 1, 'nl'), 'discover/trending?page=1&language=nl');
  assert.ok(!S.sourcePath({ kind: 'genre', type: 'movie', id: 878, sort: 'NEW' }, 1, 'nl', '2026-11-25').includes('language'));
});

test('sort params per BrowseSort', () => {
  const d = '2026-11-25';
  assert.equal(S.sortParams('POPULAR', true, d), 'sortBy=popularity.desc');
  assert.equal(S.sortParams('POPULAR_NOW', true, d), 'sortBy=popularity.desc&primaryReleaseDateGte=2025-11-25&primaryReleaseDateLte=2026-11-25');
  assert.equal(S.sortParams('NEW', false, d), 'sortBy=first_air_date.desc&firstAirDateLte=2026-11-25');
  assert.equal(S.sortParams('SOON', false, d), 'sortBy=first_air_date.asc&firstAirDateGte=2026-11-26');
  assert.equal(S.sortParams('TOP_RATED', true, d), 'sortBy=vote_average.desc&voteCountGte=250');
  assert.equal(S.addYears('2024-02-29', -1), '2023-02-28');
  assert.equal(S.addDays('2026-12-31', 1), '2027-01-01');
});

test('source encode/decode round trip', () => {
  const list = [
    { kind: 'list', name: 'UPCOMING' }, { kind: 'trending', type: 'tv' }, { kind: 'trending', type: null },
    { kind: 'genre', type: 'movie', id: 28, sort: 'NEW' }, { kind: 'studio', id: 41077, sort: 'POPULAR' },
    { kind: 'network', id: 213, sort: 'POPULAR', top10: true }, { kind: 'rec', type: 'movie', id: 5 },
    { kind: 'sim', type: 'tv', id: 9, genres: [16], keywords: [1, 2] }, { kind: 'collection', id: 10 },
  ];
  for (const s of list) assert.deepEqual(S.decodeSource(S.encodeSource(s)), Object.assign({}, s, s.kind === 'network' ? {} : {}));
  assert.equal(S.decodeSource('genre:x:1'), null);
  assert.equal(S.decodeSource('studio:abc'), null);
  assert.equal(S.decodeSource('nope'), null);
  assert.equal(S.decodeSource('genre:tv:18').sort, 'POPULAR');
});

test('collections: released only, incomplete, most complete first', () => {
  const col = (id, name, parts) => S.parseCollection({ id, name, parts }, '2026-11-25');
  const p = (id, status, date) => ({ id, title: 'm' + id, releaseDate: date, mediaInfo: { status } });
  const a = col(1, 'A', [p(1, 5, '2001-01-01'), p(2, 1, '2003-01-01'), p(3, 5, '2002-01-01'), p(4, 1, '2030-01-01')]);
  assert.equal(a.total, 3); assert.equal(a.have, 2); assert.ok(a.incomplete); assert.equal(a.progressLabel, '2 of 3');
  assert.deepEqual(a.released.map((r) => r.tmdbId), [1, 3, 2]);
  const b = col(2, 'B', [p(5, 5, '2001-01-01'), p(6, 1, '2002-01-01')]);
  const c = col(3, 'C', [p(7, 5, '2001-01-01')]);
  const d = col(4, 'D', [p(8, 1, '2001-01-01')]);
  assert.deepEqual(S.incompleteCollections([b, c, a, d, a]).map((x) => x.id), [1, 2]);
  assert.equal(S.collectionId({ collection: { id: 9 } }), 9);
  assert.equal(S.collectionId({}), null);
});

test('hideAvailable + pickSeeds', () => {
  const list = S.parseDiscover({ results: [res(1, 'movie', 5), res(2, 'movie', 2), res(3, 'tv', 1)] });
  assert.deepEqual(S.hideAvailable(list, new Set(['tv-3'])).map((r) => r.key), ['movie-2']);
  const seeds = S.pickSeeds([{ type: 'tv', tmdbId: 1 }, { type: 'tv', tmdbId: 1 }, { type: 'movie', tmdbId: 1 }, { type: 'movie', tmdbId: 2 }]);
  assert.deepEqual(seeds.map((s) => s.type + s.tmdbId), ['tv1', 'movie1']);
});

test('trailerKey prefers Trailer then Teaser, YouTube only', () => {
  assert.equal(S.trailerKey([{ site: 'Vimeo', key: 'v', type: 'Trailer' }, { site: 'YouTube', key: 't1', type: 'Teaser' }, { site: 'YouTube', key: 'tr', type: 'Trailer' }]), 'tr');
  assert.equal(S.trailerKey([{ site: 'YouTube', key: 't1', type: 'Teaser' }, { site: 'YouTube', key: 'f', type: 'Featurette' }]), 't1');
  assert.equal(S.trailerKey(null), null);
});

test('providers for one country, ordered, rent+buy merged', () => {
  const arr = [{ iso_3166_1: 'US', flatrate: [{ id: 1, name: 'X' }] }, { iso_3166_1: 'NL', link: 'L',
    flatrate: [{ id: 8, name: 'Netflix', displayPriority: 2 }, { id: 9, name: 'Videoland', displayPriority: 1 }],
    rent: [{ id: 2, name: 'Apple' }], buy: [{ id: 2, name: 'Apple' }, { id: 3, name: 'Google' }] }];
  const p = S.providers(arr, 'nl');
  assert.deepEqual(p.stream.map((x) => x.name), ['Videoland', 'Netflix']);
  assert.deepEqual(p.rentOrBuy.map((x) => x.id), [2, 3]);
  assert.equal(p.link, 'L'); assert.equal(p.isEmpty, false);
  assert.equal(S.providers(arr, 'DE').isEmpty, true);
});

test('ratings: combined and RT-only shapes', () => {
  const c = S.parseRatings({ rt: { criticsScore: 92, audienceScore: 85, criticsRating: 'Certified Fresh' }, imdb: { criticsScore: 7.9 } });
  assert.equal(c.rtCritics, 92); assert.equal(c.imdb, 7.9); assert.equal(c.rotten, false);
  const r = S.parseRatings({ criticsScore: 30, criticsRating: 'Rotten' });
  assert.equal(r.rtCritics, 30); assert.equal(r.rotten, true); assert.equal(r.imdb, null);
  assert.equal(S.parseRatings({}).isEmpty, true);
});

test('genres: distinct backdrops per tile', () => {
  const g = S.distinctBackdrops(S.parseGenres([{ id: 28, name: 'Action', backdrops: ['/a', '/b'] }, { id: 12, name: 'Adventure', backdrops: ['/a', '/c'] }, { id: 0, name: 'bad' }]));
  assert.deepEqual(g.map((x) => x.backdrops[0]), ['/a', '/c']);
});

test('requests: payload, season choice, permissions, status after request, error text', () => {
  assert.deepEqual(S.requestPayload('movie', 5), { mediaType: 'movie', mediaId: 5 });
  assert.deepEqual(S.requestPayload('tv', 5, [3, 1, 3]), { mediaType: 'tv', mediaId: 5, seasons: [1, 3] });
  assert.deepEqual(S.requestPayload('tv', 5, 'all'), { mediaType: 'tv', mediaId: 5, seasons: 'all' });
  const seasons = [{ number: 1, status: 5 }, { number: 2, status: 1 }, { number: 3, status: 7 }];
  assert.equal(S.seasonChoice(true, new Set(), seasons), 'all');
  assert.deepEqual(S.seasonChoice(false, new Set([1, 3]), seasons), [3]);
  assert.equal(S.seasonChoice(false, new Set([1]), seasons), null);
  assert.equal(S.seasonChoice(true, new Set(), [{ number: 1, status: 5 }]), null);
  assert.ok(S.canRequest(2, 'tv')); assert.ok(S.canRequest(32, 'movie'));
  assert.ok(S.canRequest(262144, 'movie')); assert.ok(!S.canRequest(262144, 'tv'));
  assert.ok(S.canRequest(524288 + 4294967296, 'tv'));
  assert.equal(S.statusAfterRequest({ status: 2, media: { status: 1 } }), S.Status.PROCESSING);
  assert.equal(S.statusAfterRequest({ status: 1, media: { status: 2 } }), S.Status.PENDING);
  assert.equal(S.statusAfterRequest({ status: 2, media: { status: 5 } }), S.Status.AVAILABLE);
  assert.equal(S.statusAfterRequest(null), S.Status.PENDING);
  assert.match(S.requestErrorText(400, 'Quota exceeded'), /limit/);
  assert.match(S.requestErrorText(409, null), /already/);
  assert.match(S.requestErrorText(500, null), /500/);
});

test('top10: parse, norm, pick, group', () => {
  const t = S.parseTop10({ country: 'NL', name: 'Netherlands', week: '2026-11-16', films: [{ rank: 2, title: 'B' }, { rank: 1, title: 'A' }], tv: [{ rank: 0, title: 'x' }, { rank: 1, title: 'Wednesday', season: 'Wednesday: Season 2' }] });
  assert.deepEqual(t.films.map((e) => e.rank), [1, 2]); assert.equal(t.tv.length, 1);
  assert.equal(S.parseTop10({ films: [], tv: [] }), null);
  assert.equal(S.norm('The Amélie & Co.!'), 'amelie and co');
  const results = S.parseSearch({ results: [res(1, 'movie', 1, { title: 'Wednesday' }), res(2, 'tv', 1, { name: 'Wednesday Addams' }), res(3, 'tv', 1, { name: 'Wednesday' })] });
  assert.equal(S.pickTop10(results, 'tv', 'Wednesday').tmdbId, 3);
  assert.equal(S.pickTop10(results, 'tv', 'Wednesday Add').tmdbId, 2);
  assert.equal(S.pickTop10(results, 'movie', 'Nope'), null);
  const r3 = results[2];
  const g = S.groupTop10([{ entry: { rank: 6 }, result: r3 }, { entry: { rank: 4 }, result: r3 }, { entry: { rank: 1 }, result: results[1] }, { entry: { rank: 2 }, result: null }]);
  assert.deepEqual(g.map((x) => [x.result.tmdbId, x.ranks]), [[2, [1]], [3, [4, 6]]]);
});

test('watchCountry from browser languages', () => {
  assert.equal(S.watchCountry(['nl-NL', 'en']), 'NL');
  assert.equal(S.watchCountry(['en', 'de-de']), 'DE');
  assert.equal(S.watchCountry(['en']), 'NL');
});

test('buildSeeds: episodes map to their series, movies from played+added+sample', () => {
  const series = new Map([['s1', { Id: 's1', Type: 'Series', Name: 'Show', ProviderIds: { Tmdb: '100' } }]]);
  const seeds = S.buildSeeds({
    played: [{ Type: 'Episode', SeriesId: 's1' }, { Type: 'Movie', Name: 'M', ProviderIds: { tmdb: '5' } }, { Type: 'Episode', SeriesId: 's1' }, { Type: 'Movie', ProviderIds: {} }],
    next: [{ Type: 'Episode', SeriesId: 's1' }],
    added: [{ Type: 'Movie', Name: 'N', ProviderIds: { Tmdb: '6' } }],
    seriesById: series,
  });
  assert.deepEqual(seeds.recent.map((r) => r.type + r.tmdbId), ['tv100', 'movie5']);
  assert.deepEqual(seeds.series.map((r) => r.tmdbId), [100]);
  assert.deepEqual(seeds.movies.map((r) => r.tmdbId), [5, 6]);
});

test('company + isLight', () => {
  assert.equal(S.company({ kind: 'network', id: 213 }).name, 'Netflix');
  assert.equal(S.company({ kind: 'genre', id: 213 }), null);
  assert.ok(S.isLight('#F5F5F7')); assert.ok(!S.isLight('#E50914'));
});

test('my requests: parsing, buckets, downloads', () => {
  const json = { results: [
    { id: 1, status: 1, type: 'movie', createdAt: '2026-11-20T10:00:00Z', requestedBy: { id: 3, displayName: 'Sam' }, media: { tmdbId: 603, status: 2 } },
    { id: 2, status: 2, type: 'tv', seasons: [{ seasonNumber: 2 }, { seasonNumber: 1 }], media: { tmdbId: 1396, status: 3, mediaType: 'tv',
      downloadStatus: [{ title: 'Breaking.Bad.S02E01', size: 1000, sizeLeft: 250, timeLeft: '00:05:00', episode: { seasonNumber: 2, episodeNumber: 1 } }] } },
    { id: 3, status: 5, type: 'movie', media: { tmdbId: 138, status: 5 } },
    { id: 4, status: 2, type: 'movie', media: { tmdbId: 9999, status: 3 } },
    { id: 5, status: 2, type: 'movie', media: { status: 3 } },
  ] };
  const r = S.parseRequests(json);
  assert.equal(r.length, 4); // the one without tmdbId is dropped
  assert.deepEqual(r[1].seasons, [1, 2]);
  assert.equal(r[1].downloads[0].progress, 0.75);
  assert.equal(r[1].downloads[0].episode, 'S2 E1');
  const b = (q, d) => S.requestProgress(q, d, '2026-11-25').bucket;
  assert.equal(b(r[0]), 'pending');
  assert.equal(b(r[1]), 'downloading');
  assert.equal(b(r[2]), 'available');
  assert.equal(b(r[3], { date: '2027-03-01' }), 'coming');
  assert.ok(S.inTab('processing', 'partial'));
  assert.ok(!S.inTab('available', 'pending'));
  assert.equal(S.activeDownloads(r).length, 1);
});

test('issuePayload: Jellyseerr issue body', () => {
  const S = require('../../web/hm-seerr.js');
  assert.deepEqual(S.issuePayload(42, '2', '  geen geluid  ', '3'), { issueType: 2, message: 'geen geluid', mediaId: 42, problemSeason: 3, problemEpisode: 0 });
  assert.equal(S.issuePayload(42, 4, 'x', null).problemSeason, 0);   // movie / all seasons
  assert.deepEqual(S.ISSUE_TYPES.map((x) => x.id), [1, 2, 3, 4]);
});

test('newlyAvailable: available/partial once, partial→available again, available→partial quiet', () => {
  const r = (id, mediaStatus) => ({ id, mediaStatus });
  const A = S.Status.AVAILABLE, P = S.Status.PARTIAL;
  assert.deepEqual(S.newlyAvailable(new Set(), [r(1, 3), r(2, A), r(3, P), r(4, 2)]).map((x) => x.id), [2, 3]);
  assert.deepEqual(S.newlyAvailable(new Set(['2:' + A]), [r(2, A)]), []);
  assert.deepEqual(S.newlyAvailable(new Set(['3:' + P]), [r(3, A)]).map((x) => x.id), [3]);
  assert.deepEqual(S.newlyAvailable(new Set(['5:' + A]), [r(5, P)]), []);
  assert.equal(S.availKey(r(7, A)), '7:' + A);
});

// Same cases as the app's RequestStatusTest
test('requestProgress: what was asked for, not the whole show', () => {
  const today = '2026-12-28';
  const r = (type, status, media, seasons = [], created = '2026-12-28', dl = []) => S.parseRequests({ results: [{ id: 1, type, status, createdAt: created + 'T10:00:00.000Z', updatedAt: created + 'T10:00:00.000Z',
    seasons: seasons.map((n) => ({ seasonNumber: n })), media: { id: 3, tmdbId: 9, status: media, downloadStatus: dl } }] })[0];
  const tv = (map) => S.parseDetails({ id: 9, name: 'X', seasons: Object.keys(map).map((n) => ({ seasonNumber: Number(n), episodeCount: 10 })),
    mediaInfo: { status: 4, seasons: Object.keys(map).map((n) => ({ seasonNumber: Number(n), status: map[n] })) } }, 'tv', 'NL');
  const film = (date, rel = []) => S.parseDetails({ id: 9, title: 'X', releaseDate: date, releases: { results: [{ iso_3166_1: 'US', release_dates: rel }] } }, 'movie', 'NL');
  const of = (q, d, dates, have) => S.requestProgress(q, d, today, dates, have);
  assert.equal(of(r('tv', 5, 4, [2]), tv({ 1: 1, 2: 5, 3: 1 })).bucket, 'available');
  assert.equal(S.askedStatus(r('tv', 2, 4, [2]), tv({ 1: 5, 2: 3 })), S.Status.PROCESSING);
  assert.equal(of(r('tv', 4, 4, [1]), tv({ 1: 5 })).bucket, 'available');
  assert.equal(of(r('tv', 5, 4, [1]), tv({ 1: 7 })).bucket, 'removed');
  assert.match(of(r('tv', 5, 4, [1, 2]), tv({ 1: 5, 2: 7 })).hint, /2$/);
  assert.equal(of(r('tv', 2, 4, [1, 2]), tv({ 1: 5 })).bucket, 'available');
  const dates = { 1: ['2026-12-20', '2026-12-27', '2027-01-03', null] }, q = r('tv', 2, 4, [1], '2026-12-01');
  const up = of(q, tv({ 1: 4 }), dates, { 1: 2 });
  assert.equal(up.bucket, 'uptodate'); assert.match(up.label, /2 (van|of) 4/); assert.match(up.hint, /2027/);
  assert.equal(of(q, tv({ 1: 4 }), dates, { 1: 1 }).bucket, 'partial');
  const q2 = r('tv', 2, 3, [2], '2026-10-01'), d2 = tv({ 1: 5, 2: 3 });
  assert.match(of(q2, d2, { 2: ['2027-02-21'] }, {}).hint, /21 (februari|February) 2027/);
  assert.equal(of(q2, d2, { 2: [null] }, {}).bucket, 'coming');
  assert.equal(of(q2, d2, { 2: ['2026-10-20'] }, {}).bucket, 'notfound');
  assert.equal(of(r('tv', 2, 4, [1, 2], '2026-10-01'), d2, { 2: [null] }, { 1: 10 }).bucket, 'uptodate');
  assert.equal(of(r('movie', 2, 3), film('2020-01-01')).bucket, 'processing');
  assert.equal(of(r('movie', 2, 3, [], '2026-12-20'), film('2020-01-01')).bucket, 'notfound');
  assert.equal(of(r('movie', 2, 3), film('2027-03-01')).bucket, 'coming');
  assert.equal(of(r('movie', 2, 3, [], '2026-12-01'), film('2026-12-01', [{ type: 3, release_date: '2026-12-01T00:00:00.000Z' }])).bucket, 'cinema');
  assert.match(of(r('movie', 2, 3), film('2026-12-01', [{ type: 4, release_date: '2026-12-29T00:00:00.000Z' }])).hint, /morgen|tomorrow/);
  assert.equal(of(r('movie', 2, 3, [], '2026-10-01'), film('2026-09-01', [{ type: 4, release_date: '2026-12-27T00:00:00.000Z' }])).bucket, 'processing');
  const dl = of(r('movie', 2, 3, [], today, [{ size: 1000, sizeLeft: 550, timeLeft: '00:20:10' }]), film('2020-01-01'));
  assert.equal(dl.bucket, 'downloading'); assert.match(dl.label, /45%/); assert.match(dl.hint, /20 min/);
  assert.equal(of(r('tv', 2, 3, [1], today, [{ size: 10, sizeLeft: 5, episode: { seasonNumber: 2, episodeNumber: 1 } }]), tv({ 1: 3, 2: 3 })).bucket, 'processing');
  assert.equal(of(r('movie', 1, 2), null).bucket, 'pending');
  assert.equal(of(r('movie', 3, 1), null).bucket, 'declined');
  assert.deepEqual(S.countEpisodes({ Items: [{ ParentIndexNumber: 1, IndexNumber: 1, IndexNumberEnd: 2 }, { ParentIndexNumber: 1, IndexNumber: 3 }, { ParentIndexNumber: 0 }] }), { 1: 3 });
});
