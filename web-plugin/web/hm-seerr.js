/*
 * Hai Media for Web — shared Jellyseerr logic (port of the app's SeerrModels.kt, SeerrExplore.kt, NetflixTop10.kt and
 * ExploreModel.kt) plus a small cached data layer on top of HaiMedia.seerr(). Used by hm-requests.js and hm-home.js.
 * Pure functions are exported for node tests (web-plugin/dev/test/). GPL-3.0.
 *
 * Seerr paths are given WITHOUT "/api/v1/" (the plugin proxy adds it): "discover/trending?page=1&language=nl".
 */
(function (root) {
  'use strict';

  // ---------------------------------------------------------------------------------------------------------------
  // i18n: HaiMedia.t when present (browser), Dutch otherwise (tests can set root.HaiMedia)
  const tr = (nl, en) => (root.HaiMedia && typeof root.HaiMedia.t === 'function' ? root.HaiMedia.t(nl, en) : nl);
  const lang = () => (root.HaiMedia && root.HaiMedia.lang) || 'nl';

  const TMDB_IMG = 'https://image.tmdb.org/t/p';

  // --- Status -----------------------------------------------------------------------------------------------------
  const Status = { UNKNOWN: 1, PENDING: 2, PROCESSING: 3, PARTIAL: 4, AVAILABLE: 5, BLOCKED: 6, DELETED: 7 };
  const statusOf = (code) => (code >= 1 && code <= 7 ? code : Status.UNKNOWN);
  function statusLabel(s) {
    switch (s) {
      case Status.PENDING: return tr('Aangevraagd', 'Requested');
      case Status.PROCESSING: return tr('Wordt verwerkt', 'Processing');
      case Status.PARTIAL: return tr('Deels beschikbaar', 'Partly available');
      case Status.AVAILABLE: return tr('Beschikbaar', 'Available');
      case Status.BLOCKED: return tr('Geblokkeerd', 'Blocked');
      default: return null;
    }
  }
  /** Can (something of) this title still be requested? */
  const titleRequestable = (s) => s === Status.UNKNOWN || s === Status.DELETED || s === Status.PARTIAL;
  const seasonRequestable = (s) => s === Status.UNKNOWN || s === Status.DELETED;

  // --- Images -----------------------------------------------------------------------------------------------------
  const img = (path, size) => (path && String(path).trim() ? `${TMDB_IMG}/${size}${path}` : null);
  const poster = (p, size = 'w342') => img(p, size);
  const backdrop = (p, size = 'w780') => img(p, size);
  const profile = (p) => img(p, 'w185');
  const logo = (p, size = 'w92') => img(p, size);
  /** Logo white on transparent (TMDB duotone filter) so it reads on the dark background. */
  const whiteLogo = (p, size = 'w300') => (p && String(p).trim() ? `${TMDB_IMG}/${size}_filter(duotone,ffffff,bababa)${p}` : null);
  const youtubeUrl = (key) => `https://www.youtube.com/watch?v=${key}`;
  const youtubeThumb = (key) => `https://img.youtube.com/vi/${key}/hqdefault.jpg`;
  const youtubeEmbed = (key) => `https://www.youtube-nocookie.com/embed/${encodeURIComponent(key)}?autoplay=1&rel=0&modestbranding=1`;

  // --- Encoding ---------------------------------------------------------------------------------------------------
  /** Strict RFC 3986 encoding: Seerr rejects (400) anything but unreserved chars unencoded, and '+' for a space. */
  function encodeQuery(q) {
    const bytes = new TextEncoder().encode(String(q));
    let out = '';
    for (const c of bytes) {
      const ch = String.fromCharCode(c);
      if (/[A-Za-z0-9\-._~]/.test(ch)) out += ch;
      else out += '%' + c.toString(16).toUpperCase().padStart(2, '0');
    }
    return out;
  }

  // --- Parsing ----------------------------------------------------------------------------------------------------
  const str = (o, k) => (o && o[k] != null && String(o[k]).trim() !== '' ? String(o[k]) : null);

  /** One search/discover result; null for persons or unknown kinds. */
  function parseResult(o, forceType) {
    if (!o) return null;
    const type = forceType || o.mediaType;
    if (type !== 'movie' && type !== 'tv') return null;
    const id = Number(o.id);
    if (!(id > 0)) return null;
    const title = type === 'movie' ? str(o, 'title') || str(o, 'originalTitle') : str(o, 'name') || str(o, 'originalName');
    if (!title) return null;
    const date = type === 'movie' ? str(o, 'releaseDate') : str(o, 'firstAirDate');
    const info = o.mediaInfo || null;
    const year = date && /^\d{4}/.test(date) ? date.slice(0, 4) : null;
    const rating = Number(o.voteAverage) > 0 ? Number(o.voteAverage) : null;
    return {
      tmdbId: id, type, title, year, date,
      overview: str(o, 'overview'),
      posterPath: str(o, 'posterPath'), backdropPath: str(o, 'backdropPath'),
      rating, status: statusOf(info && Number(info.status)),
      jellyfinId: info ? str(info, 'jellyfinMediaId') : null,
      key: `${type}-${id}`,
    };
  }

  function distinctBy(list, f) {
    const seen = new Set(); const out = [];
    for (const x of list) { const k = f(x); if (!seen.has(k)) { seen.add(k); out.push(x); } }
    return out;
  }

  function parseSearch(json) {
    const arr = (json && json.results) || [];
    return arr.map((o) => parseResult(o)).filter(Boolean);
  }
  const parseDiscover = (json) => distinctBy(parseSearch(json), (r) => r.key);
  const parsePage = (json) => ({ results: parseDiscover(json), page: Number(json.page) || 1, totalPages: Number(json.totalPages) || 1 });

  /** "0763b3ac…" (with or without dashes) → Jellyfin id without dashes; null when invalid. */
  function jellyfinId(id) {
    const hex = id ? String(id).trim().replace(/-/g, '').toLowerCase() : '';
    return /^[0-9a-f]{32}$/.test(hex) ? hex : null;
  }
  /** Jellyfin id only for available titles (then the card links to the Jellyfin detail page). */
  const playableId = (r) => (r && r.status === Status.AVAILABLE ? jellyfinId(r.jellyfinId) : null);

  /** Seasons with status: highest of `mediaInfo.seasons` and running requests (declined/failed don't count). */
  function parseSeasons(tv) {
    const info = tv.mediaInfo || {};
    const known = new Map();
    for (const s of info.seasons || []) known.set(Number(s.seasonNumber), statusOf(Number(s.status)));
    for (const r of info.requests || []) {
      if (r.status === 3 || r.status === 4) continue;
      for (const s of r.seasons || []) {
        const n = Number(s.seasonNumber);
        const cur = known.get(n) || Status.UNKNOWN;
        if (cur === Status.UNKNOWN || cur === Status.DELETED) known.set(n, Status.PENDING);
      }
    }
    return (tv.seasons || [])
      .map((s) => ({ number: Number(s.seasonNumber), s }))
      .filter((x) => x.number > 0)
      .sort((a, b) => a.number - b.number)
      .map(({ number, s }) => {
        const status = known.get(number) || Status.UNKNOWN;
        return { number, name: str(s, 'name'), episodes: Number(s.episodeCount) || 0, status, airDate: str(s, 'airDate'), posterPath: str(s, 'posterPath'), requestable: seasonRequestable(status) };
      });
  }

  /** Trailer: first type Trailer on YouTube, else a Teaser. */
  function trailerKey(videos) {
    if (!Array.isArray(videos)) return null;
    const yt = videos.filter((v) => v && String(v.site || '').toLowerCase() === 'youtube' && str(v, 'key'));
    const pick = yt.find((v) => v.type === 'Trailer') || yt.find((v) => v.type === 'Teaser');
    return pick ? pick.key : null;
  }

  /** Providers for one country from `watchProviders` (list per country), TMDB display order. */
  function providers(arr, country = 'NL') {
    const c = Array.isArray(arr) ? arr.find((x) => String(x.iso_3166_1 || '').toUpperCase() === String(country).toUpperCase()) : null;
    const empty = { stream: [], rent: [], buy: [], link: null, rentOrBuy: [], isEmpty: true };
    if (!c) return empty;
    const list = (name) => distinctBy((c[name] || []).slice()
      .sort((a, b) => (a.displayPriority ?? 999) - (b.displayPriority ?? 999))
      .filter((p) => str(p, 'name'))
      .map((p) => ({ id: Number(p.id), name: p.name, logoPath: str(p, 'logoPath') })), (p) => p.id);
    const stream = list('flatrate'); const rent = list('rent'); const buy = list('buy');
    const rentOrBuy = distinctBy(rent.concat(buy), (p) => p.id);
    return { stream, rent, buy, link: str(c, 'link'), rentOrBuy, isEmpty: !stream.length && !rent.length && !buy.length };
  }

  function parseCast(credits, max = 20) {
    const a = (credits && credits.cast) || [];
    return a.slice().sort((x, y) => (x.order ?? 999) - (y.order ?? 999))
      .filter((c) => str(c, 'name'))
      .map((c) => ({ id: Number(c.id), name: c.name, character: str(c, 'character'), profilePath: str(c, 'profilePath') }))
      .slice(0, max);
  }

  /** `/movie/{id}/ratingscombined` ({rt, imdb}) or `/tv/{id}/ratings` (RT only). */
  function parseRatings(o) {
    if (!o || typeof o !== 'object') return { isEmpty: true };
    const rt = ('rt' in o || 'imdb' in o) ? o.rt : o;
    const imdb = o.imdb;
    const score = (x, n) => (x && x[n] != null && Number(x[n]) >= 0 ? Number(x[n]) : null);
    const r = {
      rtCritics: score(rt, 'criticsScore'), rtAudience: score(rt, 'audienceScore'),
      rtCriticsRating: rt ? str(rt, 'criticsRating') : null,
      imdb: imdb && imdb.criticsScore != null && Number(imdb.criticsScore) > 0 ? Number(imdb.criticsScore) : null,
    };
    r.isEmpty = r.rtCritics == null && r.rtAudience == null && r.imdb == null;
    r.rotten = String(r.rtCriticsRating || '').toLowerCase() === 'rotten';
    return r;
  }

  /** Details for the title page (GET movie/{id} or tv/{id}). [country] for "where to watch". */
  function parseDetails(o, type, country = 'NL') {
    const result = parseResult(o, type);
    if (!result) throw new Error(tr('Onbekende titel', 'Unknown title'));
    const genres = (o.genres || []).map((g) => g && g.name).filter(Boolean);
    const d = {
      result, genres, tagline: str(o, 'tagline'),
      genreIds: (o.genres || []).map((g) => Number(g && g.id)).filter((x) => x > 0),
      keywordIds: (o.keywords || []).map((k) => Number(k && k.id)).filter((x) => x > 0),
      cast: parseCast(o.credits),
      trailerKey: trailerKey(o.relatedVideos),
      providers: providers(o.watchProviders, country),
      seasons: [], runtimeMin: null, date: null, lastAirDate: null, collectionId: null, collectionName: null, networks: [],
    };
    if (type === 'movie') {
      const col = o.collection;
      d.runtimeMin = Number(o.runtime) > 0 ? Number(o.runtime) : null;
      d.date = str(o, 'releaseDate');
      d.homeDate = homeDate(o);
      d.collectionId = col && Number(col.id) > 0 ? Number(col.id) : null;
      d.collectionName = col ? str(col, 'name') : null;
    } else {
      d.seasons = parseSeasons(o);
      d.mediaSeasons = {};
      ((o.mediaInfo && o.mediaInfo.seasons) || []).forEach((x) => { d.mediaSeasons[Number(x.seasonNumber)] = Number(x.status) || 0; });
      d.date = str(o, 'firstAirDate');
      d.lastAirDate = str(o, 'lastAirDate');
      d.runtimeMin = Array.isArray(o.episodeRunTime) && Number(o.episodeRunTime[0]) > 0 ? Number(o.episodeRunTime[0]) : null;
      d.networks = (o.networks || []).map((n) => n && n.name).filter(Boolean);
    }
    return d;
  }

  /** `discover/genreslider/{movie|tv}` (with backdrops) or `genres/{movie|tv}` (names only). */
  function parseGenres(arr) {
    return (Array.isArray(arr) ? arr : []).map((g) => {
      const id = Number(g && g.id); const name = str(g, 'name');
      if (!(id > 0) || !name) return null;
      return { id, name, backdrops: (g.backdrops || []).filter((b) => b && String(b).trim()) };
    }).filter(Boolean);
  }

  /** Every genre tile its own backdrop: the first one not yet used by an earlier tile. */
  function distinctBackdrops(genres) {
    const used = new Set();
    return genres.map((g) => {
      const pick = g.backdrops.find((b) => !used.has(b)) || g.backdrops[0] || null;
      if (pick) used.add(pick);
      return Object.assign({}, g, { backdrops: (pick ? [pick] : []).concat(g.backdrops.filter((b) => b !== pick)) });
    });
  }

  /** `collection/{id}`; [today] "yyyy-mm-dd". */
  function parseCollection(o, today) {
    const parts = (o.parts || []).map((p) => {
      const r = parseResult(p, p.mediaType || 'movie');
      return r ? { r, date: str(p, 'releaseDate') } : null;
    }).filter(Boolean).sort((a, b) => (a.date || '9999').localeCompare(b.date || '9999'));
    const released = parts.filter((x) => x.date && x.date <= today).map((x) => x.r);
    const have = released.filter((r) => r.status === Status.AVAILABLE).length;
    const total = released.length;
    return {
      id: Number(o.id), name: str(o, 'name') || '', posterPath: str(o, 'posterPath'), backdropPath: str(o, 'backdropPath'),
      parts: parts.map((x) => x.r), released, have, total, incomplete: have >= 1 && have < total,
      progressLabel: tr(`${have} van ${total}`, `${have} of ${total}`),
    };
  }

  const collectionId = (movie) => (movie && movie.collection && Number(movie.collection.id) > 0 ? Number(movie.collection.id) : null);

  // --- Explore rules ----------------------------------------------------------------------------------------------
  /** For the rows: what's already on the server (available) and duplicates out; [exclude] = keys already shown. */
  const hideAvailableAll = (list, exclude) => hideAvailable(list, exclude);
  function hideAvailable(list, exclude) {
    const ex = exclude || new Set();
    return distinctBy(list.filter((r) => r.status !== Status.AVAILABLE && !ex.has(r.key)), (r) => r.key);
  }

  /** Seeds for "Because you watched": the first [n] distinct titles from history. */
  const pickSeeds = (recent, n = 2) => distinctBy(recent, (s) => `${s.type}-${s.tmdbId}`).slice(0, n);

  /** Seasons that are "new": requestable, with episodes, already aired (empty date = unknown = counts). */
  const openSeasons = (seasons, today) => seasons
    .filter((s) => seasonRequestable(s.status) && s.episodes > 0 && (!s.airDate || s.airDate <= today)).map((s) => s.number);

  function newSeasonsLabel(open) {
    if (open.length === 1) return tr(`NIEUW S${open[0]}`, `NEW S${open[0]}`);
    return ('+' + open.length + ' ' + (open.length === 1 ? tr('seizoen', 'season') : tr('seizoenen', 'seasons'))).toUpperCase();
  }

  /** "New seasons": only shows with open seasons AND at least one season that's there or on its way. Newest first. */
  function newSeasons(details, today) {
    return details.map((d) => {
      if (d.result.type !== 'tv') return null;
      if (!d.seasons.some((s) => !seasonRequestable(s.status))) return null;
      const open = openSeasons(d.seasons, today);
      return open.length ? { result: d.result, open, lastAir: d.lastAirDate, label: newSeasonsLabel(open) } : null;
    }).filter(Boolean).sort((a, b) => (b.lastAir || '').localeCompare(a.lastAir || ''));
  }

  /** Collections the server has some but not all of, most complete first. */
  function incompleteCollections(cols) {
    return distinctBy(cols.filter((c) => c.incomplete), (c) => c.id)
      .sort((a, b) => (b.have / b.total) - (a.have / a.total) || a.name.localeCompare(b.name));
  }

  /** Genres that define a title: an animated show only belongs with animation, a docu with docus. */
  const DEFINING_GENRES = new Set([16, 99, 10762, 10763, 10764, 10767, 10766]);
  /** Source for "Because you watched": defining genres first (max 2, AND) + max 10 keywords (OR). */
  function similarSource(type, tmdbId, genreIds, keywordIds) {
    const defining = genreIds.filter((g) => DEFINING_GENRES.has(g));
    const genres = Array.from(new Set(defining.concat(genreIds.filter((g) => !DEFINING_GENRES.has(g))))).slice(0, 2);
    return { kind: 'sim', type, id: tmdbId, genres, keywords: Array.from(new Set(keywordIds)).slice(0, 10) };
  }

  // --- Sort + sources (port of BrowseSort/BrowseSource) -----------------------------------------------------------
  const SORTS = ['POPULAR', 'POPULAR_NOW', 'NEW', 'SOON', 'TOP_RATED'];
  function sortLabel(s) {
    switch (s) {
      case 'POPULAR_NOW': return tr('Nu populair', 'Popular now');
      case 'NEW': return tr('Nieuw', 'New');
      case 'SOON': return tr('Binnenkort', 'Coming soon');
      case 'TOP_RATED': return tr('Best beoordeeld', 'Top rated');
      default: return tr('Populair', 'Popular');
    }
  }
  function isoDate(d) { const z = (n) => String(n).padStart(2, '0'); return `${d.getFullYear()}-${z(d.getMonth() + 1)}-${z(d.getDate())}`; }
  function addDays(iso, days) { const [y, m, d] = iso.split('-').map(Number); return isoDate(new Date(y, m - 1, d + days)); }
  function addYears(iso, years) { const [y, m, d] = iso.split('-').map(Number); const dt = new Date(y + years, m - 1, d); if (dt.getMonth() !== m - 1) dt.setDate(0); return isoDate(dt); }
  const todayIso = () => isoDate(new Date());

  /** Query parameters for discover/movies or discover/tv on [today]. */
  function sortParams(sort, movie, today) {
    const date = movie ? 'primary_release_date' : 'first_air_date';
    const gte = movie ? 'primaryReleaseDateGte' : 'firstAirDateGte';
    const lte = movie ? 'primaryReleaseDateLte' : 'firstAirDateLte';
    switch (sort) {
      case 'POPULAR_NOW': return `sortBy=popularity.desc&${gte}=${addYears(today, -1)}&${lte}=${today}`;
      case 'NEW': return `sortBy=${date}.desc&${lte}=${today}`;
      case 'SOON': return `sortBy=${date}.asc&${gte}=${addDays(today, 1)}`;
      case 'TOP_RATED': return 'sortBy=vote_average.desc&voteCountGte=250';
      default: return 'sortBy=popularity.desc';
    }
  }

  const DISCOVER = {
    TRENDING: { path: 'discover/trending', nl: 'Trending', en: 'Trending', knl: 'DEZE WEEK', ken: 'THIS WEEK' },
    MOVIES: { path: 'discover/movies', nl: 'Populaire films', en: 'Popular movies', knl: 'POPULAIR', ken: 'POPULAR' },
    TV: { path: 'discover/tv', nl: 'Populaire series', en: 'Popular shows', knl: 'POPULAIR', ken: 'POPULAR' },
    UPCOMING: { path: 'discover/movies/upcoming', nl: 'Binnenkort in de bioscoop', en: 'Upcoming movies', knl: 'BINNENKORT', ken: 'COMING SOON' },
    UPCOMING_TV: { path: 'discover/tv/upcoming', nl: 'Nieuwe series op komst', en: 'Upcoming shows', knl: 'BINNENKORT', ken: 'COMING SOON' },
  };

  const kindPath = (type) => (type === 'movie' ? 'movies' : 'tv');

  /**
   * Seerr path for page [page] of source [src] (no "/api/v1/").
   * NOTE: on Jellyseerr, `language` on the filterable discover/movies and discover/tv endpoints is an ORIGINAL-language
   * filter (language=nl -> only Dutch titles; HBO + nl -> nothing), so it's left out there. Trending, upcoming,
   * recommendations and details only use it to localise titles.
   */
  function sourcePath(src, page, lng, today) {
    const l = lng || lang(); const d = today || todayIso();
    switch (src.kind) {
      case 'list': return src.name === 'MOVIES' || src.name === 'TV' ? `${DISCOVER[src.name].path}?page=${page}` : `${DISCOVER[src.name].path}?page=${page}&language=${l}`;
      case 'trending': return `discover/trending?page=${page}&language=${l}`;
      case 'genre': return `discover/${kindPath(src.type)}?page=${page}&genre=${src.id}&${sortParams(src.sort || 'POPULAR', src.type === 'movie', d)}`;
      case 'studio': return `discover/movies?page=${page}&studio=${src.id}&${sortParams(src.sort || 'POPULAR', true, d)}`;
      case 'network': return `discover/tv?page=${page}&network=${src.id}&${sortParams(src.sort || 'POPULAR', false, d)}`;
      case 'rec': return `${src.type}/${src.id}/recommendations?page=${page}&language=${l}`;
      case 'sim': {
        let q = `discover/${kindPath(src.type)}?page=${page}&sortBy=popularity.desc`;
        if (src.genres.length) q += '&genre=' + src.genres.join('%2C');
        if (src.keywords.length) q += '&keywords=' + src.keywords.join('%7C');
        return q;
      }
      case 'collection': return `collection/${src.id}?language=${l}`;
      default: throw new Error('unknown source ' + src.kind);
    }
  }
  const sourcePaged = (src) => src.kind !== 'collection';
  const sourceSortable = (src) => src.kind === 'genre' || src.kind === 'studio' || src.kind === 'network';
  function sourceKeep(src, r) {
    if (src.kind === 'trending') return !src.type || r.type === src.type;
    if (src.kind === 'sim') return r.tmdbId !== src.id;
    return true;
  }

  function encodeSource(s) {
    switch (s.kind) {
      case 'list': return `list:${s.name}`;
      case 'trending': return `trending:${s.type || 'all'}`;
      case 'genre': return `genre:${s.type}:${s.id}:${s.sort || 'POPULAR'}`;
      case 'studio': return `studio:${s.id}:${s.sort || 'POPULAR'}`;
      case 'network': return `network:${s.id}:${s.sort || 'POPULAR'}${s.top10 ? ':top10' : ''}`;
      case 'rec': return `rec:${s.type}:${s.id}`;
      case 'sim': return `sim:${s.type}:${s.id}:${s.genres.join('.')}:${s.keywords.join('.')}`;
      case 'collection': return `collection:${s.id}`;
      default: return '';
    }
  }
  function decodeSource(str0) {
    const p = String(str0 || '').split(':');
    const type = (t) => (t === 'movie' || t === 'tv' ? t : null);
    const sort = (i) => (SORTS.includes(p[i]) ? p[i] : 'POPULAR');
    const ints = (i) => (p[i] || '').split('.').map(Number).filter((n) => Number.isInteger(n) && n > 0);
    const int = (i) => { const n = Number(p[i]); if (!Number.isInteger(n) || n <= 0) throw new Error('bad'); return n; };
    try {
      switch (p[0]) {
        case 'list': if (!DISCOVER[p[1]]) return null; return { kind: 'list', name: p[1] };
        case 'trending': return { kind: 'trending', type: type(p[1]) };
        case 'genre': if (!type(p[1])) return null; return { kind: 'genre', type: p[1], id: int(2), sort: sort(3) };
        case 'studio': return { kind: 'studio', id: int(1), sort: sort(2) };
        case 'network': return { kind: 'network', id: int(1), sort: sort(2), top10: p[3] === 'top10' };
        case 'rec': if (!type(p[1])) return null; return { kind: 'rec', type: p[1], id: int(2) };
        case 'sim': if (!type(p[1])) return null; return { kind: 'sim', type: p[1], id: int(2), genres: ints(3), keywords: ints(4) };
        case 'collection': return { kind: 'collection', id: int(1) };
        default: return null;
      }
    } catch (e) { return null; }
  }

  // --- Studios and networks (TMDB ids, checked 2026-11-25; colours = SeerrCompany in the app) ----------------------
  const studios = [
    { id: 41077, name: 'A24', logoPath: '/1ZXsGaFPgrgS6ZZGS37AqD5uU12.png', network: false },
    { id: 10342, name: 'Studio Ghibli', logoPath: '/uFuxPEZRUcBTEiYIxjHJq62Vr77.png', network: false },
    { id: 3, name: 'Pixar', logoPath: '/1TjvGVDMYsj6JBxOAkUHpPEwLf7.png', network: false },
    { id: 420, name: 'Marvel Studios', logoPath: '/mIkZDuulwMPzESbzF9lg3rD8CcO.png', network: false },
    { id: 2, name: 'Walt Disney Pictures', logoPath: '/wdrCwmRnLFJhEoH8GSfymY85KHT.png', network: false },
    { id: 521, name: 'DreamWorks Animation', logoPath: '/3BPX5VGBov8SDqTV7wC1L1xShAS.png', network: false },
  ];
  const NETFLIX = 213;
  const networks = [
    { id: 213, name: 'Netflix', logoPath: '/wwemzKWzjKYJFfCeiB57q3r4Bcm.png', network: true, accent: '#E50914', backdrop: '#141414' },
    { id: 49, name: 'HBO', logoPath: '/tuomPhY2UtuPTqqFnKMVHvSb724.png', network: true, accent: '#8A5CF6', backdrop: '#0D0820' },
    { id: 2552, name: 'Apple TV+', logoPath: '/bngHRFi794mnMq34gfVcm9nDxN1.png', network: true, accent: '#F5F5F7', backdrop: '#000000' },
    { id: 2739, name: 'Disney+', logoPath: '/1edZOYAfoyZyZ3rklNSiUpXX30Q.png', network: true, accent: '#1F80E0', backdrop: '#0A1446' },
    { id: 1024, name: 'Prime Video', logoPath: '/w7HfLNm9CWwRmAMU58udl2L7We7.png', network: true, accent: '#1A98FF', backdrop: '#0F171E' },
    { id: 1112, name: 'Crunchyroll', logoPath: '/qqyXcZlJQKlRmAD1TCKV7mGLQlt.png', network: true, accent: '#F47521', backdrop: '#1C0F06' },
    { id: 4, name: 'BBC One', logoPath: '/uJjcCg3O4DMEjM0xtno9OWFciRP.png', network: true, accent: '#FFFFFF', backdrop: '#161616' },
  ];
  function company(src) {
    if (!src) return null;
    if (src.kind === 'network') return networks.find((n) => n.id === src.id) || null;
    if (src.kind === 'studio') return studios.find((s) => s.id === src.id) || null;
    return null;
  }
  /** Is this hex colour light (→ black text on it)? */
  function isLight(hex) {
    const h = String(hex || '').replace('#', '');
    if (h.length !== 6) return false;
    const [r, g, b] = [0, 2, 4].map((i) => parseInt(h.slice(i, i + 2), 16) / 255);
    return 0.2126 * r + 0.7152 * g + 0.0722 * b > 0.6;
  }

  // --- Requests ---------------------------------------------------------------------------------------------------
  /** Body for POST request. seasons: 'all' or [numbers]. */
  function requestPayload(type, tmdbId, seasons = 'all') {
    const o = { mediaType: type, mediaId: tmdbId };
    if (type === 'tv') o.seasons = seasons === 'all' ? 'all' : Array.from(new Set(seasons)).sort((a, b) => a - b);
    return o;
  }
  /** Season picker → what's sent; null = nothing to request. */
  function seasonChoice(all, selected, seasons) {
    const open = new Set(seasons.filter((s) => seasonRequestable(s.status)).map((s) => s.number));
    if (!open.size) return null;
    if (all) return 'all';
    const pick = Array.from(selected).filter((n) => open.has(n)).sort((a, b) => a - b);
    return pick.length ? pick : null;
  }
  // Jellyseerr permission bits
  const ADMIN = 2, REQUEST = 32, REQUEST_MOVIE = 262144, REQUEST_TV = 524288;
  function canRequest(permissions, type) {
    const p = Number(permissions) || 0;
    // bit ops on numbers > 2^31 are unsafe in JS; use Math
    const has = (bit) => Math.floor(p / bit) % 2 === 1;
    if (has(ADMIN) || has(REQUEST)) return true;
    return has(type === 'movie' ? REQUEST_MOVIE : REQUEST_TV);
  }
  /** Status after a successful request (POST response): approved = processing, else requested. */
  function statusAfterRequest(resp) {
    if (!resp || typeof resp !== 'object') return Status.PENDING;
    const media = statusOf(resp.media && Number(resp.media.status));
    if (media > Status.PENDING && media !== Status.DELETED && media !== Status.BLOCKED) return media;
    return resp.status === 2 ? Status.PROCESSING : Status.PENDING;
  }
  function requestErrorText(status, serverMessage) {
    const m = String(serverMessage || '').toLowerCase();
    if (status === 401) return tr('Koppeling met Jellyseerr verlopen.', 'Jellyseerr link expired.');
    if (m.includes('quota')) return tr('Je aanvraaglimiet is bereikt. Probeer het later opnieuw.', "You've reached your request limit. Try again later.");
    if (m.includes('blacklist') || m.includes('blocklist')) return tr('Deze titel staat op de blokkeerlijst van Jellyseerr.', "This title is on Jellyseerr's blocklist.");
    if (status === 409 || m.includes('already') || m.includes('exists')) return tr('Deze titel is al aangevraagd.', 'This title has already been requested.');
    if (status === 202 || m.includes('no seasons')) return tr('Er zijn geen seizoenen meer om aan te vragen.', 'There are no seasons left to request.');
    if (status === 403) return serverMessage ? String(serverMessage) : tr('Je account mag dit niet aanvragen in Jellyseerr.', "Your account isn't allowed to request this in Jellyseerr.");
    if (status >= 500) return tr(`Jellyseerr gaf een fout (${status}). Probeer het later opnieuw.`, `Jellyseerr returned an error (${status}). Try again later.`);
    return serverMessage ? String(serverMessage) : tr(`Aanvragen mislukt (HTTP ${status})`, `Request failed (HTTP ${status})`);
  }

  // --- Netflix Top 10 (port of NetflixTop10.kt) -------------------------------------------------------------------
  const TOP10_URL = 'https://haimedia.nl/api/netflix-top10.php';
  function parseTop10(o) {
    if (!o || typeof o !== 'object') return null;
    const list = (k) => (o[k] || []).map((e) => ({
      rank: Number(e.rank) || 0, title: String(e.title || ''),
      season: e.season && e.season !== 'null' && String(e.season).trim() ? String(e.season) : null, weeks: Number(e.weeks) || 0,
    })).filter((e) => e.rank > 0 && e.title.trim()).sort((a, b) => a.rank - b.rank);
    const t = { country: o.country || '', name: o.name || '', week: o.week || '', films: list('films'), tv: list('tv') };
    return t.films.length || t.tv.length ? t : null;
  }
  /** Comparable title: lower case, no accents, punctuation or leading "the". */
  function norm(s) {
    let n = String(s).normalize('NFD').replace(/\p{M}+/gu, '').toLowerCase()
      .replace(/&/g, 'and').replace(/[^a-z0-9 ]/g, ' ').replace(/\s+/g, ' ').trim();
    if (n.startsWith('the ')) n = n.slice(4);
    return n;
  }
  /** Right Seerr title for a Netflix title: same kind, exact name preferred, then starts-with/contains. */
  function pickTop10(results, type, title) {
    const want = norm(title);
    const same = results.filter((r) => r.type === type);
    return same.find((r) => norm(r.title) === want)
      || same.find((r) => { const n = norm(r.title); return n.startsWith(want) || want.startsWith(n) || n.includes(want); })
      || null;
  }
  /** Group a top-10 list by Seerr title: every rank a title holds (["#4", "#6"]). [matched]: [{entry, result}]. */
  function groupTop10(matched) {
    const by = new Map();
    for (const { entry, result } of matched) {
      if (!result) continue;
      const g = by.get(result.key);
      if (g) g.ranks.push(entry.rank); else by.set(result.key, { result, ranks: [entry.rank] });
    }
    return Array.from(by.values()).map((g) => Object.assign(g, { ranks: g.ranks.sort((a, b) => a - b) })).sort((a, b) => a.ranks[0] - b.ranks[0]);
  }

  // --- Country ----------------------------------------------------------------------------------------------------
  /** Country for "where to watch": region of the browser language ("nl-NL" → NL), else NL. */
  function watchCountry(languages) {
    const langs = languages || (root.navigator ? (root.navigator.languages || [root.navigator.language]) : []);
    for (const l of langs || []) {
      const m = /^[a-z]{2,3}[-_]([A-Za-z]{2})\b/.exec(String(l || ''));
      if (m) return m[1].toUpperCase();
    }
    return 'NL';
  }
  function countryName(code) {
    try { return new Intl.DisplayNames([lang()], { type: 'region' }).of(code) || code; } catch (e) { return code; }
  }

  // --- Jellyfin seeds (port of LibraryRepository.exploreSeeds) -----------------------------------------------------
  const tmdbOf = (item) => {
    const p = (item && item.ProviderIds) || {};
    const k = Object.keys(p).find((x) => x.toLowerCase() === 'tmdb');
    const n = k ? Number(p[k]) : NaN;
    return n > 0 ? n : null;
  };
  /** Pure part: turns Jellyfin item lists into seeds. seriesById: Map(seriesId → Series item). */
  function buildSeeds({ played = [], resumable = [], next = [], added = [], sample = [], seriesById = new Map() }) {
    const ref = (it) => {
      if (!it) return null;
      if (it.Type === 'Movie') { const t = tmdbOf(it); return t ? { title: it.Name || '', type: 'movie', tmdbId: t } : null; }
      if (it.Type === 'Series') { const t = tmdbOf(it); return t ? { title: it.Name || '', type: 'tv', tmdbId: t } : null; }
      if (it.Type === 'Episode') return it.SeriesId ? ref(seriesById.get(it.SeriesId)) : null;
      return null;
    };
    const key = (r) => `${r.type}-${r.tmdbId}`;
    const recent = distinctBy(played.map(ref).filter(Boolean), key);
    const series = distinctBy(played.concat(resumable, next).map(ref).filter((r) => r && r.type === 'tv'), key);
    const movies = distinctBy(played.concat(added, sample).map(ref).filter((r) => r && r.type === 'movie'), key);
    return { recent, series, movies };
  }

  // ---------------------------------------------------------------------------------------------------------------
  // Data layer (browser only): cached Seerr GETs via HaiMedia.seerr + Jellyfin seeds via HaiMedia.api
  const cache = new Map();
  const TTL = 30 * 60 * 1000;
  function cachedGet(path, ttl = TTL) {
    const hit = cache.get(path);
    if (hit && Date.now() - hit.at < ttl) return hit.p;
    const p = root.HaiMedia.seerr(path);
    cache.set(path, { at: Date.now(), p });
    p.catch(() => cache.delete(path));
    return p;
  }
  function clearCache() { cache.clear(); seedsPromise = null; }

  /** Limit parallel requests (the app uses a semaphore of 5). */
  function gate(n) {
    let active = 0; const q = [];
    const next = () => { if (active >= n || !q.length) return; active++; const { f, res, rej } = q.shift(); f().then(res, rej).finally(() => { active--; next(); }); };
    return (f) => new Promise((res, rej) => { q.push({ f, res, rej }); next(); });
  }


  // ---------- my requests + downloads (Jellyseerr /request list) ----------
  /** Request status codes (Jellyseerr): 1 pending approval, 2 approved, 3 declined, 4 failed, 5 completed. */
  const ReqStatus = { PENDING: 1, APPROVED: 2, DECLINED: 3, FAILED: 4, COMPLETED: 5 };
  /** One download from Sonarr/Radarr as Jellyseerr reports it in media.downloadStatus. */
  function parseDownload(d) {
    if (!d) return null;
    const size = Number(d.size) || 0, left = Number(d.sizeLeft) || 0;
    const ep = d.episode && (d.episode.seasonNumber != null) ? `S${d.episode.seasonNumber} E${d.episode.episodeNumber}` : null;
    return {
      title: str(d, 'title') || '',
      episode: ep,
      progress: size > 0 ? Math.max(0, Math.min(1, (size - left) / size)) : 0,
      timeLeft: str(d, 'timeLeft'),
      season: d.episode && d.episode.seasonNumber != null ? Number(d.episode.seasonNumber) : null,
      size, left,
      eta: str(d, 'estimatedCompletionTime'),
      status: str(d, 'status') || 'downloading',
    };
  }
  function parseRequests(json) {
    const arr = (json && json.results) || [];
    return arr.map((r) => {
      const m = r.media || {};
      const type = r.type === 'tv' || m.mediaType === 'tv' ? 'tv' : 'movie';
      const downloads = [].concat(m.downloadStatus || [], m.downloadStatus4k || []).map(parseDownload).filter(Boolean);
      return {
        id: Number(r.id) || 0,
        type,
        tmdbId: Number(m.tmdbId) || 0,
        status: Number(r.status) || ReqStatus.PENDING,
        mediaStatus: statusOf(Number(m.status) || 0),
        is4k: !!r.is4k,
        createdAt: str(r, 'createdAt'),
        requestedBy: (r.requestedBy && (r.requestedBy.displayName || r.requestedBy.jellyfinUsername || r.requestedBy.username)) || null,
        requestedById: r.requestedBy ? Number(r.requestedBy.id) || null : null,
        updatedAt: str(r, 'updatedAt'),
        modifiedBy: (r.modifiedBy && (r.modifiedBy.displayName || r.modifiedBy.jellyfinUsername || r.modifiedBy.username)) || null,
        seasons: (r.seasons || []).map((x) => Number(x.seasonNumber)).filter((n) => n > 0).sort((a, b) => a - b),
        jellyfinId: str(m, 'jellyfinMediaId'),
        mediaId: Number(m.id) || 0,   // Jellyseerr's own media record (for reporting an issue)
        downloads,
      };
    }).filter((r) => r.tmdbId > 0);
  }
  // --- How is this request doing? (same rules as the app's RequestStatus) ---
  // Jellyseerr reports the status of the whole title: a show you only asked season 2 of stays "partially available",
  // and "processing" can mean anything. This works out the state of what was asked for.
  const SEARCH_DAYS = 3, CINEMA_DAYS = 100;
  const plusDays = (iso, n) => new Date(Date.parse(iso + 'T00:00:00Z') + n * 864e5).toISOString().slice(0, 10);
  const isoDay = (v) => (/^\d{4}-\d{2}-\d{2}/.test(String(v || '')) ? String(v).slice(0, 10) : null);
  /** First day a movie can be watched at home (digital 4, disc 5, tv 6), in any country: Radarr searches worldwide. */
  function homeDate(o) {
    const all = [];
    ((o.releases && o.releases.results) || []).forEach((c) => (c.release_dates || []).forEach((x) => { if (x.type >= 4 && x.type <= 6 && isoDay(x.release_date)) all.push(isoDay(x.release_date)); }));
    return all.sort()[0] || null;
  }
  /** Jellyfin episodes → { season: count }; a file with two episodes counts for two. */
  function countEpisodes(o) {
    const sets = {};
    ((o && o.Items) || []).forEach((e) => {
      if (e.ParentIndexNumber == null || e.IndexNumber == null) return;
      const set = sets[e.ParentIndexNumber] = sets[e.ParentIndexNumber] || new Set();
      for (let i = e.IndexNumber; i <= (e.IndexNumberEnd || e.IndexNumber); i++) set.add(i);
    });
    return Object.keys(sets).reduce((a, n) => { a[n] = sets[n].size; return a; }, {});
  }
  const parseAirDates = (o) => ((o && o.episodes) || []).map((e) => isoDay(e.airDate));
  /** Asked seasons without specials; one TMDB doesn't know (any more) never comes, so it doesn't count. */
  function askedSeasons(r, d) {
    const real = new Set(((d && d.seasons) || []).map((x) => x.number));
    const known = r.seasons.filter((n) => real.has(n));
    return known.length ? known : r.seasons;
  }
  const seasonStatus = (d, n) => (d && d.mediaSeasons && d.mediaSeasons[n]) || 0;
  const openAsked = (r, d) => askedSeasons(r, d).filter((n) => seasonStatus(d, n) !== Status.AVAILABLE && seasonStatus(d, n) !== Status.DELETED);
  /** Media status of what was asked for: for a show only the asked seasons. */
  function askedStatus(r, d) {
    if (r.type === 'movie' || !d || !Object.keys(d.mediaSeasons || {}).length) return r.mediaStatus;
    const st = askedSeasons(r, d).map((n) => seasonStatus(d, n));
    if (!st.length) return r.mediaStatus;
    if (st.every((x) => x === Status.DELETED)) return Status.DELETED;
    if (st.every((x) => x === Status.AVAILABLE || x === Status.DELETED)) return Status.AVAILABLE;
    return st.some((x) => x === Status.AVAILABLE || x === Status.PARTIAL) ? Status.PARTIAL : Status.PROCESSING;
  }
  function timeLeftText(v) {
    const m = /^(?:(\d+)\.)?(\d+):(\d+):(\d+)/.exec(String(v || '')); if (!m) return null;
    const total = Number(m[1] || 0) * 1440 + Number(m[2]) * 60 + Number(m[3]);
    if (total <= 0) return tr('bijna klaar', 'almost done');
    if (total < 60) return tr(`nog ${total} min`, `${total} min left`);
    if (total < 1440) return tr(`nog ${Math.floor(total / 60)} uur ${total % 60} min`, `${Math.floor(total / 60)} h ${total % 60} min left`);
    const days = Math.floor(total / 1440);
    return days === 1 ? tr('nog 1 dag', '1 day left') : tr(`nog ${days} dagen`, `${days} days left`);
  }
  function dayText(d, today) {
    if (d === today) return tr('vandaag', 'today');
    if (d === plusDays(today, 1)) return tr('morgen', 'tomorrow');
    const o = { day: 'numeric', month: 'long', timeZone: 'UTC' }; if (d.slice(0, 4) !== today.slice(0, 4)) o.year = 'numeric';
    return tr('op ', 'on ') + new Date(d + 'T00:00:00Z').toLocaleDateString(tr('nl-NL', 'en-GB'), o);
  }
  /**
   * → { bucket, label, hint, fraction }. [airDates] = { season: [iso|null…] } of the open seasons (missing = not fetched),
   * [have] = { season: episodes in Jellyfin } or null when unknown.
   */
  function requestProgress(r, d, today, airDates = {}, have = null) {
    const st = (bucket, hint, label, fraction) => ({ bucket, label: label || bucketLabel(bucket), hint: hint || null, fraction: fraction == null ? null : fraction });
    const searching = (out) => {
      const since = [isoDay(r.createdAt), isoDay(r.updatedAt), out].filter(Boolean).sort().pop();
      return since && plusDays(since, SEARCH_DAYS) <= today
        ? st('notfound', tr('Nog geen download te vinden. We blijven vanzelf zoeken.', "There's no download for it yet. We keep looking automatically.")) : st('processing');
    };
    const coming = (on) => st('coming', on ? tr(`Komt uit ${dayText(on, today)}`, `Released ${dayText(on, today)}`) : tr('Datum nog niet bekend', 'Date not known yet'));
    const partly = (n) => st('partial', n ? tr(`${n[0]} van ${n[1]} afleveringen staan erop, de rest wordt gezocht`, `${n[0]} of ${n[1]} episodes are here, still looking for the rest`)
      : tr('Je kunt al beginnen, de rest wordt gezocht', 'You can start, still looking for the rest'));
    const asked = askedStatus(r, d);
    if (r.status === ReqStatus.DECLINED) return st('declined');
    if (asked === Status.DELETED) return st('removed', tr('Stond erop, maar is weer weggehaald. Je kunt hem opnieuw aanvragen.', 'It was here but has been removed. You can request it again.'));
    if (asked === Status.AVAILABLE) {
      const gone = r.seasons.filter((n) => seasonStatus(d, n) === Status.DELETED);
      return st('available', gone.length ? tr(`Weer weggehaald: seizoen ${gone.join(', ')}`, `Removed again: season ${gone.join(', ')}`) : null);
    }
    if (r.status === ReqStatus.PENDING) return st('pending');
    if (r.status === ReqStatus.FAILED) return st('failed', tr('Doorsturen naar de server lukte niet. Vraag de beheerder om hulp.', 'Passing it on to the server failed. Ask the admin for help.'));
    const dl = r.downloads.filter((x) => x.season == null || !r.seasons.length || r.seasons.includes(x.season));
    if (dl.length) {
      const size = dl.reduce((a, x) => a + (x.size || 0), 0), left = dl.reduce((a, x) => a + (x.left || 0), 0);
      const f = size > 0 ? Math.max(0, Math.min(1, (size - left) / size)) : null;
      return st('downloading', dl.length === 1 ? timeLeftText(dl[0].timeLeft) : tr(`${dl.length} afleveringen onderweg`, `${dl.length} episodes on the way`),
        bucketLabel('downloading') + (f == null ? '' : ` · ${Math.floor(f * 100)}%`), f);
    }
    if (r.type === 'movie') {
      const out = isoDay(d && d.date), home = isoDay(d && d.homeDate);
      if (home && home <= today) return searching(home);
      if (out && out > today) return coming(out);
      if (home) return st('cinema', tr(`Verwacht ${dayText(home, today)}`, `Expected ${dayText(home, today)}`));
      if (!out) return d ? coming(null) : searching(null);
      return plusDays(out, CINEMA_DAYS) > today ? st('cinema', tr('Draait waarschijnlijk nog alleen in de bioscoop', 'Probably still in cinemas only')) : searching(out);
    }
    const open = openAsked(r, d), some = asked === Status.PARTIAL;
    if (!open.length || !open.every((n) => airDates[n])) return some ? partly(null) : searching(null);
    const eps = [].concat(...open.map((n) => airDates[n])), dated = eps.filter(Boolean).sort();
    const aired = dated.filter((x) => x <= today), next = dated.find((x) => x > today) || null;
    const got = have ? open.reduce((a, n) => a + (have[n] || 0), 0) : null;
    if (!aired.length) {
      if (!some) return coming(next);
      const l = open.join(', ');
      return st('uptodate', next ? tr(`Seizoen ${l} komt ${dayText(next, today)}`, `Season ${l} arrives ${dayText(next, today)}`) : tr(`Seizoen ${l} is nog niet uit`, `Season ${l} isn't out yet`),
        tr('Je kunt alvast kijken', 'You can start watching'));
    }
    if (got != null && got >= aired.length && aired.length < eps.length) {
      return st('uptodate', next && tr(`Volgende aflevering ${dayText(next, today)}`, `Next episode ${dayText(next, today)}`), tr(`Bij: ${got} van ${eps.length} afleveringen`, `Up to date: ${got} of ${eps.length} episodes`));
    }
    return some ? partly(got ? [got, eps.length] : null) : searching(aired[0]);
  }
  const REQUEST_TABS = ['all', 'pending', 'processing', 'coming', 'available'];
  function requestTabLabel(tab) {
    return {
      all: tr('Alles', 'All'), pending: tr('Wacht op goedkeuring', 'Pending approval'), processing: tr('Onderweg', 'In progress'),
      coming: tr('Nog niet uit', 'Not out yet'), available: tr('Klaar om te kijken', 'Ready to watch'),
    }[tab] || tab;
  }
  function bucketLabel(b) {
    return {
      available: tr('Klaar om te kijken', 'Ready to watch'), uptodate: tr('Bij', 'Up to date'), partial: tr('Deels klaar', 'Partly ready'), removed: tr('Verwijderd', 'Removed'),
      pending: tr('Wacht op goedkeuring', 'Awaiting approval'), declined: tr('Afgewezen', 'Declined'), failed: tr('Mislukt', 'Failed'),
      coming: tr('Nog niet uit', 'Not released yet'), cinema: tr('Nog niet thuis te zien', 'Not out at home yet'), downloading: tr('Downloadt', 'Downloading'),
      processing: tr('Wordt gezocht', 'Searching'), notfound: tr('Nog niet gevonden', 'Not found yet'),
    }[b] || b;
  }
  const TAB_OF = { available: 'available', uptodate: 'available', partial: 'processing', downloading: 'processing', processing: 'processing', notfound: 'processing', coming: 'coming', cinema: 'coming' };
  /** Jellyseerr issue types: 1 video, 2 audio, 3 subtitles, 4 other. */
  const ISSUE_TYPES = [{ id: 1, nl: 'Beeld', en: 'Video' }, { id: 2, nl: 'Geluid', en: 'Audio' }, { id: 3, nl: 'Ondertitels', en: 'Subtitles' }, { id: 4, nl: 'Iets anders', en: 'Other' }];
  /** POST /issue body. season 0/null = all seasons (or a movie). */
  function issuePayload(mediaId, kind, message, season) {
    return { issueType: Number(kind) || 4, message: String(message || '').trim(), mediaId: Number(mediaId), problemSeason: Number(season) || 0, problemEpisode: 0 };
  }
  /** Admin "All requests" tabs: like REQUEST_TABS, with declined and failed on their own. */
  const ADMIN_TABS = ['all', 'pending', 'processing', 'notfound', 'coming', 'available', 'removed', 'declined', 'failed'];
  function adminTabLabel(tab) {
    return ['notfound', 'removed', 'declined', 'failed'].includes(tab) ? bucketLabel(tab) : requestTabLabel(tab);
  }
  function inAdminTab(tab, bucket) {
    if (tab === 'all') return true;
    return tab === bucket || TAB_OF[bucket] === tab;
  }
  function inTab(tab, bucket) {
    if (tab === 'all') return true;
    return tab === bucket || TAB_OF[bucket] === tab || (tab === 'processing' && bucket === 'failed');
  }
  /** All downloads across requests, busiest first (highest progress last = almost done at the bottom? no: soonest done first). */
  /**
   * "Your request is ready" (same rule as the app's RequestWatch): requests that became (partly) available and
   * weren't announced yet. [seen] = Set of "id:status". A partial one announces once, the full one once more; once
   * announced as available, a later "partial" (new season on the way) stays quiet.
   */
  const availKey = (r) => `${r.id}:${r.mediaStatus}`;
  function newlyAvailable(seen, reqs) {
    return reqs.filter((r) => (r.mediaStatus === Status.AVAILABLE || r.mediaStatus === Status.PARTIAL) && !seen.has(availKey(r))
      && !(r.mediaStatus === Status.PARTIAL && seen.has(`${r.id}:${Status.AVAILABLE}`)));
  }

  function activeDownloads(reqs) {
    const out = [];
    for (const r of reqs) for (const d of r.downloads) out.push({ req: r, d });
    return out.sort((a, b) => (b.d.progress - a.d.progress));
  }

  const data = {
    page: (src, page = 1) => cachedGet(sourcePath(src, page)).then(parsePage),
    details: (type, id) => cachedGet(`${type}/${id}?language=${lang()}`).then((o) => parseDetails(o, type, watchCountry())),
    /** Same, at most 5 minutes old: season statuses change while a request is on its way. */
    detailsFresh: (type, id) => cachedGet(`${type}/${id}?language=${lang()}`, 5 * 60 * 1000).then((o) => parseDetails(o, type, watchCountry())),
    /** { season: number of episodes } that Jellyfin really has of a show. */
    episodeCounts: (seriesId) => {
      const k = 'episodes:' + seriesId, hit = cache.get(k);
      if (hit && Date.now() - hit.at < 5 * 60 * 1000) return hit.p;
      const api = root.HaiMedia.api;
      const p = api.getJSON(api.getUrl(`Shows/${seriesId}/Episodes`, { userId: api.getCurrentUserId(), isMissing: false, enableImages: false, enableUserData: false })).then(countEpisodes);
      cache.set(k, { at: Date.now(), p });
      p.catch(() => cache.delete(k));
      return p;
    },
    rawTitle: (type, id) => cachedGet(`${type}/${id}?language=${lang()}`),
    airDates: (id, season) => cachedGet(`tv/${id}/season/${season}?language=${lang()}`).then(parseAirDates),
    ratings: (type, id) => cachedGet(type === 'movie' ? `movie/${id}/ratingscombined` : `tv/${id}/ratings`).then(parseRatings),
    collection: (id) => cachedGet(`collection/${id}?language=${lang()}`).then((o) => parseCollection(o, todayIso())),
    genres: (type) => cachedGet(`discover/genreslider/${type}?language=${lang()}`, 24 * 3600 * 1000).then((a) => distinctBackdrops(parseGenres(a))),
    search: (q, page = 1) => root.HaiMedia.seerr(`search?query=${encodeQuery(q)}&page=${page}&language=${lang()}`).then(parsePage),
    searchCached: (q) => cachedGet(`search?query=${encodeQuery(q)}&page=1&language=${lang()}`, 6 * 3600 * 1000).then(parseSearch),
    me: () => cachedGet('auth/me', 5 * 60 * 1000),
    /** Your requests (admins see everyone's), newest first. Not cached: statuses and downloads change. */
    requests: (take = 100) => root.HaiMedia.seerr(`request?take=${take}&skip=0&sort=added&filter=all`).then(parseRequests),
    /** Report a problem with available media (Jellyseerr "issue"). */
    reportIssue: (mediaId, kind, message, season) => root.HaiMedia.seerr('issue', { method: 'POST', body: issuePayload(mediaId, kind, message, season) }),
    /** Admin request management: action = approve | decline | retry (the server proxy only lets admins through). */
    manage: (id, action) => root.HaiMedia.seerr(`request/${Number(id)}/${action}`, { method: 'POST' }),
    request: (type, tmdbId, seasons) => root.HaiMedia.seerr('request', { method: 'POST', body: requestPayload(type, tmdbId, seasons) })
      .then((resp) => { for (const k of Array.from(cache.keys())) if (k.startsWith(`${type}/${tmdbId}`)) cache.delete(k); return resp; }),
    top10: (country) => {
      const k = 'top10:' + country;
      const hit = cache.get(k);
      if (hit && Date.now() - hit.at < 6 * 3600 * 1000) return hit.p;
      const get = (c) => fetch(`${TOP10_URL}?country=${encodeURIComponent(c)}`).then((r) => (r.ok ? r.json() : null)).then(parseTop10).catch(() => null);
      const p = get(country).then((t) => t || (country !== 'US' ? get('US') : null));
      cache.set(k, { at: Date.now(), p });
      return p;
    },
  };

  /** Details + progress of every request, into the given maps ("type/id" → details, request id → progress). */
  function loadProgress(reqs, details, progress) {
    const lim = gate(4), today = todayIso();
    return Promise.all(reqs.map((r) => lim(async () => {
      const k = `${r.type}/${r.tmdbId}`;
      let d = null;
      try { d = await data.detailsFresh(r.type, r.tmdbId); details.set(k, d); } catch (e) { d = details.get(k) || null; }
      const open = r.type === 'tv' && d && r.status !== ReqStatus.PENDING && r.status !== ReqStatus.DECLINED ? openAsked(r, d) : [];
      if (!open.length || open.length > 12) { progress.set(r.id, requestProgress(r, d, today)); return; }
      const dates = {};
      await Promise.all(open.map((n) => data.airDates(r.tmdbId, n).then((x) => { dates[n] = x; }).catch(() => {})));
      const have = r.jellyfinId ? await data.episodeCounts(r.jellyfinId).catch(() => null) : {};
      progress.set(r.id, requestProgress(r, d, today, dates, have));
    })));
  }
  /** The requests with the status of only the asked seasons (for "it's ready"); a show that can't be looked up is left for next time. */
  function narrowRequests(reqs, seen) {
    const lim = gate(4);
    return Promise.all(reqs.map((r) => {
      if (r.type !== 'tv' || seen.has(`${r.id}:${Status.AVAILABLE}`) || (r.mediaStatus !== Status.AVAILABLE && r.mediaStatus !== Status.PARTIAL)) return r;
      return lim(() => data.detailsFresh(r.type, r.tmdbId)).then((d) => Object.assign({}, r, { mediaStatus: askedStatus(r, d) })).catch(() => null);
    })).then((l) => l.filter(Boolean));
  }

  let seedsPromise = null, seedsAt = 0;
  /** Seeds from the Jellyfin history (played, resumable, next up, recently added + a random sample of movies). */
  function loadSeeds() {
    if (seedsPromise && Date.now() - seedsAt < 10 * 60 * 1000) return seedsPromise;
    seedsAt = Date.now();
    const api = root.HaiMedia.api;
    const uid = api.getCurrentUserId();
    const get = (path, params) => api.getJSON(api.getUrl(path, Object.assign({ userId: uid, Fields: 'ProviderIds', EnableImages: false }, params)))
      .then((r) => (r && r.Items) || []).catch(() => []);
    seedsPromise = (async () => {
      const [played, resumable, next, added, sample] = await Promise.all([
        get('Items', { Recursive: true, IncludeItemTypes: 'Movie,Episode', SortBy: 'DatePlayed', SortOrder: 'Descending', Filters: 'IsPlayed', Limit: 80 }),
        get('UserItems/Resume', { Limit: 20, MediaTypes: 'Video' }),
        get('Shows/NextUp', { Limit: 20 }),
        get('Items', { Recursive: true, IncludeItemTypes: 'Movie', SortBy: 'DateCreated', SortOrder: 'Descending', Limit: 10 }),
        get('Items', { Recursive: true, IncludeItemTypes: 'Movie', SortBy: 'Random', Limit: 25 }),
      ]);
      const seriesIds = distinctBy(played.concat(resumable, next).map((i) => i.SeriesId).filter(Boolean), (x) => x).slice(0, 20);
      const seriesList = seriesIds.length ? await get('Items', { Ids: seriesIds.join(',') }) : [];
      return buildSeeds({ played, resumable, next, added, sample, seriesById: new Map(seriesList.map((s) => [s.Id, s])) });
    })();
    seedsPromise.catch(() => { seedsPromise = null; });
    return seedsPromise;
  }

  const g5 = gate(5);
  /** "Because you watched" rows: [{seed, items, source}] (port of ExploreViewModel). */
  /** opts.onlyMissing: also leave out titles that are partly on the server (Requests page: only things you can request). */
  async function becauseRows(seeds, opts = {}) {
    const hideAvailable = opts.onlyMissing ? (l, ex) => hideAvailableAll(l, ex).filter((r) => r.status !== Status.PARTIAL) : hideAvailableAll;
    const rows = await Promise.all(pickSeeds(seeds.recent).map((seed) => g5(async () => {
      const d = await data.details(seed.type, seed.tmdbId).catch(() => null);
      const sim = d ? similarSource(seed.type, seed.tmdbId, d.genreIds, d.keywordIds) : null;
      const viaSimilar = sim ? await data.page(sim).then((p) => p.results.filter((r) => sourceKeep(sim, r))).catch(() => []) : [];
      const shown = hideAvailable(viaSimilar);
      if (sim && shown.length >= 6) return { seed, items: shown.slice(0, 20), source: sim };
      const rec = { kind: 'rec', type: seed.type, id: seed.tmdbId };
      const viaRec = await data.page(rec).then((p) => p.results).catch(() => []);
      return { seed, items: distinctBy(shown.concat(hideAvailable(viaRec)), (r) => r.key).slice(0, 20), source: sim || rec };
    })));
    return rows.filter((r) => r.items.length);
  }
  async function newSeasonsRow(seeds) {
    const details = (await Promise.all(seeds.series.slice(0, 15).map((ref) => g5(() => data.details('tv', ref.tmdbId).catch(() => null))))).filter(Boolean);
    return newSeasons(details, todayIso());
  }
  async function collectionsRow(seeds) {
    const ids = (await Promise.all(seeds.movies.map((ref) => g5(() => data.rawTitle('movie', ref.tmdbId).then(collectionId).catch(() => null)))))
      .filter(Boolean);
    const uniq = Array.from(new Set(ids)).slice(0, 12);
    const cols = (await Promise.all(uniq.map((id) => g5(() => data.collection(id).catch(() => null))))).filter(Boolean);
    return incompleteCollections(cols);
  }

  // ---------------------------------------------------------------------------------------------------------------
  // UI helpers (browser only): cards, rows, chips. Every class is prefixed hm-; styling in hm-features.css.
  const esc = (s) => String(s == null ? '' : s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  function h(html) { const t = root.document.createElement('template'); t.innerHTML = html.trim(); return t.content.firstElementChild; }

  /** Jellyfin detail page of an available title. */
  function openInJellyfin(id) {
    const api = root.HaiMedia.api;
    const sid = api && (typeof api.serverId === 'function' ? api.serverId() : api.serverInfo && api.serverInfo().Id);
    root.location.hash = `#/details?id=${id}${sid ? '&serverId=' + sid : ''}`;
  }
  function openTitle(r) {
    const jf = playableId(r);
    if (jf) openInJellyfin(jf);
    else root.HaiMedia.navigate('requests', { view: 'title', type: r.type, id: r.tmdbId });
  }

  function statusBadge(status) {
    const label = statusLabel(status);
    if (!label || status === Status.BLOCKED) return '';
    const cls = status === Status.AVAILABLE ? 'hm-badge--ok' : status === Status.PARTIAL ? 'hm-badge--part' : 'hm-badge--wait';
    const icon = status === Status.AVAILABLE ? 'check' : status === Status.PARTIAL ? 'remove' : 'schedule';
    return `<span class="hm-badge ${cls}" title="${esc(label)}"><span class="material-icons" aria-hidden="true">${icon}</span><span class="hm-badge__text">${esc(label)}</span></span>`;
  }

  /** Poster card. opts: badge (text), badgeColor, sub (line under the title), onClick. */
  function card(r, opts = {}) {
    const src = poster(r.posterPath);
    const sub = opts.sub != null ? opts.sub : [r.year, r.type === 'tv' ? tr('Serie', 'Show') : tr('Film', 'Movie')].filter(Boolean).join(' · ');
    const el = h(`<button type="button" class="hm-card" title="${esc(r.title)}">
      <span class="hm-card__img">${src ? `<img loading="lazy" alt="" src="${esc(src)}">` : `<span class="hm-card__noimg">${esc(r.title)}</span>`}
        ${opts.badge ? `<span class="hm-card__rank" style="${opts.badgeColor ? `background:${esc(opts.badgeColor)};color:${isLight(opts.badgeColor) ? '#000' : '#fff'}` : ''}">${esc(opts.badge)}</span>` : ''}
        ${statusBadge(r.status)}</span>
      <span class="hm-card__title">${esc(r.title)}</span><span class="hm-card__sub">${esc(sub)}</span></button>`);
    el.addEventListener('click', () => (opts.onClick ? opts.onClick(r) : openTitle(r)));
    return el;
  }

  /** Wide card (collection). */
  function wideCard({ title, sub, image, badge, onClick }) {
    const el = h(`<button type="button" class="hm-card hm-card--wide" title="${esc(title)}">
      <span class="hm-card__img">${image ? `<img loading="lazy" alt="" src="${esc(image)}">` : ''}${badge ? `<span class="hm-card__rank">${esc(badge)}</span>` : ''}</span>
      <span class="hm-card__title">${esc(title)}</span><span class="hm-card__sub">${esc(sub || '')}</span></button>`);
    el.addEventListener('click', onClick);
    return el;
  }

  /** Section with mono kicker, display title, optional "All →" and a horizontal scroller. */
  function row({ kicker, title, more, chips, cls }) {
    const el = h(`<section class="hm-row ${cls || ''}">
      <div class="hm-row__head"><div class="hm-row__titles">${kicker ? `<div class="hm-kicker">${esc(kicker)}</div>` : ''}<h2 class="hm-row__title">${esc(title)}</h2></div>
        <div class="hm-row__tools"></div></div>
      <div class="hm-row__scrollwrap"><button type="button" class="hm-row__arrow hm-row__arrow--l" aria-label="${esc(tr('Terug', 'Back'))}"><span class="material-icons">chevron_left</span></button>
        <div class="hm-row__scroller"></div>
        <button type="button" class="hm-row__arrow hm-row__arrow--r" aria-label="${esc(tr('Verder', 'Forward'))}"><span class="material-icons">chevron_right</span></button></div></section>`);
    const tools = el.querySelector('.hm-row__tools');
    if (chips) tools.appendChild(chips);
    if (more) {
      const a = h(`<button type="button" class="hm-link">${esc(tr('Alles', 'See all'))} <span class="material-icons" aria-hidden="true">arrow_forward</span></button>`);
      a.addEventListener('click', more); tools.appendChild(a);
    }
    const sc = el.querySelector('.hm-row__scroller');
    el.querySelector('.hm-row__arrow--l').addEventListener('click', () => sc.scrollBy({ left: -sc.clientWidth * 0.85, behavior: 'smooth' }));
    el.querySelector('.hm-row__arrow--r').addEventListener('click', () => sc.scrollBy({ left: sc.clientWidth * 0.85, behavior: 'smooth' }));
    el.scroller = sc;
    el.fill = (els) => { sc.innerHTML = ''; els.forEach((x) => sc.appendChild(x)); sc.scrollLeft = 0; };
    el.loading = (n = 8) => { sc.innerHTML = '<span class="hm-card hm-card--skel"><span class="hm-card__img"></span></span>'.repeat(n); };
    return el;
  }

  /** Chip group. options: [{id, label}]; onChange(id). */
  function chips(options, active, onChange, cls) {
    const el = h(`<div class="hm-chips ${cls || ''}" role="tablist"></div>`);
    let cur = active;
    // Built once and updated in place: rebuilding the buttons dropped the focus (TV remote then jumped to the header)
    const buttons = options.map((o) => {
      const b = h(`<button type="button" role="tab" class="hm-chip" data-id="${esc(o.id)}">${esc(o.label)}</button>`);
      b.addEventListener('click', () => { if (o.id !== cur) { cur = o.id; mark(); onChange(o.id); } });
      el.appendChild(b);
      return b;
    });
    const mark = () => options.forEach((o, i) => { buttons[i].classList.toggle('hm-chip--on', o.id === cur); buttons[i].setAttribute('aria-selected', String(o.id === cur)); });
    mark();
    return el;
  }

  const spinner = () => h('<div class="hm-spinner" role="status"><span></span></div>');
  const message = (text, icon = 'info') => h(`<div class="hm-message"><span class="material-icons" aria-hidden="true">${esc(icon)}</span><p>${esc(text)}</p></div>`);
  function errorText(e) {
    if (e && e.status === 403) return e.message || tr('Je Jellyfin-account is niet gekoppeld aan Jellyseerr.', "Your Jellyfin account isn't linked to Jellyseerr.");
    if (e && e.status) return tr(`Jellyseerr is niet bereikbaar (${e.status}).`, `Couldn't reach Jellyseerr (${e.status}).`);
    return tr('Jellyseerr is niet bereikbaar.', "Couldn't reach Jellyseerr.");
  }
  function toast(text) {
    const t = h(`<div class="hm-toast" role="status">${esc(text)}</div>`);
    root.document.body.appendChild(t);
    setTimeout(() => t.classList.add('hm-toast--out'), 3200);
    setTimeout(() => t.remove(), 3700);
  }

  const ui = { esc, h, card, wideCard, row, chips, spinner, message, errorText, toast, statusBadge, openTitle, openInJellyfin };

  const HmSeerr = {
    ui,
    Status, statusOf, statusLabel, titleRequestable, seasonRequestable,
    poster, backdrop, profile, logo, whiteLogo, youtubeUrl, youtubeThumb, youtubeEmbed,
    encodeQuery, parseResult, parseSearch, parseDiscover, parsePage, jellyfinId, playableId, parseSeasons, trailerKey,
    providers, parseCast, parseRatings, parseDetails, parseGenres, distinctBackdrops, parseCollection, collectionId,
    hideAvailable, pickSeeds, openSeasons, newSeasons, newSeasonsLabel, incompleteCollections, similarSource,
    SORTS, sortLabel, sortParams, DISCOVER, sourcePath, sourcePaged, sourceSortable, sourceKeep, encodeSource, decodeSource,
    studios, networks, NETFLIX, company, isLight,
    requestPayload, seasonChoice, canRequest, statusAfterRequest, requestErrorText, newlyAvailable, availKey,
    ReqStatus, parseDownload, parseRequests, requestProgress, askedStatus, openAsked, parseAirDates, homeDate, countEpisodes, loadProgress, narrowRequests, REQUEST_TABS, requestTabLabel, bucketLabel, inTab, activeDownloads,
    ADMIN_TABS, adminTabLabel, inAdminTab, ISSUE_TYPES, issuePayload,
    TOP10_URL, parseTop10, norm, pickTop10, groupTop10,
    watchCountry, countryName, buildSeeds, tmdbOf, todayIso, addDays, addYears, distinctBy,
    // browser data layer
    data, loadSeeds, becauseRows, newSeasonsRow, collectionsRow, clearCache, gate,
  };
  if (typeof module !== 'undefined' && module.exports) module.exports = HmSeerr;
  else root.HmSeerr = HmSeerr;
})(typeof window !== 'undefined' ? window : globalThis);
