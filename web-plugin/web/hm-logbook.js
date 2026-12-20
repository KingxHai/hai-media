/*
 * Hai Media for Web — Logbook page (#/haimedia?page=logbook): hours watched (week/month/year/all), films/episodes/shows,
 * hours per period as a bar chart, top shows and genres. Jellyfin API only. Port of the app's LogboekModel rules:
 * a finished item counts once (its runtime), a partly watched one up to its resume point; Jellyfin only keeps the LAST
 * play date per item, so a rewatch counts on that date only. Pure logic exported for node tests. GPL-3.0.
 */
(function (root) {
  'use strict';
  const TICKS_PER_MINUTE = 600000000;
  const PERIODS = ['WEEK', 'MONTH', 'YEAR', 'ALL'];

  const tr = (nl, en) => (root.HaiMedia && typeof root.HaiMedia.t === 'function' ? root.HaiMedia.t(nl, en) : nl);
  const lang = () => (root.HaiMedia && root.HaiMedia.lang) || 'nl';
  const isNl = () => lang() === 'nl';

  // --- dates as local "yyyy-mm-dd" strings + Date helpers ----------------------------------------------------------
  const z = (n) => String(n).padStart(2, '0');
  const iso = (d) => `${d.getFullYear()}-${z(d.getMonth() + 1)}-${z(d.getDate())}`;
  const parseIso = (s) => { const [y, m, d] = s.split('-').map(Number); return new Date(y, m - 1, d); };

  /** Jellyfin item → entry; null without "last played" or when not a movie/episode. */
  function toEntry(it) {
    const ud = it && it.UserData;
    if (!ud || !ud.LastPlayedDate) return null;
    if (it.Type !== 'Movie' && it.Type !== 'Episode') return null;
    const last = new Date(ud.LastPlayedDate);
    if (isNaN(last)) return null;
    return {
      id: it.Id, isEpisode: it.Type === 'Episode', title: it.Name || '',
      seriesName: it.SeriesName || null, seriesId: it.SeriesId || null,
      season: it.ParentIndexNumber != null ? it.ParentIndexNumber : null, episode: it.IndexNumber != null ? it.IndexNumber : null,
      runtimeTicks: Number(it.RunTimeTicks) || 0, played: !!ud.Played, positionTicks: Number(ud.PlaybackPositionTicks) || 0,
      lastPlayed: last, day: iso(last), genres: it.Genres || [],
      image: it.SeriesPrimaryImageTag ? { id: it.SeriesId, tag: it.SeriesPrimaryImageTag } : (it.ImageTags && it.ImageTags.Primary ? { id: it.Id, tag: it.ImageTags.Primary } : null),
    };
  }
  /** Watch minutes: finished = runtime once; partial = up to the resume point (PlayCount is not used). */
  const minutes = (e) => (e.played ? e.runtimeTicks : e.positionTicks) / TICKS_PER_MINUTE;

  /** Merge played + resumable without duplicates, newest first. Partial only with a real resume point. */
  function merge(played, resumable) {
    const seen = new Set(); const out = [];
    for (const e of played.concat(resumable.filter((x) => !x.played && x.positionTicks > 0))) {
      if (!seen.has(e.id)) { seen.add(e.id); out.push(e); }
    }
    return out.sort((a, b) => b.lastPlayed - a.lastPlayed);
  }

  /** First day of the period (inclusive) as yyyy-mm-dd; null = all time. Week starts on Monday. */
  function periodStart(period, today) {
    const d = parseIso(today);
    if (period === 'WEEK') { const dow = (d.getDay() + 6) % 7; d.setDate(d.getDate() - dow); return iso(d); }
    if (period === 'MONTH') return today.slice(0, 8) + '01';
    if (period === 'YEAR') return today.slice(0, 5) + '01-01';
    return null;
  }
  function inPeriod(entries, period, today) {
    const start = periodStart(period, today);
    if (!start) return entries;
    return entries.filter((e) => e.day >= start && e.day <= today);
  }

  /** Hours as text: whole hours from 10, else half hours: "84", "3,5" (nl) / "3.5" (en), "0". */
  function hoursText(hours) {
    if (hours >= 10) return String(Math.round(hours));
    const half = Math.round(hours * 2) / 2;
    if (half % 1 === 0) return String(half);
    return isNl() ? String(half).replace('.', ',') : String(half);
  }

  const dayLetters = () => (isNl() ? ['ma', 'di', 'wo', 'do', 'vr', 'za', 'zo'] : ['Mo', 'Tu', 'We', 'Th', 'Fr', 'Sa', 'Su']);
  function monthShort(m) {
    try { return new Intl.DateTimeFormat(lang(), { month: 'short' }).format(new Date(2020, m - 1, 1)).replace(/\.$/, '').slice(0, 3); } catch (e) { return String(m); }
  }

  /** Bars: week = per day, month = per day, year = per month, all = per month (≤ 2 years) or per year. */
  function bars(e, period, today, all) {
    all = all || e;
    const hoursWhere = (pred) => e.filter((x) => pred(x.day)).reduce((s, x) => s + minutes(x), 0) / 60;
    const T = parseIso(today);
    if (period === 'WEEK') {
      const mon = parseIso(periodStart('WEEK', today));
      return { bars: dayLetters().map((l, i) => { const d = new Date(mon); d.setDate(mon.getDate() + i); const k = iso(d); return { label: l, hours: hoursWhere((x) => x === k) }; }), unit: tr('per dag', 'per day') };
    }
    if (period === 'MONTH') {
      const len = new Date(T.getFullYear(), T.getMonth() + 1, 0).getDate();
      const out = [];
      for (let n = 1; n <= len; n++) { const k = today.slice(0, 8) + z(n); out.push({ label: n === 1 || n % 5 === 0 ? String(n) : '', hours: hoursWhere((x) => x === k) }); }
      return { bars: out, unit: tr('per dag', 'per day') };
    }
    if (period === 'YEAR') {
      const y = today.slice(0, 4);
      return { bars: Array.from({ length: 12 }, (_, i) => ({ label: monthShort(i + 1), hours: hoursWhere((x) => x.slice(0, 7) === `${y}-${z(i + 1)}`) })), unit: tr('per maand', 'per month') };
    }
    const oldest = all.reduce((m, x) => (x.day < m ? x.day : m), today);
    const oy = Number(oldest.slice(0, 4)), om = Number(oldest.slice(5, 7));
    const ty = T.getFullYear(), tm = T.getMonth() + 1;
    const months = (ty - oy) * 12 + (tm - om) + 1;
    if (months <= 24) {
      const n = Math.max(months, 6);
      const out = [];
      for (let i = 0; i < n; i++) {
        const d = new Date(ty, tm - 1 - (n - 1) + i, 1);
        const k = `${d.getFullYear()}-${z(d.getMonth() + 1)}`;
        out.push({ label: monthShort(d.getMonth() + 1), hours: hoursWhere((x) => x.slice(0, 7) === k) });
      }
      return { bars: out, unit: tr('per maand', 'per month') };
    }
    const out = [];
    for (let y = oy; y <= ty; y++) out.push({ label: "'" + z(y % 100), hours: hoursWhere((x) => x.slice(0, 4) === String(y)) });
    return { bars: out, unit: tr('per jaar', 'per year') };
  }

  function stats(all, period, today, top = 5) {
    const e = inPeriod(all, period, today);
    const done = e.filter((x) => x.played);
    const eps = e.filter((x) => x.isEpisode);
    const bySeries = new Map();
    for (const x of eps) {
      if (!x.seriesName) continue;
      const k = x.seriesId || x.seriesName;
      const g = bySeries.get(k) || { name: x.seriesName, seriesId: x.seriesId, episodes: 0, hours: 0, image: x.image };
      g.episodes++; g.hours += minutes(x) / 60; bySeries.set(k, g);
    }
    const topSeries = Array.from(bySeries.values())
      .sort((a, b) => b.episodes - a.episodes || b.hours - a.hours || a.name.localeCompare(b.name)).slice(0, top);
    // Genres: once per title (a show counts per episode, as watched), sorted by hours
    const gm = new Map();
    for (const x of e) for (const g of Array.from(new Set(x.genres))) { const v = gm.get(g) || { name: g, count: 0, hours: 0 }; v.count++; v.hours += minutes(x) / 60; gm.set(g, v); }
    const topGenres = Array.from(gm.values()).sort((a, b) => b.hours - a.hours || b.count - a.count || a.name.localeCompare(b.name)).slice(0, top);
    const b = bars(e, period, today, all);
    return {
      hours: e.reduce((s, x) => s + minutes(x), 0) / 60,
      films: done.filter((x) => !x.isEpisode).length,
      episodes: done.filter((x) => x.isEpisode).length,
      series: new Set(eps.map((x) => x.seriesId || x.seriesName).filter(Boolean)).size,
      topSeries, topGenres, bars: b.bars, barsUnit: b.unit,
    };
  }

  function periodLabel(p) {
    switch (p) {
      case 'WEEK': return tr('Deze week', 'This week');
      case 'MONTH': return tr('Deze maand', 'This month');
      case 'YEAR': return tr('Dit jaar', 'This year');
      default: return tr('Altijd', 'All time');
    }
  }

  const Logbook = { TICKS_PER_MINUTE, PERIODS, toEntry, minutes, merge, periodStart, inPeriod, hoursText, bars, stats, periodLabel, iso };
  if (typeof module !== 'undefined' && module.exports) { module.exports = Logbook; return; }

  // =================================================================================================================
  // Browser page
  const BASE = (document.currentScript && document.currentScript.src || '').replace(/[^/]*$/, '');
  function loadCss() {
    const f = 'hm-features.css';
    if (!document.querySelector(`link[data-hm="${f}"]`)) { const l = document.createElement('link'); l.rel = 'stylesheet'; l.href = BASE + f; l.dataset.hm = f; document.head.appendChild(l); }
  }
  function whenReady(f) {
    if (root.HaiMedia && root.HaiMedia.config) f();
    else document.addEventListener('haimedia:ready', f, { once: true });
  }
  const esc = (s) => String(s == null ? '' : s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const h = (html) => { const t = document.createElement('template'); t.innerHTML = html.trim(); return t.content.firstElementChild; };

  let period = 'YEAR';
  let cached = null; // { at, entries, capped }

  /** All played items (paged, max 5000) + resumable, like the app's watchHistory(). */
  async function history() {
    if (cached && Date.now() - cached.at < 5 * 60 * 1000) return cached;
    const api = root.HaiMedia.api; const uid = api.getCurrentUserId();
    const q = (filter, start, limit) => api.getJSON(api.getUrl('Items', {
      userId: uid, Recursive: true, IncludeItemTypes: 'Movie,Episode', SortBy: 'DatePlayed', SortOrder: 'Descending',
      Filters: filter, StartIndex: start, Limit: limit, Fields: 'Genres', EnableUserData: true, EnableTotalRecordCount: true,
      ImageTypeLimit: 1, EnableImageTypes: 'Primary',
    }));
    const resumableP = q('IsResumable', 0, 200).then((r) => r.Items || []).catch(() => []);
    const played = []; let total = Infinity;
    while (played.length < total && played.length < 5000) {
      const page = await q('IsPlayed', played.length, Math.min(500, 5000 - played.length));
      total = page.TotalRecordCount || 0;
      if (!page.Items || !page.Items.length) break;
      played.push(...page.Items);
    }
    const resumable = await resumableP;
    const entries = merge(played.map(toEntry).filter(Boolean), resumable.map(toEntry).filter(Boolean));
    cached = { at: Date.now(), entries, capped: total > played.length };
    return cached;
  }

  function render(container) {
    const t = root.HaiMedia.t.bind(root.HaiMedia);
    container.innerHTML = '';
    const page = h(`<div class="hm-page hm-logbook"><header class="hm-head"><div class="hm-kicker">${esc(t('JOUW KIJKGEDRAG', 'YOUR WATCHING'))}</div>
      <h1 class="hm-h1">${esc(t('Logboek', 'Logbook'))}</h1></header><div class="hm-lb-periods"></div><div class="hm-lb-body"><div class="hm-spinner" role="status"><span></span></div></div></div>`);
    container.appendChild(page);
    const body = page.querySelector('.hm-lb-body');
    const periods = page.querySelector('.hm-lb-periods');
    history().then(({ entries, capped }) => {
      const draw = () => {
        periods.innerHTML = '';
        const chipBox = h('<div class="hm-chips" role="tablist"></div>');
        for (const p of PERIODS) {
          const b = h(`<button type="button" role="tab" class="hm-chip${p === period ? ' hm-chip--on' : ''}" aria-selected="${p === period}">${esc(periodLabel(p))}</button>`);
          b.addEventListener('click', () => { period = p; draw(); });
          chipBox.appendChild(b);
        }
        periods.appendChild(chipBox);
        drawStats(body, stats(entries, period, iso(new Date())), entries.length, capped, t);
      };
      draw();
    }).catch(() => { body.innerHTML = ''; body.appendChild(h(`<div class="hm-message"><span class="material-icons" aria-hidden="true">cloud_off</span><p>${esc(t('Logboek laden mislukt', "Couldn't load the logbook"))}</p></div>`)); });
  }

  function drawStats(body, s, totalEntries, capped, t) {
    const api = root.HaiMedia.api;
    const nf = (n) => n.toLocaleString(lang());
    const plural = (n, nl1, nlN, en1, enN) => `${nf(n)} ${n === 1 ? t(nl1, en1) : t(nlN, enN)}`;
    body.innerHTML = '';
    if (!totalEntries) {
      body.appendChild(h(`<div class="hm-message"><span class="material-icons" aria-hidden="true">history</span><p>${esc(t('Nog niets gekeken. Wat je kijkt komt hier te staan.', 'Nothing watched yet. What you watch shows up here.'))}</p></div>`));
      return;
    }
    const max = Math.max(0.0001, ...s.bars.map((b) => b.hours));
    const hero = h(`<section class="hm-lb-hero">
      <div class="hm-lb-hours"><span class="hm-lb-hours__n">${esc(hoursText(s.hours))}</span><span class="hm-lb-hours__u">${esc(s.hours >= 0.75 && s.hours < 1.25 ? t('uur gekeken', 'hour watched') : t('uur gekeken', 'hours watched'))}</span></div>
      <div class="hm-lb-counts">
        <div class="hm-lb-count"><b>${esc(nf(s.films))}</b><span>${esc(s.films === 1 ? t('film', 'movie') : t('films', 'movies'))}</span></div>
        <div class="hm-lb-count"><b>${esc(nf(s.episodes))}</b><span>${esc(s.episodes === 1 ? t('aflevering', 'episode') : t('afleveringen', 'episodes'))}</span></div>
        <div class="hm-lb-count"><b>${esc(nf(s.series))}</b><span>${esc(s.series === 1 ? t('serie', 'show') : t('series', 'shows'))}</span></div>
      </div></section>`);
    body.appendChild(hero);

    const chart = h(`<section class="hm-block hm-lb-chart"><div class="hm-kicker">${esc(t('UREN', 'HOURS'))} · ${esc(s.barsUnit.toUpperCase())}</div>
      <div class="hm-bars" role="img" aria-label="${esc(t('Uren per periode', 'Hours per period'))}">${s.bars.map((b) => `
        <div class="hm-bar" title="${esc(b.label)}: ${esc(hoursText(b.hours))} ${esc(t('uur', 'h'))}"><div class="hm-bar__track"><div class="hm-bar__fill" style="height:${(b.hours / max * 100).toFixed(1)}%"></div></div><span class="hm-bar__label">${esc(b.label)}</span></div>`).join('')}
      </div></section>`);
    body.appendChild(chart);

    const cols = h('<div class="hm-lb-cols"></div>');
    const shows = h(`<section class="hm-block"><div class="hm-kicker">${esc(t('MEEST GEKEKEN', 'MOST WATCHED'))}</div><h3 class="hm-h3">${esc(t('Series', 'Shows'))}</h3><ol class="hm-lb-list"></ol></section>`);
    const sl = shows.querySelector('ol');
    if (!s.topSeries.length) sl.appendChild(h(`<li class="hm-muted">${esc(t('Geen series in deze periode', 'No shows in this period'))}</li>`));
    for (const x of s.topSeries) {
      const imgUrl = x.image ? api.getUrl(`Items/${x.image.id}/Images/Primary`, { tag: x.image.tag, fillHeight: 96, quality: 90 }) : null;
      const li = h(`<li class="hm-lb-item${x.seriesId ? ' hm-lb-item--link' : ''}">${imgUrl ? `<img loading="lazy" alt="" src="${esc(imgUrl)}">` : '<span class="hm-lb-item__noimg material-icons">tv</span>'}
        <span class="hm-lb-item__text"><b>${esc(x.name)}</b><small>${esc(plural(x.episodes, 'aflevering', 'afleveringen', 'episode', 'episodes'))} · ${esc(hoursText(x.hours))} ${esc(t('uur', 'h'))}</small></span></li>`);
      if (x.seriesId) li.addEventListener('click', () => { const sid = typeof api.serverId === 'function' ? api.serverId() : ''; root.location.hash = `#/details?id=${x.seriesId}${sid ? '&serverId=' + sid : ''}`; });
      sl.appendChild(li);
    }
    const genres = h(`<section class="hm-block"><div class="hm-kicker">${esc(t('SMAAK', 'TASTE'))}</div><h3 class="hm-h3">${esc(t('Genres', 'Genres'))}</h3><div class="hm-lb-genres"></div></section>`);
    const gl = genres.querySelector('.hm-lb-genres');
    const gmax = Math.max(0.0001, ...s.topGenres.map((g) => g.hours));
    if (!s.topGenres.length) gl.appendChild(h(`<p class="hm-muted">${esc(t('Geen genres in deze periode', 'No genres in this period'))}</p>`));
    for (const g of s.topGenres) {
      gl.appendChild(h(`<div class="hm-lb-genre"><span class="hm-lb-genre__name">${esc(g.name)}</span><span class="hm-lb-genre__bar"><span style="width:${(g.hours / gmax * 100).toFixed(1)}%"></span></span><span class="hm-lb-genre__h">${esc(hoursText(g.hours))} ${esc(t('uur', 'h'))}</span></div>`));
    }
    cols.appendChild(shows); cols.appendChild(genres);
    body.appendChild(cols);
    body.appendChild(h(`<p class="hm-muted hm-lb-note">${esc(t('Jellyfin onthoudt per titel alleen de laatste keer dat je hem keek; herkijken telt op die dag.', 'Jellyfin only remembers the last time you watched each title; a rewatch counts on that day.'))}${capped ? ' ' + esc(t('Alleen de laatste 5000 titels zijn meegeteld.', 'Only the last 5000 titles are counted.')) : ''}</p>`));
  }

  whenReady(() => {
    const HM = root.HaiMedia;
    const f = (HM.config && HM.config.features) || {};
    if (f.logbook === false) return;
    loadCss();
    HM.registerPage({ id: 'logbook', title: HM.t('Logboek', 'Logbook'), icon: 'insights', order: 20, render });
  });
})(typeof window !== 'undefined' ? window : globalThis);
