/*
 * Hai Media for Web — Requests page (#/haimedia?page=requests). Port of the app's Aanvragen tab: search, personal rows,
 * network tiles with themed network pages (Netflix Top 10), genre/studio grids with sort chips, and a title page.
 * Needs hm-seerr.js (+ hm-features.css), loaded next to this file when missing. All Seerr calls via HaiMedia.seerr(). GPL-3.0.
 */
(function () {
  'use strict';
  const BASE = (document.currentScript && document.currentScript.src || '').replace(/[^/]*$/, '');

  // --- dependency loader (shared pattern in hm-requests/hm-home/hm-logbook) ----------------------------------------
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
    if (window.HaiMedia && window.HaiMedia.config) f();
    else document.addEventListener('haimedia:ready', f, { once: true });
  }

  let S, ui, t;
  let lastQuery = '';

  whenReady(() => loadDeps().then(() => {
    const HM = window.HaiMedia;
    S = window.HmSeerr; ui = S.ui; t = HM.t.bind(HM);
    const f = (HM.config && HM.config.features) || {};
    if (f.requests === false || !HM.config.seerrEnabled) return;
    HM.registerPage({ id: 'requests', title: t('Aanvragen', 'Requests'), icon: 'add_circle_outline', order: 10, render });
    startAvailableWatch();
  }).catch((e) => console.error('[HaiMedia] requests: could not load', e)));

  function render(container, params) {
    params = params || {};
    container.innerHTML = '';
    const page = ui.h('<div class="hm-page hm-req"></div>');
    container.appendChild(page);
    if (params.view === 'title' && (params.type === 'movie' || params.type === 'tv') && Number(params.id) > 0) return renderTitle(page, params.type, Number(params.id));
    if (params.view === 'mine') return renderMine(page, params.rtab || params.tab || 'all');
    if (params.view === 'all') return renderAll(page, params.atab || 'all', params.who || '');
    if (params.view === 'browse') {
      const src = S.decodeSource(params.src);
      if (src) return renderBrowse(page, src, params.title || '');
    }
    return renderExplore(page);
  }

  /** Is the signed-in Jellyfin user an administrator? (per user: a shared TV can switch profiles) */
  const adminCache = new Map();
  function isAdmin() {
    const a = window.ApiClient, uid = a && a.getCurrentUserId && a.getCurrentUserId();
    if (!uid) return Promise.resolve(false);
    if (!adminCache.has(uid)) {
      adminCache.set(uid, Promise.resolve(a.getCurrentUser ? a.getCurrentUser() : null)
        .then((u) => !!(u && u.Policy && u.Policy.IsAdministrator)).catch(() => false));
    }
    return adminCache.get(uid);
  }

  /** Tabs at the top of the Requests page: Discover · My requests (· All requests for admins). */
  function pageTabs(active) {
    const box = ui.h('<div class="hm-pagetabs"></div>');
    const draw = (admin) => {
      const list = [{ id: 'discover', label: t('Ontdekken', 'Discover') }, { id: 'mine', label: t('Mijn aanvragen', 'My requests') }];
      if (admin) list.push({ id: 'all', label: t('Alle aanvragen', 'All requests') });
      box.innerHTML = '';
      box.appendChild(ui.chips(list, active, (id) => {
        if (id === active) return;
        if (id === 'mine') HaiMedia.navigate('requests', { view: 'mine' });
        else if (id === 'all') HaiMedia.navigate('requests', { view: 'all' });
        else HaiMedia.navigate('requests', {});
      }, 'hm-chips--tabs'));
    };
    draw(active === 'all');
    isAdmin().then((admin) => { if (admin !== (active === 'all')) draw(admin); });
    return box;
  }

  // =================================================================================================================
  // All requests (admins): everyone's requests with requester, status and actions (approve / decline / retry)
  function renderAll(page, tab, who) {
    const { h, esc } = ui;
    page.appendChild(h(`<header class="hm-head"><div class="hm-kicker">${esc(t('BEHEER', 'ADMIN'))}</div>
      <h1 class="hm-h1">${esc(t('Aanvragen', 'Requests'))}</h1></header>`));
    page.appendChild(pageTabs('all'));
    const sec = h(`<section class="hm-mine-sec"><div class="hm-mine-sec__head"><h2 class="hm-row__title"><span class="material-icons" aria-hidden="true">admin_panel_settings</span>${esc(t('Alle aanvragen', 'All requests'))}</h2>
      <button type="button" class="hm-iconbtn" title="${esc(t('Vernieuwen', 'Refresh'))}" aria-label="${esc(t('Vernieuwen', 'Refresh'))}"><span class="material-icons">refresh</span></button></div>
      <div class="hm-admin-summary"></div><div class="hm-mine-tabs"></div><div class="hm-admin-who"></div><div class="hm-reqcard-list"></div></section>`);
    page.appendChild(sec);
    const list = sec.querySelector('.hm-reqcard-list');
    let reqs = [], details = new Map(), cur = S.ADMIN_TABS.includes(tab) ? tab : 'all', person = who || '';
    const today = S.todayIso();
    const fmtDate = (iso) => { try { return new Date(iso).toLocaleDateString(HaiMedia.lang === 'nl' ? 'nl-NL' : 'en-GB', { day: 'numeric', month: 'short', year: 'numeric' }); } catch (_) { return ''; } };
    const info = (r) => details.get(`${r.type}/${r.tmdbId}`);
    const bucket = (r) => { const d = info(r); return S.requestBucket(r, d && (d.date || null), today); };
    const setParam = (k, v) => {
      let hsh = location.hash.replace(new RegExp(`([?&])${k}=[^&]*`), '$1').replace(/[?&]+$/, '').replace('?&', '?');
      if (v) hsh += (hsh.includes('?') ? '&' : '?') + `${k}=${encodeURIComponent(v)}`;
      history.replaceState(null, '', hsh);
    };
    const byPerson = (r) => !person || String(r.requestedById) === person;

    function drawSummary() {
      const box = sec.querySelector('.hm-admin-summary'); box.innerHTML = '';
      const n = (b) => reqs.filter((r) => bucket(r) === b).length;
      const pending = n('pending'), failed = n('failed'), dl = S.activeDownloads(reqs).length;
      const stat = (num, label, act, go) => { const el = h(`<button type="button" class="hm-admin-stat${act ? ' hm-admin-stat--act' : ''}"><span class="hm-admin-stat__n">${num}</span><span>${esc(label)}</span></button>`); el.addEventListener('click', () => { cur = go; setParam('atab', go); drawList(); }); return el; };
      box.appendChild(stat(pending, t('wachten op goedkeuring', 'waiting for approval'), pending > 0, 'pending'));
      box.appendChild(stat(dl, t('aan het downloaden', 'downloading'), false, 'processing'));
      box.appendChild(stat(failed, t('mislukt', 'failed'), failed > 0, 'failed'));
      box.appendChild(stat(reqs.length, t('totaal', 'in total'), false, 'all'));
    }
    function drawTabs() {
      const box = sec.querySelector('.hm-mine-tabs'); box.innerHTML = '';
      const counts = {}; for (const r of reqs) if (byPerson(r)) for (const tb of S.ADMIN_TABS) if (S.inAdminTab(tb, bucket(r))) counts[tb] = (counts[tb] || 0) + 1;
      box.appendChild(ui.chips(S.ADMIN_TABS.filter((id) => id === 'all' || counts[id] || id === cur).map((id) => ({ id, label: `${S.adminTabLabel(id)}${counts[id] ? ' · ' + counts[id] : ''}` })), cur, (id) => {
        cur = id; setParam('atab', id === 'all' ? '' : id); drawList();
      }));
      const whoBox = sec.querySelector('.hm-admin-who'); whoBox.innerHTML = '';
      const people = new Map(); for (const r of reqs) if (r.requestedById) { const p = people.get(r.requestedById) || { name: r.requestedBy || '?', n: 0 }; p.n++; people.set(r.requestedById, p); }
      if (people.size > 1) {
        const opts = [{ id: '', label: t('Iedereen', 'Everyone') }].concat([...people.entries()].sort((a, b) => b[1].n - a[1].n).map(([id, p]) => ({ id: String(id), label: `${p.name} · ${p.n}` })));
        whoBox.appendChild(ui.chips(opts, person, (id) => { person = id; setParam('who', id); drawList(); }));
      }
    }
    function act(r, action, btn) {
      const card = btn.closest('.hm-reqcard');
      card.querySelectorAll('button').forEach((b) => { b.disabled = true; });
      btn.classList.add('hm-busy');
      S.data.manage(r.id, action).then(() => {
        ui.toast(action === 'approve' ? t('Goedgekeurd', 'Approved') : action === 'decline' ? t('Afgewezen', 'Declined') : t('Opnieuw geprobeerd', 'Retried'));
        return load(false);
      }).catch((e) => {
        card.querySelectorAll('button').forEach((b) => { b.disabled = false; }); btn.classList.remove('hm-busy');
        ui.toast(ui.errorText(e));
      });
    }
    function drawList() {
      drawSummary(); drawTabs();
      list.innerHTML = '';
      const shown = reqs.filter((r) => byPerson(r) && S.inAdminTab(cur, bucket(r)));
      if (!shown.length) { list.appendChild(h(`<p class="hm-empty">${esc(reqs.length ? t('Niets in deze categorie.', 'Nothing in this category.') : t('Nog geen aanvragen.', 'No requests yet.'))}</p>`)); return; }
      for (const r of shown) {
        const di = info(r), b = bucket(r);
        const title = di ? di.result.title : `${r.type === 'tv' ? t('Serie', 'Show') : t('Film', 'Movie')} ${r.tmdbId}`;
        const what = [di && di.result.year, r.type === 'tv' ? (r.seasons.length ? t(`Seizoen ${r.seasons.join(', ')}`, `Season ${r.seasons.join(', ')}`) : t('Serie', 'Show')) : t('Film', 'Movie'), r.is4k && '4K'].filter(Boolean).join(' · ');
        const whoLine = [r.requestedBy && t(`door ${r.requestedBy}`, `by ${r.requestedBy}`), r.createdAt && fmtDate(r.createdAt),
          r.modifiedBy && (r.status === S.ReqStatus.APPROVED || r.status === S.ReqStatus.DECLINED) && t(`${r.status === S.ReqStatus.DECLINED ? 'afgewezen' : 'goedgekeurd'} door ${r.modifiedBy}`, `${r.status === S.ReqStatus.DECLINED ? 'declined' : 'approved'} by ${r.modifiedBy}`)].filter(Boolean).join(' · ');
        const dlx = r.downloads[0];
        const btns = b === 'pending'
          ? `<button type="button" class="hm-btn hm-btn--sm hm-btn--primary" data-act="approve"><span class="material-icons" aria-hidden="true">check</span>${esc(t('Goedkeuren', 'Approve'))}</button>
             <button type="button" class="hm-btn hm-btn--sm" data-act="decline"><span class="material-icons" aria-hidden="true">close</span>${esc(t('Afwijzen', 'Decline'))}</button>`
          : b === 'failed' ? `<button type="button" class="hm-btn hm-btn--sm" data-act="retry"><span class="material-icons" aria-hidden="true">refresh</span>${esc(t('Opnieuw', 'Retry'))}</button>` : '';
        const card = h(`<div class="hm-reqcard hm-reqcard--admin">
          <button type="button" class="hm-reqcard__open" aria-label="${esc(title)}">
            <span class="hm-reqcard__img">${di && S.poster(di.result.posterPath, 'w154') ? `<img alt="" loading="lazy" src="${esc(S.poster(di.result.posterPath, 'w154'))}">` : ''}</span>
            <span class="hm-reqcard__body"><span class="hm-reqcard__title">${esc(title)}</span><span class="hm-reqcard__sub">${esc(what)}</span><span class="hm-reqcard__sub">${esc(whoLine)}</span>
              ${dlx ? `<span class="hm-dl__bar"><span style="width:${Math.round(dlx.progress * 100)}%"></span></span><span class="hm-reqcard__sub">${Math.round(dlx.progress * 100)}%${dlx.timeLeft ? ' · ' + esc(t(`nog ${dlx.timeLeft}`, `${dlx.timeLeft} left`)) : ''}</span>` : ''}</span></button>
          <span class="hm-reqcard__side"><span class="hm-pill hm-pill--${b}">${esc(S.bucketLabel(b))}</span>${btns ? `<span class="hm-reqcard__actions">${btns}</span>` : ''}</span></div>`);
        card.querySelector('.hm-reqcard__open').addEventListener('click', () => { if (di) ui.openTitle(di.result); });
        card.querySelectorAll('[data-act]').forEach((btn) => btn.addEventListener('click', () => act(r, btn.dataset.act, btn)));
        list.appendChild(card);
      }
    }
    function load(first) {
      if (first) { list.innerHTML = ''; list.appendChild(ui.spinner()); }
      return S.data.requests(200).then((r) => {
        reqs = r;
        const need = reqs.filter((x) => !details.has(`${x.type}/${x.tmdbId}`));
        const lim = S.gate(4);
        return Promise.all(need.map((x) => lim(() => S.data.details(x.type, x.tmdbId).then((d) => details.set(`${x.type}/${x.tmdbId}`, d)).catch(() => {}))));
      }).then(drawList).catch((e) => { list.innerHTML = ''; list.appendChild(ui.message(ui.errorText(e), 'cloud_off')); });
    }
    sec.querySelector('.hm-iconbtn').addEventListener('click', () => load(false));
    isAdmin().then((admin) => {
      if (!admin) { list.innerHTML = ''; list.appendChild(ui.message(t('Alleen voor beheerders.', 'Administrators only.'), 'lock')); return; }
      load(true);
      const timer = setInterval(() => { if (!page.isConnected) { clearInterval(timer); return; } if (!document.hidden) load(false); }, 30000);
    });
  }

  // =================================================================================================================
  // Report an issue with an available title (Jellyseerr "issue"): season (shows), what's wrong, explanation
  function reportIssue(r, title, di) {
    const { h, esc } = ui;
    const seasons = r.type === 'tv' ? ((di && di.seasons && di.seasons.map((x) => x.number).filter((n) => n > 0)) || r.seasons) : [];
    const dlg = h(`<div class="hm-dialog" role="dialog" aria-modal="true" aria-label="${esc(t('Probleem melden', 'Report an issue'))}"><div class="hm-dialog__card hm-issue">
      <div class="hm-kicker">${esc(t('PROBLEEM MELDEN', 'REPORT AN ISSUE'))}</div><h2 class="hm-row__title">${esc(title)}</h2>
      ${seasons.length ? `<label class="hm-issue__label">${esc(t('Welk seizoen?', 'Which season?'))}<select class="hm-issue__season"><option value="0">${esc(t('Alle seizoenen', 'All seasons'))}</option>${seasons.map((n) => `<option value="${n}">${esc(t(`Seizoen ${n}`, `Season ${n}`))}</option>`).join('')}</select></label>` : ''}
      <div class="hm-issue__label">${esc(t('Wat is er mis?', "What's wrong?"))}</div>
      <div class="hm-issue__types">${S.ISSUE_TYPES.map((x) => `<label class="hm-check"><input type="radio" name="hm-issue-type" value="${x.id}"><span>${esc(t(x.nl, x.en))}</span></label>`).join('')}</div>
      <label class="hm-issue__label">${esc(t('Uitleg', 'Explanation'))}<textarea class="hm-issue__text" rows="4" placeholder="${esc(t('Bijvoorbeeld: geen geluid vanaf aflevering 3, of de ondertitels lopen achter.', 'For example: no sound from episode 3 on, or the subtitles are out of sync.'))}"></textarea></label>
      <div class="hm-dialog__actions"><button type="button" class="hm-btn hm-btn--ghost" data-x="cancel">${esc(t('Annuleren', 'Cancel'))}</button>
      <button type="button" class="hm-btn hm-btn--primary" data-x="ok">${esc(t('Versturen', 'Send'))}</button></div></div></div>`);
    const close = () => { dlg.remove(); document.removeEventListener('keydown', onKey); };
    const onKey = (e) => { if (e.key === 'Escape') close(); };
    document.addEventListener('keydown', onKey);
    dlg.addEventListener('click', (e) => { if (e.target === dlg) close(); });
    dlg.querySelector('[data-x=cancel]').addEventListener('click', close);
    dlg.querySelector('[data-x=ok]').addEventListener('click', (e) => {
      const kind = (dlg.querySelector('input[name=hm-issue-type]:checked') || {}).value;
      const text = dlg.querySelector('.hm-issue__text').value.trim();
      if (!kind) { ui.toast(t('Kies wat er mis is', "Pick what's wrong")); return; }
      if (text.length < 3) { ui.toast(t('Schrijf kort wat er mis is', "Write briefly what's wrong")); return; }
      const season = seasons.length ? Number(dlg.querySelector('.hm-issue__season').value) : 0;
      const btn = e.currentTarget; btn.disabled = true;
      S.data.reportIssue(r.mediaId, kind, text, season).then(() => { close(); ui.toast(t('Gemeld, de beheerder kijkt ernaar', 'Reported, the admin will look into it')); })
        .catch((err) => { btn.disabled = false; ui.toast(err && err.status === 403 ? t('Je account mag geen problemen melden', "Your account isn't allowed to report issues") : ui.errorText(err)); });
    });
    document.body.appendChild(dlg);
    const first = dlg.querySelector('input[name=hm-issue-type]'); if (first) first.focus();
  }

  // =================================================================================================================
  // My requests: downloads in progress + every request with its status (refreshes itself while open)
  // --- "Staat klaar": melding bij je volgende bezoek + stip op het tabblad Aanvragen -------------------------------
  // Per Jellyfin user in localStorage: hm-req-seen:<uid> = announced "id:status" (absent = first visit: just remember),
  // hm-req-new:<uid> = announced but My requests not opened since (the dot). Checked on load, every 10 min and when the
  // tab becomes visible again. Only the user's own requests (admins get everyone's from Seerr: filtered by auth/me).
  const store = {
    get(k) { try { const v = localStorage.getItem(k); return v ? JSON.parse(v) : null; } catch (e) { return null; } },
    set(k, v) { try { localStorage.setItem(k, JSON.stringify(v)); } catch (e) { /* private mode */ } },
  };
  const uid = () => { const a = window.ApiClient; return (a && a.getCurrentUserId && a.getCurrentUserId()) || ''; };
  let availBusy = false, lastAvail = 0;
  function startAvailableWatch() {
    const run = () => { if (Date.now() - lastAvail > 60 * 1000) checkAvailable(); };
    setTimeout(run, 4000);
    setInterval(run, 10 * 60 * 1000);
    document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') run(); });
    window.addEventListener('hashchange', () => setTimeout(markDot, 300));
  }
  function checkAvailable() {
    const id = uid();
    if (!id || availBusy) return;
    availBusy = true; lastAvail = Date.now();
    Promise.all([S.data.requests(50), S.data.me().catch(() => null)]).then(([reqs, me]) => {
      if (uid() !== id) return;
      const mine = me && me.id != null ? reqs.filter((r) => r.requestedById == null || r.requestedById === Number(me.id)) : reqs;
      const seenList = store.get('hm-req-seen:' + id);
      const fresh = S.newlyAvailable(new Set(seenList || []), mine);
      store.set('hm-req-seen:' + id, (seenList || []).concat(fresh.map(S.availKey)).slice(-500));
      if (!seenList || !fresh.length) return;   // first visit: only remember what's already there
      store.set('hm-req-new:' + id, (store.get('hm-req-new:' + id) || []).concat(fresh.map((r) => r.id)));
      markDot();
      showAvailable(fresh);
    }).catch(() => { /* Seerr unreachable: try again later */ }).then(() => { availBusy = false; });
  }
  function markDot() {
    const id = uid(); if (!id) return;
    const onMine = /[?&]hm=requests\b/.test(location.hash) && /[?&]view=mine\b/.test(location.hash);
    if (onMine) store.set('hm-req-new:' + id, []);
    const n = (store.get('hm-req-new:' + id) || []).length;
    // TV header tab, desktop header link and drawer entry (all carry data-hm-page="requests" or .hm-tab-req)
    document.querySelectorAll('.skinHeader .hm-tab-req, [data-hm-page="requests"]').forEach((el) => el.classList.toggle('hm-tab-new', n > 0));
    document.querySelectorAll('.hm-chip[data-id="mine"]').forEach((c) => c.classList.toggle('hm-tab-new', n > 0));
  }
  function showAvailable(list) {
    const { h, esc } = ui;
    document.querySelector('.hm-avail')?.remove();
    const box = h(`<div class="hm-avail" role="status"><div class="hm-avail__head"><span class="material-icons" aria-hidden="true">celebration</span>
      <b>${esc(list.length === 1 ? t('Je aanvraag staat klaar', 'Your request is ready') : t(`${list.length} aanvragen staan klaar`, `${list.length} requests are ready`))}</b>
      <button type="button" class="hm-iconbtn hm-avail__x" title="${esc(t('Sluiten', 'Close'))}" aria-label="${esc(t('Sluiten', 'Close'))}"><span class="material-icons">close</span></button></div>
      <div class="hm-avail__list"></div>
      <button type="button" class="hm-avail__all">${esc(t('Bekijk in Mijn aanvragen', 'View in My requests'))}</button></div>`);
    const ul = box.querySelector('.hm-avail__list');
    list.slice(0, 3).forEach((r) => {
      const b = h(`<button type="button" class="hm-avail__item"><span class="hm-avail__t">…</span><small>${esc(r.mediaStatus === S.Status.PARTIAL ? t('Deels beschikbaar', 'Partly available') : t('Beschikbaar', 'Available'))}</small></button>`);
      S.data.rawTitle(r.type, r.tmdbId).then((o) => { b.querySelector('.hm-avail__t').textContent = (o && (o.title || o.name)) || t('Je aanvraag', 'Your request'); })
        .catch(() => { b.querySelector('.hm-avail__t').textContent = t('Je aanvraag', 'Your request'); });
      b.addEventListener('click', () => { box.remove(); if (r.jellyfinId) ui.openInJellyfin(r.jellyfinId); else HaiMedia.navigate('requests', { view: 'mine', rtab: 'available' }); });
      ul.appendChild(b);
    });
    box.querySelector('.hm-avail__x').addEventListener('click', () => box.remove());
    box.querySelector('.hm-avail__all').addEventListener('click', () => { box.remove(); HaiMedia.navigate('requests', { view: 'mine', rtab: 'available' }); });
    document.body.appendChild(box);
  }

  function renderMine(page, tab) {
    const { h, esc } = ui;
    setTimeout(markDot, 0);
    page.appendChild(h(`<header class="hm-head"><div class="hm-kicker">${esc(t('JELLYSEERR', 'JELLYSEERR'))}</div>
      <h1 class="hm-h1">${esc(t('Aanvragen', 'Requests'))}</h1></header>`));
    page.appendChild(pageTabs('mine'));

    const dl = h(`<section class="hm-mine-sec"><div class="hm-mine-sec__head"><h2 class="hm-row__title"><span class="material-icons" aria-hidden="true">download</span>${esc(t('Downloads', 'Downloads'))}</h2>
      <button type="button" class="hm-iconbtn" title="${esc(t('Vernieuwen', 'Refresh'))}" aria-label="${esc(t('Vernieuwen', 'Refresh'))}"><span class="material-icons">refresh</span></button></div>
      <div class="hm-dl-list"></div></section>`);
    const reqSec = h(`<section class="hm-mine-sec"><div class="hm-mine-sec__head"><h2 class="hm-row__title"><span class="material-icons" aria-hidden="true">playlist_add_check</span>${esc(t('Aanvragen', 'Requests'))}</h2></div>
      <div class="hm-mine-tabs"></div><div class="hm-reqcard-list"></div></section>`);
    page.appendChild(dl); page.appendChild(reqSec);
    const dlList = dl.querySelector('.hm-dl-list'), list = reqSec.querySelector('.hm-reqcard-list');
    let reqs = [], details = new Map(), cur = S.REQUEST_TABS.includes(tab) ? tab : 'all';
    const today = S.todayIso();

    const fmtDate = (iso) => { try { return new Date(iso).toLocaleDateString(HaiMedia.lang === 'nl' ? 'nl-NL' : 'en-GB', { day: 'numeric', month: 'short', year: 'numeric' }); } catch (_) { return ''; } };
    const info = (r) => details.get(`${r.type}/${r.tmdbId}`);
    const bucket = (r) => { const d = info(r); return S.requestBucket(r, d && (d.date || null), today); };

    function drawTabs() {
      const box = reqSec.querySelector('.hm-mine-tabs'); box.innerHTML = '';
      const counts = {}; for (const r of reqs) for (const tb of S.REQUEST_TABS) if (S.inTab(tb, bucket(r))) counts[tb] = (counts[tb] || 0) + 1;
      box.appendChild(ui.chips(S.REQUEST_TABS.map((id) => ({ id, label: `${S.requestTabLabel(id)}${counts[id] ? ' · ' + counts[id] : ''}` })), cur, (id) => {
        cur = id; history.replaceState(null, '', location.hash.replace(/([?&])rtab=[^&]*/, '').replace(/$/, `&rtab=${id}`).replace('?&', '?'));
        drawList();
      }));
    }
    function drawDownloads() {
      dlList.innerHTML = '';
      const act = S.activeDownloads(reqs);
      if (!act.length) { dlList.appendChild(h(`<p class="hm-empty">${esc(t('Er wordt nu niets gedownload.', 'No active downloads.'))}</p>`)); return; }
      for (const { req, d } of act) {
        const di = info(req), title = di ? di.result.title : d.title;
        const pct = Math.round(d.progress * 100);
        const row = h(`<button type="button" class="hm-dl">
          <span class="hm-dl__img">${di && S.poster(di.result.posterPath, 'w154') ? `<img alt="" loading="lazy" src="${esc(S.poster(di.result.posterPath, 'w154'))}">` : ''}</span>
          <span class="hm-dl__body"><span class="hm-dl__title">${esc(title)}${d.episode ? ` <span class="hm-dl__ep">${esc(d.episode)}</span>` : ''}</span>
            <span class="hm-dl__bar"><span style="width:${pct}%"></span></span>
            <span class="hm-dl__meta">${pct}%${d.timeLeft ? ' · ' + esc(t(`nog ${d.timeLeft}`, `${d.timeLeft} left`)) : ''}${req.is4k ? ' · 4K' : ''}</span></span></button>`);
        if (di) row.addEventListener('click', () => ui.openTitle(di.result));
        dlList.appendChild(row);
      }
    }
    function drawList() {
      drawTabs();
      list.innerHTML = '';
      const shown = reqs.filter((r) => S.inTab(cur, bucket(r)));
      if (!shown.length) { list.appendChild(h(`<p class="hm-empty">${esc(reqs.length ? t('Niets in deze categorie.', 'Nothing in this category.') : t('Je hebt nog niets aangevraagd.', "You haven't requested anything yet."))}</p>`)); return; }
      for (const r of shown) {
        const di = info(r), b = bucket(r);
        const title = di ? di.result.title : `${r.type === 'tv' ? t('Serie', 'Show') : t('Film', 'Movie')} ${r.tmdbId}`;
        const sub = [di && di.result.year, r.type === 'tv' ? (r.seasons.length ? t(`Seizoen ${r.seasons.join(', ')}`, `Season ${r.seasons.join(', ')}`) : t('Serie', 'Show')) : t('Film', 'Movie'),
          r.createdAt && t(`aangevraagd ${fmtDate(r.createdAt)}`, `requested ${fmtDate(r.createdAt)}`), r.requestedBy && t(`door ${r.requestedBy}`, `by ${r.requestedBy}`)].filter(Boolean).join(' · ');
        const dlx = r.downloads[0];
        const canReport = r.mediaId > 0 && (b === 'available' || b === 'partial');
        const card = h(`<div class="hm-reqcard hm-reqcard--admin">
          <button type="button" class="hm-reqcard__open" aria-label="${esc(title)}">
          <span class="hm-reqcard__img">${di && S.poster(di.result.posterPath, 'w154') ? `<img alt="" loading="lazy" src="${esc(S.poster(di.result.posterPath, 'w154'))}">` : ''}</span>
          <span class="hm-reqcard__body"><span class="hm-reqcard__title">${esc(title)}</span><span class="hm-reqcard__sub">${esc(sub)}</span>
            ${dlx ? `<span class="hm-dl__bar"><span style="width:${Math.round(dlx.progress * 100)}%"></span></span>` : ''}</span></button>
          <span class="hm-reqcard__side"><span class="hm-pill hm-pill--${b}">${esc(S.bucketLabel(b))}</span>
            ${canReport ? `<span class="hm-reqcard__actions"><button type="button" class="hm-btn hm-btn--sm hm-issue-btn" data-x="issue"><span class="material-icons" aria-hidden="true">report_problem</span>${esc(t('Probleem melden', 'Report an issue'))}</button></span>` : ''}</span></div>`);
        card.querySelector('.hm-reqcard__open').addEventListener('click', () => { if (di) ui.openTitle(di.result); }); // openTitle opens Jellyfin when the title is available
        const ib = card.querySelector('[data-x=issue]');
        if (ib) ib.addEventListener('click', () => reportIssue(r, title, di));
        list.appendChild(card);
      }
    }
    function load(first) {
      if (first) { list.innerHTML = ''; list.appendChild(ui.spinner()); dlList.innerHTML = ''; dlList.appendChild(ui.spinner()); }
      // Seerr answers admins with everyone's requests: "My requests" keeps an admin's own (all of them: "All requests")
      return Promise.all([S.data.requests(), isAdmin().then((a) => (a ? S.data.me().catch(() => null) : null))]).then(([r, me]) => {
        reqs = me && me.id ? r.filter((x) => x.requestedById === Number(me.id)) : r;
        const need = reqs.filter((x) => !details.has(`${x.type}/${x.tmdbId}`));
        const lim = S.gate(4);
        return Promise.all(need.map((x) => lim(() => S.data.details(x.type, x.tmdbId).then((d) => details.set(`${x.type}/${x.tmdbId}`, d)).catch(() => {}))));
      }).then(() => { drawDownloads(); drawList(); })
        .catch((e) => { list.innerHTML = ''; dlList.innerHTML = ''; list.appendChild(ui.message(ui.errorText(e), 'cloud_off')); });
    }
    dl.querySelector('.hm-iconbtn').addEventListener('click', () => load(false));
    load(true);
    // Downloads move: refresh every 30 s while this page is open
    const timer = setInterval(() => { if (!page.isConnected) { clearInterval(timer); return; } if (!document.hidden) load(false); }, 30000);
  }

  // =================================================================================================================
  // Explore
  function renderExplore(page) {
    const { h, esc } = ui;
    page.appendChild(h(`<header class="hm-head"><div class="hm-kicker">${esc(t('JELLYSEERR', 'JELLYSEERR'))}</div>
      <h1 class="hm-h1">${esc(t('Aanvragen', 'Requests'))}</h1></header>`));
    page.appendChild(pageTabs('discover'));
    const search = h(`<label class="hm-search"><span class="material-icons" aria-hidden="true">search</span>
      <input type="search" autocomplete="off" placeholder="${esc(t('Zoek een film of serie om aan te vragen', 'Search a movie or show to request'))}" aria-label="${esc(t('Zoeken', 'Search'))}">
      <button type="button" class="hm-search__clear" aria-label="${esc(t('Wissen', 'Clear'))}"><span class="material-icons">close</span></button></label>`);
    page.appendChild(search);

    // Networks: compact tiles right under the search bar
    const nets = h('<div class="hm-nets" role="list"></div>');
    for (const n of S.networks) {
      const tile = h(`<button type="button" role="listitem" class="hm-net" style="--hm-accent:${n.accent};--hm-net-bg:${n.backdrop}" title="${esc(n.name)}">
        ${S.whiteLogo(n.logoPath) ? `<img alt="${esc(n.name)}" src="${esc(S.whiteLogo(n.logoPath, 'w185'))}">` : `<span>${esc(n.name)}</span>`}</button>`);
      tile.addEventListener('click', () => HaiMedia.navigate('requests', { view: 'browse', src: S.encodeSource({ kind: 'network', id: n.id, sort: 'POPULAR', top10: n.id === S.NETFLIX }), title: n.name }));
      nets.appendChild(tile);
    }
    page.appendChild(nets);

    const results = h('<div class="hm-results" hidden></div>');
    const rows = h('<div class="hm-rows"></div>');
    page.appendChild(results); page.appendChild(rows);

    // Search
    const input = search.querySelector('input');
    let timer = 0, seq = 0;
    const run = (q) => {
      lastQuery = q;
      const my = ++seq;
      search.classList.toggle('hm-search--filled', !!q);
      if (!q.trim()) { results.hidden = true; rows.hidden = false; nets.hidden = false; return; }
      results.hidden = false; rows.hidden = true; nets.hidden = true;
      results.innerHTML = ''; results.appendChild(ui.spinner());
      S.data.search(q.trim()).then((p) => {
        if (my !== seq) return;
        results.innerHTML = '';
        if (!p.results.length) { results.appendChild(ui.message(t(`Niets gevonden voor "${q.trim()}"`, `Nothing found for "${q.trim()}"`), 'search_off')); return; }
        const grid = h('<div class="hm-grid"></div>');
        p.results.forEach((r) => grid.appendChild(ui.card(r)));
        results.appendChild(grid);
      }).catch((e) => { if (my === seq) { results.innerHTML = ''; results.appendChild(ui.message(ui.errorText(e), 'cloud_off')); } });
    };
    input.addEventListener('input', () => { clearTimeout(timer); timer = setTimeout(() => run(input.value), 380); });
    input.addEventListener('keydown', (e) => { if (e.key === 'Enter') { clearTimeout(timer); run(input.value); } });
    search.querySelector('.hm-search__clear').addEventListener('click', () => { input.value = ''; run(''); input.focus(); });
    if (lastQuery) { input.value = lastQuery; run(lastQuery); }

    // Rows, in the app's order. Each slot hides itself when empty.
    const slot = () => { const d = h('<div class="hm-slot"></div>'); rows.appendChild(d); return d; };
    const sBecause = slot(), sNew = slot(), sCol = slot(), sTrend = slot();
    const sLists = ['MOVIES', 'TV', 'UPCOMING', 'UPCOMING_TV'].map((k) => [k, slot()]);
    const sGenresM = slot(), sGenresT = slot(), sStudios = slot();
    let anyOk = false, errors = 0;
    const failed = (e) => { errors++; if (!anyOk && errors >= 3 && !rows.querySelector('.hm-message')) rows.prepend(ui.message(ui.errorText(e), 'cloud_off')); };

    // Personal rows from the Jellyfin history
    const personal = [sBecause, sNew, sCol].map((s) => { const r = ui.row({ title: '…' }); r.loading(); r.classList.add('hm-row--pending'); s.appendChild(r); return r; });
    S.loadSeeds().then((seeds) => {
      // Requests page: only what isn't on the server yet (the home rows, search and other rows still show everything)
      S.becauseRows(seeds, { onlyMissing: true }).then((list) => {
        sBecause.innerHTML = '';
        for (const b of list) {
          const r = ui.row({ kicker: t('OMDAT JE KEEK', 'BECAUSE YOU WATCHED'), title: b.seed.title,
            more: () => HaiMedia.navigate('requests', { view: 'browse', src: S.encodeSource(b.source), title: t(`Omdat je ${b.seed.title} keek`, `Because you watched ${b.seed.title}`) }) });
          r.fill(b.items.map((x) => ui.card(x))); sBecause.appendChild(r);
        }
        if (list.length) anyOk = true;
      }).catch(() => { sBecause.innerHTML = ''; });
      S.newSeasonsRow(seeds).then((list) => {
        sNew.innerHTML = '';
        if (!list.length) return;
        const r = ui.row({ kicker: t('VOOR JOU', 'FOR YOU'), title: t('Nieuwe seizoenen', 'New seasons') });
        r.fill(list.map((n) => ui.card(n.result, { badge: n.label, sub: n.result.year || '' }))); sNew.appendChild(r); anyOk = true;
      }).catch(() => { sNew.innerHTML = ''; });
      S.collectionsRow(seeds).then((list) => {
        sCol.innerHTML = '';
        if (!list.length) return;
        const r = ui.row({ kicker: t('VERZAMELING', 'COLLECTION'), title: t('Maak de collectie compleet', 'Complete the collection') });
        r.fill(list.map((c) => ui.wideCard({ title: c.name, sub: c.progressLabel, badge: c.progressLabel, image: S.backdrop(c.backdropPath) || S.poster(c.posterPath),
          onClick: () => HaiMedia.navigate('requests', { view: 'browse', src: S.encodeSource({ kind: 'collection', id: c.id }), title: c.name }) })));
        sCol.appendChild(r); anyOk = true;
      }).catch(() => { sCol.innerHTML = ''; });
    }).catch(() => personal.forEach((r) => r.remove()));

    // Trending with All / Movies / Shows
    let trendType = null;
    const trendChips = ui.chips([{ id: 'all', label: t('Alles', 'All') }, { id: 'movie', label: t('Films', 'Movies') }, { id: 'tv', label: t('Series', 'Shows') }], 'all', (id) => loadTrending(id === 'all' ? null : id));
    const trend = ui.row({ kicker: t('DEZE WEEK', 'THIS WEEK'), title: t('Trending', 'Trending'), chips: trendChips,
      more: () => HaiMedia.navigate('requests', { view: 'browse', src: S.encodeSource({ kind: 'trending', type: trendType }), title: t('Trending', 'Trending') }) });
    sTrend.appendChild(trend);
    function loadTrending(type) {
      trendType = type; trend.loading();
      const src = { kind: 'trending', type };
      const pages = type ? [1, 2, 3] : [1];
      Promise.all(pages.map((p) => S.data.page(src, p).then((x) => x.results).catch(() => [])))
        .then((all) => { if (trendType !== type) return; const items = S.distinctBy([].concat(...all).filter((r) => S.sourceKeep(src, r)), (r) => r.key);
          if (!items.length && !type) { sTrend.hidden = true; failed({}); return; }
          anyOk = true; trend.fill(items.slice(0, 30).map((x) => ui.card(x))); });
    }
    loadTrending(null);

    for (const [k, s] of sLists) {
      const d = S.DISCOVER[k];
      const r = ui.row({ kicker: t(d.knl, d.ken), title: t(d.nl, d.en), more: () => HaiMedia.navigate('requests', { view: 'browse', src: S.encodeSource({ kind: 'list', name: k }), title: t(d.nl, d.en) }) });
      r.loading(); s.appendChild(r);
      S.data.page({ kind: 'list', name: k }).then((p) => { if (!p.results.length) { s.hidden = true; return; } anyOk = true; r.fill(p.results.map((x) => ui.card(x))); })
        .catch((e) => { s.hidden = true; failed(e); });
    }

    // Genre grids + studios
    const genreGrid = (slotEl, type, kicker, title) => S.data.genres(type).then((gs) => {
      if (!gs.length) return;
      const sec = h(`<section class="hm-row"><div class="hm-row__head"><div class="hm-row__titles"><div class="hm-kicker">${esc(kicker)}</div><h2 class="hm-row__title">${esc(title)}</h2></div></div><div class="hm-tiles"></div></section>`);
      const grid = sec.querySelector('.hm-tiles');
      for (const g of gs) {
        const bd = S.backdrop(g.backdrops[0], 'w780_filter(duotone,0b1a20,4fe0c1)');
        const tile = h(`<button type="button" class="hm-tile">${bd ? `<img loading="lazy" alt="" src="${esc(bd)}">` : ''}<span>${esc(g.name)}</span></button>`);
        tile.addEventListener('click', () => HaiMedia.navigate('requests', { view: 'browse', src: S.encodeSource({ kind: 'genre', type, id: g.id, sort: 'POPULAR' }), title: g.name }));
        grid.appendChild(tile);
      }
      slotEl.appendChild(sec);
    }).catch(() => {});
    genreGrid(sGenresM, 'movie', t('GENRES', 'GENRES'), t('Films per genre', 'Movies by genre'));
    genreGrid(sGenresT, 'tv', t('GENRES', 'GENRES'), t('Series per genre', 'Shows by genre'));

    const st = h(`<section class="hm-row"><div class="hm-row__head"><div class="hm-row__titles"><div class="hm-kicker">${esc(t('STUDIO\'S', 'STUDIOS'))}</div><h2 class="hm-row__title">${esc(t('Studio\'s', 'Studios'))}</h2></div></div><div class="hm-tiles hm-tiles--logos"></div></section>`);
    for (const c of S.studios) {
      const tile = h(`<button type="button" class="hm-tile hm-tile--logo" title="${esc(c.name)}">${S.whiteLogo(c.logoPath) ? `<img loading="lazy" alt="${esc(c.name)}" src="${esc(S.whiteLogo(c.logoPath))}">` : `<span>${esc(c.name)}</span>`}</button>`);
      tile.addEventListener('click', () => HaiMedia.navigate('requests', { view: 'browse', src: S.encodeSource({ kind: 'studio', id: c.id, sort: 'POPULAR' }), title: c.name }));
      st.querySelector('.hm-tiles').appendChild(tile);
    }
    sStudios.appendChild(st);
  }

  // =================================================================================================================
  // Browse grid (genre/studio/network/trending/list/similar/recommendations/collection, Netflix Top 10)
  function renderBrowse(page, src, title) {
    const { h, esc } = ui;
    const comp = S.company(src);
    if (comp && comp.accent) {
      page.classList.add('hm-themed');
      page.style.setProperty('--hm-accent', comp.accent);
      page.style.setProperty('--hm-accent-ink', S.isLight(comp.accent) ? '#000' : '#fff');
      page.style.setProperty('--hm-room', comp.backdrop);
    }
    const back = h(`<button type="button" class="hm-back"><span class="material-icons" aria-hidden="true">arrow_back</span>${esc(t('Aanvragen', 'Requests'))}</button>`);
    back.addEventListener('click', () => (history.length > 1 ? history.back() : HaiMedia.navigate('requests', {})));
    page.appendChild(back);
    const logoUrl = comp && S.whiteLogo(comp.logoPath, 'w500');
    page.appendChild(h(`<header class="hm-head hm-head--browse">${logoUrl ? `<img class="hm-head__logo" alt="${esc(comp.name)}" src="${esc(logoUrl)}">` : ''}
      <h1 class="hm-h1${logoUrl ? ' hm-sr' : ''}">${esc(title || (comp && comp.name) || '')}</h1><p class="hm-head__sub"></p></header>`));
    const sub = page.querySelector('.hm-head__sub');

    const bar = h('<div class="hm-browse-bar"></div>');
    page.appendChild(bar);
    const body = h('<div class="hm-browse-body"></div>');
    page.appendChild(body);

    let cur = Object.assign({}, src);
    const isNetflix = src.kind === 'network' && src.id === S.NETFLIX;
    const sortOpts = S.SORTS.map((s) => ({ id: s, label: S.sortLabel(s) }));
    if (S.sourceSortable(src)) {
      const opts = isNetflix ? [{ id: 'TOP10', label: 'Top 10' }].concat(sortOpts) : sortOpts;
      bar.appendChild(ui.chips(opts, isNetflix && src.top10 ? 'TOP10' : (src.sort || 'POPULAR'), (id) => {
        if (id === 'TOP10') { cur = Object.assign({}, src, { top10: true }); showTop10(); }
        else { cur = Object.assign({}, src, { sort: id, top10: false }); showGrid(); }
        try { history.replaceState(history.state, '', location.href.replace(/([?&]src=)[^&]*/, '$1' + encodeURIComponent(S.encodeSource(cur)))); } catch (e) { /* ignore */ }
      }, 'hm-chips--room'));
    } else if (src.kind === 'trending') {
      bar.appendChild(ui.chips([{ id: 'all', label: t('Alles', 'All') }, { id: 'movie', label: t('Films', 'Movies') }, { id: 'tv', label: t('Series', 'Shows') }],
        src.type || 'all', (id) => { cur = { kind: 'trending', type: id === 'all' ? null : id }; showGrid(); }));
    }

    let gen = 0;
    function showGrid() {
      const my = ++gen;
      sub.textContent = '';
      body.innerHTML = '';
      const grid = h('<div class="hm-grid"></div>');
      const sentinel = h('<div class="hm-sentinel"></div>');
      body.appendChild(grid); body.appendChild(sentinel);
      if (cur.kind === 'collection') {
        sentinel.appendChild(ui.spinner());
        S.data.collection(cur.id).then((c) => {
          if (my !== gen) return;
          sentinel.innerHTML = '';
          sub.textContent = t(`${c.have} van ${c.total} verschenen delen op de server`, `${c.have} of ${c.total} released parts on the server`);
          c.parts.forEach((r) => grid.appendChild(ui.card(r)));
        }).catch((e) => { sentinel.innerHTML = ''; body.appendChild(ui.message(ui.errorText(e), 'cloud_off')); });
        return;
      }
      let page = 0, total = 1, busy = false, empties = 0;
      const seen = new Set();
      const more = () => {
        if (busy || my !== gen || page >= total) return;
        busy = true;
        sentinel.innerHTML = ''; sentinel.appendChild(ui.spinner());
        S.data.page(cur, page + 1).then((p) => {
          if (my !== gen) return;
          page = p.page; total = p.totalPages;
          const add = p.results.filter((r) => S.sourceKeep(cur, r) && !seen.has(r.key));
          add.forEach((r) => { seen.add(r.key); grid.appendChild(ui.card(r)); });
          busy = false; sentinel.innerHTML = '';
          // Filtered pages (trending films/shows) can be empty: keep loading, a few pages at most
          if (!add.length && page < total && ++empties < 5) more(); else if (add.length) empties = 0;
          if (!grid.children.length && page >= total) body.appendChild(ui.message(t('Geen titels gevonden', 'No titles found'), 'movie_filter'));
          else if (page < total && sentinel.getBoundingClientRect().top < innerHeight + 600) more();
        }).catch((e) => { busy = false; sentinel.innerHTML = ''; if (!grid.children.length) body.appendChild(ui.message(ui.errorText(e), 'cloud_off')); });
      };
      const io = new IntersectionObserver((es) => { if (es.some((x) => x.isIntersecting)) more(); }, { rootMargin: '600px' });
      io.observe(sentinel);
      more();
    }

    function showTop10() {
      const my = ++gen;
      body.innerHTML = '';
      const country = S.watchCountry();
      // Shows and movies together, each as its own block (the full Top 10 of both)
      const blocks = [['tv', t('Series', 'Shows')], ['movie', t('Films', 'Movies')]].map(([k, label]) => {
        const sec = h(`<section class="hm-top10-block"><h2 class="hm-row__title">${esc(label)}</h2><div class="hm-grid hm-grid--top10"></div></section>`);
        body.appendChild(sec);
        const grid = sec.querySelector('.hm-grid'); grid.appendChild(ui.spinner());
        return { k, grid };
      });
      S.data.top10(country).then((tt) => {
        if (my !== gen) return;
        if (!tt) { body.innerHTML = ''; body.appendChild(ui.message(t('De Netflix Top 10 is nu niet beschikbaar', 'The Netflix Top 10 is unavailable right now'), 'cloud_off')); return; }
        let week = tt.week;
        try { week = new Date(tt.week + 'T12:00:00').toLocaleDateString(HaiMedia.lang, { day: 'numeric', month: 'long' }); } catch (e) { /* keep */ }
        sub.textContent = `Top 10 · ${S.countryName(tt.country || country)} · ${t('week t/m', 'week ending')} ${week}`;
        for (const { k, grid } of blocks) {
          const list = k === 'tv' ? tt.tv : tt.films;
          Promise.all(list.map((e) => S.data.searchCached(e.title).then((rs) => ({ entry: e, result: S.pickTop10(rs, k, e.title) })).catch(() => ({ entry: e, result: null }))))
            .then(S.groupTop10).then((groups) => {
              if (my !== gen) return;
              grid.innerHTML = '';
              if (!groups.length) { grid.closest('.hm-top10-block').hidden = true; return; }
              groups.forEach((g) => grid.appendChild(ui.card(g.result, { badge: g.ranks.map((r) => '#' + r).join(' '), badgeColor: comp && comp.accent })));
            });
        }
      });
    }

    if (isNetflix && src.top10) showTop10(); else showGrid();
  }

  // =================================================================================================================
  // Title page
  function renderTitle(page, type, id) {
    const { h, esc } = ui;
    page.classList.add('hm-title-page');
    page.appendChild(ui.spinner());
    Promise.all([
      S.data.details(type, id),
      S.data.ratings(type, id).catch(() => ({ isEmpty: true })),
      S.data.me().catch(() => null),
    ]).then(([d, ratings, me]) => draw(d, ratings, me)).catch((e) => { page.innerHTML = ''; page.appendChild(ui.message(ui.errorText(e), 'cloud_off')); });

    function draw(d, ratings, me) {
      const r = d.result;
      page.innerHTML = '';
      const bd = S.backdrop(r.backdropPath, 'w1280');
      const facts = [r.type === 'tv' ? t('SERIE', 'SHOW') : t('FILM', 'MOVIE'), r.year,
        d.runtimeMin ? (r.type === 'tv' ? t(`${d.runtimeMin} MIN PER AFLEVERING`, `${d.runtimeMin} MIN PER EPISODE`)
          : (Math.floor(d.runtimeMin / 60) ? Math.floor(d.runtimeMin / 60) + t(' U ', ' H ') : '') + (d.runtimeMin % 60) + ' MIN') : null,
        d.networks[0] || null].filter(Boolean);
      const hero = h(`<section class="hm-hero">${bd ? `<img class="hm-hero__bg" alt="" src="${esc(bd)}">` : ''}<div class="hm-hero__shade"></div>
        <div class="hm-hero__inner">
          <div class="hm-hero__poster">${S.poster(r.posterPath, 'w500') ? `<img alt="" src="${esc(S.poster(r.posterPath, 'w500'))}">` : ''}</div>
          <div class="hm-hero__text">
            <button type="button" class="hm-back"><span class="material-icons" aria-hidden="true">arrow_back</span>${esc(t('Terug', 'Back'))}</button>
            <div class="hm-kicker">${esc(facts.join(' · '))}</div>
            <h1 class="hm-h1 hm-hero__title">${esc(r.title)}</h1>
            ${d.tagline ? `<p class="hm-hero__tagline">${esc(d.tagline)}</p>` : ''}
            <div class="hm-hero__genres">${d.genres.map((g) => `<span class="hm-pill">${esc(g)}</span>`).join('')}</div>
            <div class="hm-ratings"></div>
            <div class="hm-hero__actions"></div>
          </div></div></section>`);
      hero.querySelector('.hm-back').addEventListener('click', () => (history.length > 1 ? history.back() : HaiMedia.navigate('requests', {})));
      page.appendChild(hero);

      // Ratings
      const rt = hero.querySelector('.hm-ratings');
      const add = (cls, label, value, titleText) => rt.appendChild(h(`<span class="hm-rating ${cls}" title="${esc(titleText)}"><b>${esc(label)}</b>${esc(value)}</span>`));
      if (ratings && ratings.rtCritics != null) add(ratings.rotten ? 'hm-rating--rotten' : 'hm-rating--fresh', 'RT', ratings.rtCritics + '%', t('Rotten Tomatoes-critici', 'Rotten Tomatoes critics'));
      if (ratings && ratings.rtAudience != null) add('hm-rating--aud', t('Publiek', 'Audience'), ratings.rtAudience + '%', t('Rotten Tomatoes-publiek', 'Rotten Tomatoes audience'));
      if (ratings && ratings.imdb != null) add('hm-rating--imdb', 'IMDb', ratings.imdb.toFixed(1), 'IMDb');
      if (r.rating) add('hm-rating--tmdb', 'TMDB', r.rating.toFixed(1), 'TMDB');

      // Status + actions
      const actions = hero.querySelector('.hm-hero__actions');
      let status = r.status;
      const drawActions = () => {
        actions.innerHTML = '';
        // Available or partly available (some seasons): the Jellyfin page is worth opening
        const jf = status === S.Status.AVAILABLE || status === S.Status.PARTIAL ? S.jellyfinId(r.jellyfinId) : null;
        if (jf) {
          const play = h(`<button type="button" class="hm-btn hm-btn--primary"><span class="material-icons" aria-hidden="true">play_arrow</span>${esc(t('Bekijk in Jellyfin', 'Watch in Jellyfin'))}</button>`);
          play.addEventListener('click', () => ui.openInJellyfin(jf)); actions.appendChild(play);
        }
        const requestable = S.titleRequestable(status) && (r.type === 'movie' || d.seasons.some((s) => s.requestable));
        const allowed = !me || S.canRequest(me.permissions, r.type);
        if (requestable) {
          const label = status === S.Status.PARTIAL ? t('Ontbrekende seizoenen aanvragen', 'Request missing seasons') : t('Aanvragen', 'Request');
          const btn = h(`<button type="button" class="hm-btn ${jf ? '' : 'hm-btn--primary'}" ${allowed ? '' : 'disabled'}><span class="material-icons" aria-hidden="true">add</span>${esc(label)}</button>`);
          if (!allowed) btn.title = t('Je account mag dit niet aanvragen in Jellyseerr', "Your account isn't allowed to request this in Jellyseerr");
          btn.addEventListener('click', () => (r.type === 'tv' ? seasonDialog() : send('all', btn)));
          actions.appendChild(btn);
        }
        const lab = S.statusLabel(status);
        if (lab && status !== S.Status.AVAILABLE) actions.appendChild(h(`<span class="hm-status">${ui.statusBadge(status)}</span>`));
        if (d.trailerKey) {
          const tb = h(`<button type="button" class="hm-btn hm-btn--ghost"><span class="material-icons" aria-hidden="true">smart_display</span>${esc(t('Trailer', 'Trailer'))}</button>`);
          tb.addEventListener('click', () => { const s = page.querySelector('.hm-trailer'); if (s) { s.scrollIntoView({ behavior: 'smooth', block: 'center' }); s.querySelector('.hm-trailer__play').click(); } });
          actions.appendChild(tb);
        }
      };
      const send = (seasons, btn) => {
        if (btn) { btn.disabled = true; btn.classList.add('hm-btn--busy'); }
        return S.data.request(r.type, r.tmdbId, seasons).then((resp) => {
          status = S.statusAfterRequest(resp);
          if (r.type === 'tv') d.seasons.forEach((s) => { if (s.requestable && (seasons === 'all' || seasons.includes(s.number))) { s.status = S.Status.PENDING; s.requestable = false; } });
          ui.toast(t(`${r.title} is aangevraagd`, `${r.title} has been requested`));
          drawActions(); drawSeasons();
          return true;
        }).catch((e) => {
          if (btn) { btn.disabled = false; btn.classList.remove('hm-btn--busy'); }
          ui.toast(S.requestErrorText(e && e.status, e && e.message));
          return false;
        });
      };
      function seasonDialog() {
        const open = d.seasons.filter((s) => s.requestable);
        const sel = new Set(open.map((s) => s.number));
        const dlg = h(`<div class="hm-dialog" role="dialog" aria-modal="true" aria-label="${esc(t('Seizoenen aanvragen', 'Request seasons'))}"><div class="hm-dialog__card">
          <div class="hm-kicker">${esc(r.title)}</div><h2 class="hm-row__title">${esc(t('Welke seizoenen?', 'Which seasons?'))}</h2>
          <label class="hm-check hm-check--all"><input type="checkbox" checked><span>${esc(t('Alle seizoenen', 'All seasons'))}</span></label>
          <div class="hm-dialog__list"></div>
          <div class="hm-dialog__actions"><button type="button" class="hm-btn hm-btn--ghost" data-x="cancel">${esc(t('Annuleren', 'Cancel'))}</button>
          <button type="button" class="hm-btn hm-btn--primary" data-x="ok">${esc(t('Aanvragen', 'Request'))}</button></div></div></div>`);
        const list = dlg.querySelector('.hm-dialog__list');
        const all = dlg.querySelector('.hm-check--all input');
        for (const s of d.seasons) {
          const lab = S.statusLabel(s.status);
          const row = h(`<label class="hm-check${s.requestable ? '' : ' hm-check--off'}"><input type="checkbox" ${s.requestable ? 'checked' : 'disabled'} value="${s.number}">
            <span>${esc(t(`Seizoen ${s.number}`, `Season ${s.number}`))}</span><small>${esc(lab || t(`${s.episodes} afleveringen`, `${s.episodes} episodes`))}</small></label>`);
          list.appendChild(row);
        }
        const boxes = Array.from(list.querySelectorAll('input:not([disabled])'));
        all.addEventListener('change', () => boxes.forEach((b) => { b.checked = all.checked; b.checked ? sel.add(+b.value) : sel.delete(+b.value); }));
        boxes.forEach((b) => b.addEventListener('change', () => { b.checked ? sel.add(+b.value) : sel.delete(+b.value); all.checked = sel.size === boxes.length; }));
        const close = () => { dlg.remove(); document.removeEventListener('keydown', onKey); };
        const onKey = (e) => { if (e.key === 'Escape') close(); };
        document.addEventListener('keydown', onKey);
        dlg.addEventListener('click', (e) => { if (e.target === dlg) close(); });
        dlg.querySelector('[data-x=cancel]').addEventListener('click', close);
        dlg.querySelector('[data-x=ok]').addEventListener('click', (e) => {
          const choice = S.seasonChoice(all.checked, sel, d.seasons);
          if (!choice) { ui.toast(t('Kies minstens één seizoen', 'Pick at least one season')); return; }
          send(choice, e.currentTarget).then((ok) => { if (ok) close(); });
        });
        document.body.appendChild(dlg);
        dlg.querySelector('[data-x=ok]').focus();
      }
      drawActions();

      const main = h('<div class="hm-title-body"></div>');
      page.appendChild(main);
      if (r.overview) main.appendChild(h(`<section class="hm-block"><p class="hm-overview">${esc(r.overview)}</p></section>`));

      // Seasons (tv)
      const seasonsBlock = h('<section class="hm-block hm-seasons" hidden></section>');
      main.appendChild(seasonsBlock);
      function drawSeasons() {
        if (r.type !== 'tv' || !d.seasons.length) return;
        seasonsBlock.hidden = false;
        // Season posters in a row, like the app's series page (falls back to the show poster with the number on it)
        const row = ui.row({ kicker: t('SEIZOENEN', 'SEASONS'), title: t(`${d.seasons.length} seizoenen`, `${d.seasons.length} seasons`), cls: 'hm-seasonrow' });
        row.fill(d.seasons.map((s) => {
          const own = S.poster(s.posterPath), img = own || S.poster(r.posterPath);
          const name = s.name && !/^\d+$|^season \d+$|^seizoen \d+$/i.test(s.name) ? s.name : t(`Seizoen ${s.number}`, `Season ${s.number}`);
          const sub = [t(`${s.episodes} afl.`, `${s.episodes} ep.`), s.airDate && s.airDate.slice(0, 4)].filter(Boolean).join(' · ');
          const el = h(`<div class="hm-card hm-seasoncard${own ? '' : ' hm-seasoncard--noart'}">
            <span class="hm-card__img">${img ? `<img loading="lazy" alt="" src="${esc(img)}">` : ''}${own ? '' : `<span class="hm-seasoncard__num">${esc(s.number)}</span>`}${ui.statusBadge(s.status)}</span>
            <span class="hm-card__title">${esc(name)}</span><span class="hm-card__sub">${esc(sub)}</span></div>`);
          return el;
        }));
        seasonsBlock.innerHTML = '';
        seasonsBlock.appendChild(row);
      }
      drawSeasons();

      // Trailer: thumbnail first, the YouTube iframe only after a click
      if (d.trailerKey) {
        const tr = h(`<section class="hm-block hm-trailer"><div class="hm-kicker">${esc(t('TRAILER', 'TRAILER'))}</div>
          <div class="hm-trailer__frame"><button type="button" class="hm-trailer__play" aria-label="${esc(t('Trailer afspelen', 'Play trailer'))}">
          <img loading="lazy" alt="" src="${esc(S.youtubeThumb(d.trailerKey))}"><span class="hm-trailer__fin"><span class="material-icons">play_arrow</span></span></button></div>
          <a class="hm-link" href="${esc(S.youtubeUrl(d.trailerKey))}" target="_blank" rel="noopener">${esc(t('Bekijk op YouTube', 'Watch on YouTube'))} <span class="material-icons" aria-hidden="true">open_in_new</span></a></section>`);
        tr.querySelector('.hm-trailer__play').addEventListener('click', (e) => {
          const f = h(`<iframe src="${esc(S.youtubeEmbed(d.trailerKey))}" title="${esc(t('Trailer', 'Trailer'))}" allow="autoplay; encrypted-media; picture-in-picture; fullscreen" allowfullscreen referrerpolicy="strict-origin-when-cross-origin"></iframe>`);
          e.currentTarget.replaceWith(f);
        }, { once: true });
        main.appendChild(tr);
      }

      // Where to watch
      const country = S.watchCountry();
      const pv = d.providers;
      const pvBlock = h(`<section class="hm-block hm-where"><div class="hm-kicker">${esc(t('WAAR TE ZIEN', 'WHERE TO WATCH'))}</div>
        <h3 class="hm-h3">${esc(t(`In ${S.countryName(country)}`, `In ${S.countryName(country)}`))}</h3></section>`);
      if (pv.isEmpty) pvBlock.appendChild(h(`<p class="hm-muted">${esc(t('Nergens te streamen, huren of kopen.', 'Not available to stream, rent or buy.'))}</p>`));
      const pvRow = (label, list) => {
        if (!list.length) return;
        pvBlock.appendChild(h(`<div class="hm-providers"><span class="hm-providers__label">${esc(label)}</span>${list.map((p) =>
          `<span class="hm-provider" title="${esc(p.name)}">${S.logo(p.logoPath) ? `<img loading="lazy" alt="${esc(p.name)}" src="${esc(S.logo(p.logoPath))}">` : esc(p.name)}</span>`).join('')}</div>`));
      };
      pvRow(t('Streamen', 'Stream'), pv.stream);
      pvRow(t('Huren of kopen', 'Rent or buy'), pv.rentOrBuy);
      if (pv.link) pvBlock.appendChild(h(`<a class="hm-link" href="${esc(pv.link)}" target="_blank" rel="noopener">JustWatch <span class="material-icons" aria-hidden="true">open_in_new</span></a>`));
      main.appendChild(pvBlock);

      // Collection
      if (d.collectionId) {
        const c = h(`<button type="button" class="hm-block hm-collection-link"><span class="material-icons" aria-hidden="true">collections_bookmark</span>
          <span><span class="hm-kicker">${esc(t('ONDERDEEL VAN', 'PART OF'))}</span><b>${esc(d.collectionName || t('Collectie', 'Collection'))}</b></span><span class="material-icons" aria-hidden="true">chevron_right</span></button>`);
        c.addEventListener('click', () => HaiMedia.navigate('requests', { view: 'browse', src: S.encodeSource({ kind: 'collection', id: d.collectionId }), title: d.collectionName || '' }));
        main.appendChild(c);
      }

      // Cast
      if (d.cast.length) {
        const castRow = ui.row({ kicker: t('CAST', 'CAST'), title: t('Met', 'Starring'), cls: 'hm-row--cast' });
        castRow.fill(d.cast.map((c) => h(`<div class="hm-person">${S.profile(c.profilePath) ? `<img loading="lazy" alt="" src="${esc(S.profile(c.profilePath))}">` : `<span class="hm-person__none material-icons" aria-hidden="true">person</span>`}
          <b>${esc(c.name)}</b>${c.character ? `<small>${esc(c.character)}</small>` : ''}</div>`)));
        main.appendChild(castRow);
      }

      // More like this
      const recSrc = { kind: 'rec', type: r.type, id: r.tmdbId };
      const rec = ui.row({ kicker: t('MEER ZOALS DIT', 'MORE LIKE THIS'), title: t('Aanbevolen', 'Recommended'),
        more: () => HaiMedia.navigate('requests', { view: 'browse', src: S.encodeSource(recSrc), title: t(`Zoals ${r.title}`, `Like ${r.title}`) }) });
      rec.loading(); main.appendChild(rec);
      S.data.page(recSrc).then((p) => { if (!p.results.length) rec.remove(); else rec.fill(p.results.map((x) => ui.card(x))); }).catch(() => rec.remove());
    }
  }

  if (typeof module !== 'undefined' && module.exports) module.exports = { render };
})();
