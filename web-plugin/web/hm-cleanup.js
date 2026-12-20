/*
 * Hai Media for Web — Clean up (#/home?hm=cleanup), administrators only. Port of the app's Admin → Library: popular with
 * everyone, new and not watched by anyone, and the clean-up lists (never watched / not watched in ages) with file sizes,
 * per-season breakdown and delete (Jellyfin; optionally also out of Radarr/Sonarr through Jellyseerr; a season also
 * unmonitored in Sonarr through the Hai Media plugin). Watch data: Jellyfin's last-played date per user plus the real
 * play history of the Playback Reporting plugin when it is installed. Pure logic exported for node tests. GPL-3.0.
 */
(function (root) {
  'use strict';
  const tr = (nl, en) => (root.HaiMedia && typeof root.HaiMedia.t === 'function' ? root.HaiMedia.t(nl, en) : nl);
  const GRACE_DAYS = 30;
  const DAY = 24 * 3600 * 1000;

  // --- pure logic (same rules as the app's AdminCleanup) -----------------------------------------------------------
  /**
   * titles: [{ id, name, isSeries, year, added: Date|null }]
   * watches: [{ titleId, user, at: Date, season?, plays?, fromHistory? }] — every title anyone played or started (also
   *   partly), from both sources; the most recent counts. A show counts as watched when any of its episodes was.
   * seasons: { [seriesId]: [{ number, id }] }
   */
  function build(titles, watches, now, seasons, withHistory) {
    const last = new Map(), plays = new Map(), lastSeason = new Map();
    for (const w of watches) {
      const cur = last.get(w.titleId); if (!cur || w.at > cur.at) last.set(w.titleId, w);
      if (w.fromHistory) plays.set(w.titleId, (plays.get(w.titleId) || 0) + (w.plays || 0));
      if (w.season != null) { const k = w.titleId + ':' + w.season; const c = lastSeason.get(k); if (!c || w.at > c.at) lastSeason.set(k, w); }
    }
    const seasonsOf = (t) => !t.isSeries ? [] : ((seasons && seasons[t.id]) || []).slice().sort((a, b) => a.number - b.number)
      .map((s) => { const w = lastSeason.get(t.id + ':' + s.number); return { number: s.number, id: s.id, lastWatched: w ? w.at : null, lastBy: w ? w.user : null }; });
    const graceEdge = new Date(now.getTime() - GRACE_DAYS * DAY);
    const never = titles.filter((t) => !last.has(t.id) && (!t.added || t.added < graceEdge))
      .sort((a, b) => ((a.added ? a.added.getTime() : -Infinity) - (b.added ? b.added.getTime() : -Infinity)) || a.name.toLowerCase().localeCompare(b.name.toLowerCase()))
      .map((t) => ({ title: t, lastWatched: null, lastBy: null, plays: 0, fromHistory: false, seasons: seasonsOf(t) }));
    const stale = titles.filter((t) => last.has(t.id)).map((t) => { const w = last.get(t.id); return { title: t, lastWatched: w.at, lastBy: w.user, plays: plays.get(t.id) || 0, fromHistory: !!w.fromHistory, seasons: seasonsOf(t) }; })
      .sort((a, b) => a.lastWatched - b.lastWatched);
    return { never, stale, withHistory: !!withHistory };
  }

  /** Popular with everyone: titles by how many different people watched them, then plays. */
  function popular(watches, top = 15) {
    const users = new Map(), count = new Map();
    for (const w of watches) {
      if (!users.has(w.titleId)) users.set(w.titleId, new Set());
      users.get(w.titleId).add(w.user);
      count.set(w.titleId, (count.get(w.titleId) || 0) + Math.max(1, w.plays || 0));
    }
    return Array.from(users.keys()).map((id) => ({ id, viewers: users.get(id).size, plays: count.get(id) }))
      .sort((a, b) => (b.viewers - a.viewers) || (b.plays - a.plays)).slice(0, top);
  }

  /** Playback Reporting's custom-query answer → [{ itemId, user, at, plays }] (values arrive as text). */
  function parseHistory(columns, rows) {
    const col = (...names) => columns.findIndex((c) => names.some((n) => String(c).toLowerCase() === n.toLowerCase()));
    const iId = col('ItemId'), iUser = col('UserName', 'UserId'), iLast = col('LastPlayed'), iPlays = col('Plays');
    if (iId < 0 || iLast < 0) return [];
    const out = [];
    for (const r of rows || []) {
      const id = String(r[iId] || '').replace(/-/g, '').toLowerCase();
      const at = dateOf(r[iLast]);
      if (!/^[0-9a-f]{32}$/.test(id) || !at) continue;
      out.push({ itemId: id, user: iUser >= 0 ? String(r[iUser] || '') : '', at, plays: parseInt(r[iPlays], 10) || 1 });
    }
    return out;
  }
  /** "2026-12-01 00:54:01.7084862" (server local time, as Playback Reporting stores it) → Date. */
  function dateOf(s) {
    const m = /^(\d{4})-(\d{2})-(\d{2})[ T](\d{2}):(\d{2}):(\d{2})/.exec(String(s || '').trim());
    return m ? new Date(+m[1], +m[2] - 1, +m[3], +m[4], +m[5], +m[6]) : null;
  }
  /** "3 months ago"-style text. */
  function ago(d, now) {
    const s = Math.max(0, (now - d) / 1000), m = s / 60, h = m / 60, day = h / 24;
    if (m < 2) return tr('zojuist', 'just now');
    if (h < 1) return tr(`${Math.round(m)} min geleden`, `${Math.round(m)} min ago`);
    if (day < 1) return tr(`${Math.round(h)} u geleden`, `${Math.round(h)} h ago`);
    if (day < 45) return tr(`${Math.round(day)} dagen geleden`, `${Math.round(day)} days ago`);
    if (day < 365) return tr(`${Math.round(day / 30)} maanden geleden`, `${Math.round(day / 30)} months ago`);
    const y = day / 365; return tr(`${y < 1.5 ? 'ruim een jaar' : Math.round(y) + ' jaar'} geleden`, `${y < 1.5 ? 'over a year' : Math.round(y) + ' years'} ago`);
  }
  /** Bytes → "350 MB" / "4.2 GB" / "57 GB" / "1.5 TB". */
  function bytes(b) {
    const gb = b / 1e9;
    if (gb >= 1000) return (gb / 1000).toFixed(1) + ' TB';
    if (gb >= 10) return Math.round(gb) + ' GB';
    if (gb >= 1) return gb.toFixed(1) + ' GB';
    return b < 1e6 ? '<1 MB' : Math.round(b / 1e6) + ' MB';
  }

  const Cleanup = { build, popular, parseHistory, dateOf, ago, bytes, GRACE_DAYS };
  if (typeof module !== 'undefined' && module.exports) { module.exports = Cleanup; return; }
  root.HmCleanup = Cleanup;

  // --- browser ----------------------------------------------------------------------------------------------------
  const BASE = (document.currentScript && document.currentScript.src || '').replace(/[^/]*$/, '');
  function loadDeps() {
    const w = window; w.__hmDeps = w.__hmDeps || {};
    const css = (f) => { if (!document.querySelector(`link[data-hm="${f}"]`)) { const l = document.createElement('link'); l.rel = 'stylesheet'; l.href = BASE + f; l.dataset.hm = f; document.head.appendChild(l); } };
    const js = (f, ready) => ready() ? Promise.resolve() : (w.__hmDeps[f] = w.__hmDeps[f] || new Promise((res, rej) => {
      const s = document.createElement('script'); s.src = BASE + f; s.onload = res; s.onerror = rej; document.head.appendChild(s);
    }));
    css('hm-features.css');
    return js('hm-seerr.js', () => !!w.HmSeerr);
  }
  function whenReady(f) {
    if (root.HaiMedia && root.HaiMedia.config) f();
    else document.addEventListener('haimedia:ready', f, { once: true });
  }
  const api = () => root.ApiClient;
  const get = (path, q) => api().getJSON(api().getUrl(path, q));
  const send = (type, path, body) => api().ajax({ type, url: api().getUrl(path), contentType: 'application/json', dataType: body === undefined ? undefined : 'json', data: body === undefined ? undefined : JSON.stringify(body) });
  const parseDate = (s) => { const d = s ? new Date(s) : null; return d && !isNaN(d) ? d : null; };
  const provider = (it, name) => { const p = (it && it.ProviderIds) || {}; const k = Object.keys(p).find((x) => x.toLowerCase() === name.toLowerCase()); return k ? p[k] : null; };

  async function paged(path, q, per, cap, stop) {
    const out = []; let total = Infinity;
    while (out.length < total && out.length < cap) {
      const r = await get(path, Object.assign({}, q, { StartIndex: out.length, Limit: per, EnableTotalRecordCount: true }));
      const items = r.Items || [];
      total = r.TotalRecordCount != null ? r.TotalRecordCount : Infinity;
      if (!items.length) break;
      if (stop) { const keep = items.filter((x) => !stop(x)); out.push(...keep); if (keep.length < items.length) break; } else out.push(...items);
    }
    return out;
  }

  /** Everything the page needs; cached 5 min (sizes are loaded per row, on demand). */
  let cache = null;
  async function load(force) {
    if (!force && cache && Date.now() - cache.at < 5 * 60 * 1000) return cache;
    const users = await get('Users');
    const [titles, episodes, history, sonarr] = await Promise.all([
      paged('Items', { Recursive: true, IncludeItemTypes: 'Movie,Series', SortBy: 'DateCreated', SortOrder: 'Ascending', Fields: 'DateCreated,ProviderIds', ImageTypeLimit: 1, EnableImageTypes: 'Primary' }, 1000, 20000),
      paged('Items', { Recursive: true, IncludeItemTypes: 'Episode', EnableImages: false, EnableUserData: false }, 2000, 60000).catch(() => []),
      send('POST', 'user_usage_stats/submit_custom_query', {
        CustomQueryString: 'SELECT ItemId, UserId, MAX(DateCreated) AS LastPlayed, COUNT(1) AS Plays FROM PlaybackActivity WHERE PlayDuration >= 60 GROUP BY ItemId',
        ReplaceUserId: true,
      }).then((r) => (r && (r.colums || r.columns) ? parseHistory(r.colums || r.columns, r.results) : null), () => null),
      get('HaiMedia/Arr/Status').then((s) => !!(s && s.sonarr), () => false),
    ]);
    // per user: everything with a last-played date (newest first; stop at the first without)
    const perUser = await Promise.all(users.map((u) => paged(`Users/${u.Id}/Items`, { Recursive: true, IncludeItemTypes: 'Movie,Episode', SortBy: 'DatePlayed', SortOrder: 'Descending', EnableUserData: true, EnableImages: false }, 500, 20000,
      (x) => !(x.UserData && x.UserData.LastPlayedDate)).then((items) => ({ user: u.Name, items }), () => ({ user: u.Name, items: [] }))));
    const epById = new Map(episodes.map((e) => [String(e.Id).toLowerCase(), e]));
    const titleById = new Map(titles.map((t) => [String(t.Id).toLowerCase(), t]));
    const watches = [];
    for (const { user, items } of perUser) for (const i of items) {
      const at = parseDate(i.UserData.LastPlayedDate); if (!at) continue;
      const ep = i.Type === 'Episode';
      watches.push({ titleId: String(ep ? (i.SeriesId || i.Id) : i.Id).toLowerCase(), user, at, season: ep ? i.ParentIndexNumber : null });
    }
    for (const h of history || []) {
      const e = epById.get(h.itemId);
      if (e && e.SeriesId) watches.push({ titleId: String(e.SeriesId).toLowerCase(), user: h.user, at: h.at, season: e.ParentIndexNumber, plays: h.plays, fromHistory: true });
      else if (titleById.has(h.itemId)) watches.push({ titleId: h.itemId, user: h.user, at: h.at, plays: h.plays, fromHistory: true });
    }
    const seasons = {};
    for (const e of episodes) {
      if (!e.SeriesId || e.ParentIndexNumber == null || !e.SeasonId) continue;
      const k = String(e.SeriesId).toLowerCase(); seasons[k] = seasons[k] || [];
      if (!seasons[k].some((s) => s.number === e.ParentIndexNumber)) seasons[k].push({ number: e.ParentIndexNumber, id: e.SeasonId });
    }
    const rows = titles.map((t) => ({ id: String(t.Id).toLowerCase(), name: t.Name || '', isSeries: t.Type === 'Series', year: t.ProductionYear || null, added: parseDate(t.DateCreated) }));
    cache = { at: Date.now(), result: build(rows, watches, new Date(), seasons, history != null), watches, titleById, sonarr, newest: titles.slice().reverse() };
    return cache;
  }

  const sizes = new Map(); // id → bytes (-1 unknown) or a Promise
  function sizeOf(id, isMovie) {
    if (sizes.has(id)) return Promise.resolve(sizes.get(id));
    const p = (isMovie ? get('Items', { Ids: id, Fields: 'MediaSources', EnableImages: false })
      : get('Items', { ParentId: id, Recursive: true, IncludeItemTypes: 'Episode', Fields: 'MediaSources', EnableImages: false, Limit: 5000 }))
      .then((r) => (r.Items || []).reduce((n, x) => n + ((x.MediaSources && x.MediaSources[0] && x.MediaSources[0].Size) || 0), 0) || -1, () => -1)
      .then((b) => { sizes.set(id, b); return b; });
    sizes.set(id, p);
    return p;
  }
  // three at a time, so a long list doesn't flood the server
  let running = 0; const queue = [];
  function queued(fn) { return new Promise((res) => { queue.push(() => fn().then(res, res)); pump(); }); }
  function pump() { while (running < 3 && queue.length) { running++; queue.shift()().finally(() => { running--; pump(); }); } }

  let S, ui, t, state = { tab: 'never', shown: 25, open: new Set() };

  async function render(container) {
    const { h, esc } = ui;
    container.innerHTML = '';
    const page = h('<div class="hm-page hm-cleanup"></div>'); container.appendChild(page);
    page.appendChild(h(`<header class="hm-head"><div class="hm-kicker">${esc(t('BEHEER', 'ADMIN'))}</div><h1 class="hm-h1">${esc(t('Opruimen', 'Clean up'))}</h1>
      <p class="hm-muted">${esc(t('Wat iedereen kijkt, en wat niemand (meer) kijkt: om te zien wat weg kan.', 'What everyone watches, and what nobody watches (any more): to see what can go.'))}</p></header>`));
    if (!(await root.HaiMedia.isAdmin())) { page.appendChild(ui.message(t('Alleen voor beheerders.', 'Administrators only.'), 'lock')); return; }
    const body = h('<div></div>'); page.appendChild(body); body.appendChild(ui.spinner());
    let data;
    try { data = await load(false); } catch (e) { body.innerHTML = ''; body.appendChild(ui.message(ui.errorText(e), 'cloud_off')); return; }
    body.innerHTML = '';
    const doneSec = h('<section class="hm-mine-sec hm-done-list"></section>'); body.appendChild(doneSec);
    drawDone(doneSec, data, null);
    drawRows(body, data);
    const sec = h('<section class="hm-mine-sec"></section>'); body.appendChild(sec);
    drawCleanup(sec, data);
  }

  /** Viewers' "Klaar mee" marks (plugin HaiMedia/Done): what they say may be deleted. Hidden when there are none. */
  async function drawDone(sec, data, cleanupSec) {
    const { h, esc } = ui;
    let r;
    try { r = await get('HaiMedia/Done'); } catch (e) { sec.remove(); return; }   // plugin without the feature, or off
    const items = (r && r.items) || [];
    sec.innerHTML = '';
    if (!items.length) { sec.hidden = true; return; }
    sec.hidden = false;
    sec.appendChild(h(`<div class="hm-mine-sec__head"><h2 class="hm-row__title"><span class="material-icons" aria-hidden="true">task_alt</span>${esc(t('Mag weg volgens kijkers', 'Viewers say it can go'))}</h2></div>`));
    sec.appendChild(h(`<p class="hm-muted hm-cleanup__note">${esc(t('Kijkers drukten op "Klaar mee" bij deze titels. Meest genoemd eerst.', 'Viewers pressed "Done with it" on these titles. Most mentioned first.'))}</p>`));
    const list = h('<div class="hm-cleanup__list"></div>'); sec.appendChild(list);
    const now = new Date();
    for (const d of items) {
      const id = String(d.itemId).toLowerCase();
      const it = data.titleById.get(id);
      const isSeries = d.type === 'Series';
      const marks = d.marks || [];
      const newest = marks.length ? parseDate(marks[0].markedAt) : null;
      const who = marks.map((m) => m.userName).join(', ');
      const of = r.users > 1 ? t(` · ${marks.length} van ${r.users} kijkers`, ` · ${marks.length} of ${r.users} viewers`) : '';
      const url = imgUrl(it, 160);
      const row = h(`<div class="hm-reqcard hm-reqcard--admin">
        <button type="button" class="hm-reqcard__open" aria-label="${esc(d.name)}">
          <span class="hm-reqcard__img">${url ? `<img alt="" loading="lazy" src="${esc(url)}">` : ''}</span>
          <span class="hm-reqcard__body"><span class="hm-reqcard__title">${esc(d.name)}</span>
            <span class="hm-reqcard__sub">${esc([isSeries ? t('Serie', 'Show') : t('Film', 'Movie'), d.year].filter(Boolean).join(' · '))}</span>
            <span class="hm-reqcard__sub"><b>${esc(who)}</b>${esc((newest ? ' · ' + ago(newest, now) : '') + of)}</span></span></button>
        <span class="hm-reqcard__side"><span class="hm-cleanup__size">…</span><span class="hm-reqcard__actions">
          <button type="button" class="hm-iconbtn" data-x="keep" title="${esc(t('Houden (markering weghalen)', 'Keep (clear the mark)'))}"><span class="material-icons">bookmark_added</span></button>
          <button type="button" class="hm-iconbtn hm-cleanup__del" data-x="delete" title="${esc(t('Verwijderen', 'Delete'))}"><span class="material-icons">delete_outline</span></button></span></span></div>`);
      row.querySelector('.hm-reqcard__open').addEventListener('click', () => openItem(it ? it.Id : id));
      const sizeEl = row.querySelector('.hm-cleanup__size');
      queued(() => sizeOf(it ? it.Id : id, !isSeries)).then((b) => { sizeEl.textContent = b > 0 ? bytes(b) : '—'; });
      row.querySelector('[data-x=keep]').addEventListener('click', async () => {
        try { await send('DELETE', 'HaiMedia/Done/' + id); row.remove(); ui.toast(t(`${d.name} blijft staan`, `${d.name} stays`)); if (!list.children.length) sec.hidden = true; }
        catch (e) { ui.toast(t('Mislukt: ', 'Failed: ') + ui.errorText(e)); }
      });
      row.querySelector('[data-x=delete]').addEventListener('click', async () => {
        const gone = await confirmTitle({ title: { id, name: d.name, isSeries } }, it, data, null);
        if (!gone) return;
        try { await send('DELETE', 'HaiMedia/Done/' + id); } catch (e) { /* the server drops marks of deleted titles anyway */ }
        row.remove(); if (!list.children.length) sec.hidden = true;
      });
      list.appendChild(row);
    }
  }

  function imgUrl(it, h) {
    return it && it.ImageTags && it.ImageTags.Primary ? api().getScaledImageUrl(it.Id, { type: 'Primary', tag: it.ImageTags.Primary, maxHeight: h }) : '';
  }
  const openItem = (id) => { location.hash = '#/details?id=' + id; };

  function itemCard(it, sub) {
    const { h, esc } = ui;
    const url = imgUrl(it, 300);
    const c = h(`<button type="button" class="hm-card"><span class="hm-card__img">${url ? `<img loading="lazy" alt="" src="${esc(url)}">` : `<span class="hm-card__noimg">${esc(it.Name || '')}</span>`}</span>
      <span class="hm-card__title">${esc(it.Name || '')}</span><span class="hm-card__sub">${esc(sub)}</span></button>`);
    c.addEventListener('click', () => openItem(it.Id));
    return c;
  }
  function rowSection(title, kicker, cards, empty) {
    const r = ui.row({ kicker, title });
    if (cards.length) r.fill(cards); else r.scroller.appendChild(ui.h(`<p class="hm-empty">${ui.esc(empty)}</p>`));
    return r;
  }

  function drawRows(body, data) {
    const pop = popular(data.watches).map((p) => ({ p, it: data.titleById.get(p.id) })).filter((x) => x.it);
    body.appendChild(rowSection(t('Populair bij iedereen', 'Popular with everyone'), t('KIJKERS', 'VIEWERS'),
      pop.map(({ p, it }) => itemCard(it, t(`${p.viewers} kijker${p.viewers === 1 ? '' : 's'}`, `${p.viewers} viewer${p.viewers === 1 ? '' : 's'}`))), t('Nog niets gekeken', 'Nothing watched yet')));
    const seen = new Set(data.watches.map((w) => w.titleId));
    const unseen = data.newest.filter((it) => !seen.has(String(it.Id).toLowerCase())).slice(0, 20);
    const now = new Date();
    body.appendChild(rowSection(t('Nog door niemand gezien', 'Not watched by anyone yet'), t('NIEUW', 'NEW'),
      unseen.map((it) => itemCard(it, [it.Type === 'Series' ? t('Serie', 'Show') : t('Film', 'Movie'), parseDate(it.DateCreated) && ago(parseDate(it.DateCreated), now)].filter(Boolean).join(' · '))),
      t('Alles wat nieuw is, is al door iemand gekeken', 'Everything new has been watched by someone')));
  }

  function drawCleanup(sec, data) {
    const { h, esc } = ui;
    const c = data.result;
    sec.innerHTML = '';
    sec.appendChild(h(`<div class="hm-mine-sec__head"><h2 class="hm-row__title"><span class="material-icons" aria-hidden="true">cleaning_services</span>${esc(t('Wat niemand kijkt', 'What nobody watches'))}</h2>
      <button type="button" class="hm-iconbtn" title="${esc(t('Vernieuwen', 'Refresh'))}" aria-label="${esc(t('Vernieuwen', 'Refresh'))}"><span class="material-icons">refresh</span></button></div>`));
    sec.querySelector('.hm-iconbtn').addEventListener('click', async () => { sizes.clear(); sec.innerHTML = ''; sec.appendChild(ui.spinner()); try { drawCleanup(sec, await load(true)); } catch (e) { sec.innerHTML = ''; sec.appendChild(ui.message(ui.errorText(e), 'cloud_off')); } });
    sec.appendChild(ui.chips([{ id: 'never', label: t(`Nooit gekeken · ${c.never.length}`, `Never watched · ${c.never.length}`) }, { id: 'stale', label: t('Lang niet gekeken', 'Not watched in ages') }], state.tab,
      (id) => { state.tab = id; state.shown = 25; drawCleanup(sec, data); }));
    sec.appendChild(h(`<p class="hm-muted hm-cleanup__note">${esc(state.tab === 'stale'
      ? t('Langst geleden door iemand gekeken eerst. Ook half gekeken telt als gekeken.', 'Longest since anyone watched first. Half watched counts as watched.')
      : t(`Door niemand gestart, langst in de bibliotheek eerst (de laatste ${GRACE_DAYS} dagen toegevoegd staat er niet tussen).`, `Started by nobody, longest in the library first (added in the last ${GRACE_DAYS} days is left out).`))}</p>`));
    sec.appendChild(h(`<p class="hm-cleanup__note ${c.withHistory ? 'hm-cleanup__note--on' : 'hm-muted'}">${esc(c.withHistory
      ? t('Met de kijkgeschiedenis van Playback Reporting (echte afspeelsessies van minstens een minuut).', "With Playback Reporting's watch history (real play sessions of at least a minute).")
      : t('Zonder Playback Reporting: alleen de laatste speeldatum die Jellyfin onthoudt.', 'Without Playback Reporting: only the last-played date Jellyfin keeps.'))}</p>`));
    const total = h('<p class="hm-cleanup__total"></p>'); sec.appendChild(total);
    const all = state.tab === 'stale' ? c.stale : c.never;
    const rows = all.slice(0, state.shown);
    const list = h('<div class="hm-cleanup__list"></div>'); sec.appendChild(list);
    if (!rows.length) list.appendChild(h(`<p class="hm-empty">${esc(state.tab === 'stale' ? t('Nog niets gekeken', 'Nothing watched yet') : t('Alles is door iemand gestart', 'Everything was started by someone'))}</p>`));
    const known = new Map();
    const updateTotal = () => { const v = Array.from(known.values()).filter((b) => b > 0); total.textContent = v.length ? t(`Samen ${bytes(v.reduce((a, b) => a + b, 0))} (van de ${v.length} getoond)`, `Together ${bytes(v.reduce((a, b) => a + b, 0))} (of the ${v.length} shown)`) : ''; };
    const now = new Date();
    for (const r of rows) list.appendChild(rowEl(r, data, now, known, updateTotal, sec));
    if (state.shown < all.length) {
      const more = h(`<button type="button" class="hm-btn hm-btn--sm">${esc(t(`Meer tonen (${all.length - state.shown})`, `Show more (${all.length - state.shown})`))}</button>`);
      more.addEventListener('click', () => { state.shown += 25; drawCleanup(sec, data); });
      sec.appendChild(more);
    }
  }

  function rowEl(r, data, now, known, updateTotal, sec) {
    const { h, esc } = ui;
    const it = data.titleById.get(r.title.id);
    const url = imgUrl(it, 160);
    const what = [r.title.isSeries ? t('Serie', 'Show') : t('Film', 'Movie'), r.title.year, r.plays > 0 && t(`${r.plays}× bekeken`, `watched ${r.plays}×`)].filter(Boolean).join(' · ');
    const when = r.lastWatched ? t(`laatst gekeken ${ago(r.lastWatched, now)}`, `last watched ${ago(r.lastWatched, now)}`) + (r.lastBy ? t(` · door ${r.lastBy}`, ` · by ${r.lastBy}`) : '')
      : t(`toegevoegd ${r.title.added ? ago(r.title.added, now) : '?'}`, `added ${r.title.added ? ago(r.title.added, now) : '?'}`);
    const wrap = h('<div class="hm-cleanup__item"></div>');
    const row = h(`<div class="hm-reqcard hm-reqcard--admin">
      <button type="button" class="hm-reqcard__open" aria-label="${esc(r.title.name)}">
        <span class="hm-reqcard__img">${url ? `<img alt="" loading="lazy" src="${esc(url)}">` : ''}</span>
        <span class="hm-reqcard__body"><span class="hm-reqcard__title">${esc(r.title.name)}</span><span class="hm-reqcard__sub">${esc(what)}</span><span class="hm-reqcard__sub">${esc(when)}</span></span></button>
      <span class="hm-reqcard__side"><span class="hm-cleanup__size">…</span><span class="hm-reqcard__actions">
        ${r.seasons.length > 1 ? `<button type="button" class="hm-iconbtn" data-x="seasons" title="${esc(t('Seizoenen', 'Seasons'))}"><span class="material-icons">${state.open.has(r.title.id) ? 'expand_less' : 'expand_more'}</span></button>` : ''}
        <button type="button" class="hm-iconbtn hm-cleanup__del" data-x="delete" title="${esc(t('Verwijderen', 'Delete'))}"><span class="material-icons">delete_outline</span></button></span></span></div>`);
    wrap.appendChild(row);
    row.querySelector('.hm-reqcard__open').addEventListener('click', () => openItem(it ? it.Id : r.title.id));
    const sizeEl = row.querySelector('.hm-cleanup__size');
    queued(() => sizeOf(it ? it.Id : r.title.id, !r.title.isSeries)).then((b) => { sizeEl.textContent = b > 0 ? bytes(b) : '—'; known.set(r.title.id, b); updateTotal(); });
    row.querySelector('[data-x=delete]').addEventListener('click', () => confirmTitle(r, it, data, sec));
    const sBtn = row.querySelector('[data-x=seasons]');
    if (sBtn) sBtn.addEventListener('click', () => { if (state.open.has(r.title.id)) state.open.delete(r.title.id); else state.open.add(r.title.id); wrap.replaceWith(rowEl(r, data, now, known, updateTotal, sec)); });
    if (state.open.has(r.title.id)) {
      const box = h('<div class="hm-cleanup__seasons"></div>');
      for (const se of r.seasons) {
        const sr = h(`<div class="hm-cleanup__season"><div><div class="hm-cleanup__sname">${esc(t(`Seizoen ${se.number}`, `Season ${se.number}`))}</div>
          <div class="hm-reqcard__sub ${se.lastWatched ? '' : 'hm-cleanup__never'}">${esc(se.lastWatched ? t(`laatst gekeken ${ago(se.lastWatched, now)}`, `last watched ${ago(se.lastWatched, now)}`) + (se.lastBy ? t(` · door ${se.lastBy}`, ` · by ${se.lastBy}`) : '') : t('nooit gekeken', 'never watched'))}</div></div>
          <span class="hm-cleanup__size">…</span><button type="button" class="hm-iconbtn hm-cleanup__del" title="${esc(t(`Seizoen ${se.number} verwijderen`, `Delete season ${se.number}`))}"><span class="material-icons">delete_outline</span></button></div>`);
        const se1 = sr.querySelector('.hm-cleanup__size');
        queued(() => sizeOf(se.id, false)).then((b) => { se1.textContent = b > 0 ? bytes(b) : '—'; });
        sr.querySelector('.hm-cleanup__del').addEventListener('click', () => confirmSeason(r, se, it, data, sec));
        box.appendChild(sr);
      }
      wrap.appendChild(box);
    }
    return wrap;
  }

  /** A small confirm dialog; [extra] = optional checkbox { label, sub, checked } → resolves { ok, checked }. */
  function confirmDialog(title, text, okLabel, extra) {
    const { h, esc } = ui;
    return new Promise((resolve) => {
      const dlg = h(`<div class="hm-dialog" role="dialog" aria-modal="true" aria-label="${esc(title)}"><div class="hm-dialog__card">
        <h2 class="hm-row__title">${esc(title)}</h2><p class="hm-muted" style="white-space:pre-line">${esc(text)}</p>
        ${extra ? `<label class="hm-check"><input type="checkbox" ${extra.checked ? 'checked' : ''}><span>${esc(extra.label)}</span><small>${esc(extra.sub || '')}</small></label>` : ''}
        <div class="hm-dialog__actions"><button type="button" class="hm-btn hm-btn--ghost" data-x="cancel">${esc(t('Annuleren', 'Cancel'))}</button>
        <button type="button" class="hm-btn hm-btn--primary hm-cleanup__danger" data-x="ok">${esc(okLabel)}</button></div></div></div>`);
      const close = (ok) => { dlg.remove(); document.removeEventListener('keydown', onKey); resolve({ ok, checked: extra ? dlg.querySelector('.hm-check input').checked : false }); };
      const onKey = (e) => { if (e.key === 'Escape') close(false); };
      document.addEventListener('keydown', onKey);
      dlg.addEventListener('click', (e) => { if (e.target === dlg) close(false); });
      dlg.querySelector('[data-x=cancel]').addEventListener('click', () => close(false));
      dlg.querySelector('[data-x=ok]').addEventListener('click', () => close(true));
      document.body.appendChild(dlg);
      dlg.querySelector('[data-x=cancel]').focus();
    });
  }

  async function confirmTitle(r, it, data, sec) {
    const tmdb = it && provider(it, 'Tmdb');
    const canArr = !!(root.HaiMedia.config && root.HaiMedia.config.seerrEnabled && tmdb);
    const a = await confirmDialog(t(`${r.title.name} verwijderen?`, `Delete ${r.title.name}?`),
      t('De titel en het bestand worden van de server verwijderd. Dit kan niet ongedaan worden gemaakt.', "The title and its file are deleted from the server. This can't be undone."),
      t('Verwijderen', 'Delete'), canArr ? { label: t('Ook uit Radarr/Sonarr halen', 'Also remove from Radarr/Sonarr'), sub: t('Via Jellyseerr, zodat het niet opnieuw gedownload wordt', "Through Jellyseerr, so it isn't downloaded again"), checked: true } : null);
    if (!a.ok) return false;
    try { await send('DELETE', 'Items/' + (it ? it.Id : r.title.id)); } catch (e) { ui.toast(t('Mislukt: ', 'Failed: ') + ui.errorText(e)); return false; }
    let note = t('Verwijderd uit Jellyfin.', 'Deleted from Jellyfin.');
    if (canArr && a.checked) note += ' ' + await removeEverywhere(r.title.isSeries ? 'tv' : 'movie', tmdb);
    ui.toast(note);
    const fresh = await load(true);
    const cleanup = sec || document.querySelector('.hm-cleanup .hm-mine-sec:not(.hm-done-list)');
    if (cleanup) drawCleanup(cleanup, fresh);
    return true;
  }

  /** Jellyseerr: out of Radarr/Sonarr (files too), then clear Seerr's own data for it. Returns a short line. */
  async function removeEverywhere(type, tmdb) {
    const HM = root.HaiMedia;
    let info;
    try { info = await HM.seerr(`${type}/${tmdb}`); } catch (e) { return t('Jellyseerr niet bereikbaar: kijk zelf in Radarr/Sonarr.', 'Jellyseerr not reachable: check Radarr/Sonarr yourself.'); }
    const id = info && info.mediaInfo && info.mediaInfo.id;
    if (!id) return t('Jellyseerr kent deze titel niet: kijk zelf in Radarr/Sonarr.', "Jellyseerr doesn't know this title: check Radarr/Sonarr yourself.");
    let fromArr = true;
    try { await HM.seerr(`media/${id}/file`, { method: 'DELETE' }); } catch (e) {
      if (e && e.status === 403) return t('Je Jellyseerr-account mag dit niet (beheerrechten nodig).', "Your Jellyseerr account isn't allowed to (needs manage rights).");
      fromArr = false;
    }
    try { await HM.seerr(`media/${id}`, { method: 'DELETE' }); } catch (e) { /* data stays: harmless */ }
    return fromArr ? t('Ook uit Radarr/Sonarr gehaald.', 'Also removed from Radarr/Sonarr.') : t('Niet gevonden in Radarr/Sonarr.', 'Not found in Radarr/Sonarr.');
  }

  async function confirmSeason(r, se, it, data, sec) {
    const a = await confirmDialog(t(`Seizoen ${se.number} van ${r.title.name} verwijderen?`, `Delete season ${se.number} of ${r.title.name}?`),
      t('De bestanden van dit seizoen worden van de server verwijderd. Dit kan niet ongedaan worden gemaakt.', "This season's files are deleted from the server. This can't be undone.") + '\n\n' +
      (data.sonarr ? t('Sonarr volgt dit seizoen daarna niet meer, zodat het niet opnieuw gedownload wordt.', "Sonarr then stops following this season, so it isn't downloaded again.")
        : t('Let op: Sonarr is niet gekoppeld in de Hai Media-plugin. Zet het seizoen daar zelf op niet volgen, anders downloadt Sonarr het opnieuw.', "Note: Sonarr isn't linked in the Hai Media plugin. Unmonitor the season there yourself, or Sonarr downloads it again.")),
      t('Verwijderen', 'Delete'));
    if (!a.ok) return;
    try { await send('DELETE', 'Items/' + se.id); } catch (e) { ui.toast(t('Mislukt: ', 'Failed: ') + ui.errorText(e)); return; }
    const tvdb = it && parseInt(provider(it, 'Tvdb'), 10);
    let note;
    if (!data.sonarr) note = t(`Seizoen ${se.number} verwijderd. Sonarr is niet gekoppeld: zet het daar zelf op niet volgen.`, `Season ${se.number} deleted. Sonarr isn't linked: unmonitor it there yourself.`);
    else if (!tvdb) note = t(`Seizoen ${se.number} verwijderd. Geen TVDB-nummer bekend: zet het in Sonarr zelf op niet volgen.`, `Season ${se.number} deleted. No TVDB id known: unmonitor it in Sonarr yourself.`);
    else {
      try { await send('POST', 'HaiMedia/Arr/Sonarr/UnmonitorSeason', { tvdbId: tvdb, season: se.number }); note = t(`Seizoen ${se.number} verwijderd en Sonarr volgt het niet meer.`, `Season ${se.number} deleted and Sonarr no longer follows it.`); }
      catch (e) { note = t(`Seizoen ${se.number} verwijderd, maar Sonarr: `, `Season ${se.number} deleted, but Sonarr: `) + ui.errorText(e); }
    }
    ui.toast(note);
    sizes.delete(se.id); sizes.delete(it ? it.Id : r.title.id);
    drawCleanup(sec, await load(true));
  }

  whenReady(() => loadDeps().then(() => {
    const HM = root.HaiMedia;
    S = root.HmSeerr; ui = S.ui; t = HM.t.bind(HM);
    HM.registerPage({ id: 'cleanup', title: t('Opruimen', 'Clean up'), icon: 'cleaning_services', order: 30, admin: true, render });
  }).catch((e) => console.error('[HaiMedia] cleanup: could not load', e)));
})(typeof window !== 'undefined' ? window : globalThis);
