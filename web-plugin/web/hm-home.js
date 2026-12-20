/*
 * Hai Media for Web — home sections: "Because you watched" (port of the app's personal Seerr rows,
 * same genre+keyword approach as BrowseSource.Similar; only with Seerr), and "New on <server>": one recently-added row
 * with a filter chip per library, replacing jellyfin-web's separate "Recently Added in …" rows. Empty sections stay hidden.
 * Needs hm-seerr.js (+ hm-features.css), loaded next to this file when missing. GPL-3.0.
 */
(function () {
  'use strict';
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
    if (window.HaiMedia && window.HaiMedia.config) f();
    else document.addEventListener('haimedia:ready', f, { once: true });
  }

  whenReady(() => {
    const HM = window.HaiMedia;
    const f = (HM.config && HM.config.features) || {};
    if (f.home === false) return;
    loadDeps().then(() => {
      const S = window.HmSeerr, ui = S.ui, t = HM.t.bind(HM);
      const hide = (c) => { c.innerHTML = ''; c.hidden = true; c.classList.add('hm-hidden'); };
      const show = (c) => { c.hidden = false; c.classList.remove('hm-hidden'); };

      HM.addHomeSection({ id: 'hm-latest', order: 30, render: renderLatest });
      if (!HM.config.seerrEnabled) return;

      HM.addHomeSection({
        id: 'hm-because', order: 10,
        render(container) {
          hide(container);
          S.loadSeeds().then(S.becauseRows).then((rows) => {
            if (!rows.length) return hide(container);
            container.innerHTML = '';
            container.classList.add('hm-home');
            for (const b of rows) {
              const r = ui.row({ kicker: t('OMDAT JE KEEK', 'BECAUSE YOU WATCHED'), title: b.seed.title,
                more: () => HM.navigate('requests', { view: 'browse', src: S.encodeSource(b.source), title: t(`Omdat je ${b.seed.title} keek`, `Because you watched ${b.seed.title}`) }) });
              r.fill(b.items.map((x) => ui.card(x)));
              container.appendChild(r);
            }
            show(container);
          }).catch(() => hide(container));
        },
      });

      // "New seasons" lives only on the Requests page (Hai, 2026-11-26)

      // ---------- New on <server>: one row, a chip per library ----------
      function renderLatest(container) {
        const api = HM.api; if (!api) return hide(container);
        const uid = api.getCurrentUserId();
        const get = (path, q) => api.getJSON(api.getUrl(path, q));
        const KINDS = ['movies', 'tvshows', 'homevideos', 'musicvideos', 'mixed', undefined, null, ''];
        const cache = new Map();
        const latest = (parentId) => {
          if (!cache.has(parentId)) cache.set(parentId, get('Users/' + uid + '/Items/Latest', Object.assign({
            Limit: 24, Fields: 'PrimaryImageAspectRatio,ProductionYear', ImageTypeLimit: 1, EnableImageTypes: 'Primary', EnableUserData: true, GroupItems: true,
          }, parentId ? { ParentId: parentId } : {})).catch(() => []));
          return cache.get(parentId);
        };
        // Episodes and seasons show the series poster with the series name, and "S1:E9 - Title" underneath
        // (like jellyfin-web's own row), not the episode still squeezed into a poster
        const card = (it) => {
          const child = (it.Type === 'Episode' || it.Type === 'Season') && it.SeriesId;
          const imgId = child && it.SeriesPrimaryImageTag ? it.SeriesId : it.Id;
          const tag = child && it.SeriesPrimaryImageTag ? it.SeriesPrimaryImageTag : (it.ImageTags && it.ImageTags.Primary);
          const img = tag ? api.getUrl('Items/' + imgId + '/Images/Primary', { maxHeight: 480, quality: 90, tag }) : null;
          const title = child ? (it.SeriesName || it.Name) : it.Name;
          const sub = it.Type === 'Episode'
            ? [it.ParentIndexNumber != null && it.IndexNumber != null ? `S${it.ParentIndexNumber}:E${it.IndexNumber}` : '', it.Name].filter(Boolean).join(' - ')
            : it.Type === 'Season' ? it.Name : (it.ProductionYear || '');
          const unplayed = it.Type === 'Series' && it.UserData && it.UserData.UnplayedItemCount;
          const el = ui.h(`<button type="button" class="hm-card" title="${ui.esc(title)}">
            <span class="hm-card__img">${img ? `<img loading="lazy" alt="" src="${ui.esc(img)}">` : `<span class="hm-card__noimg">${ui.esc(title)}</span>`}
              ${unplayed ? `<span class="hm-card__rank">${unplayed}</span>` : ''}</span>
            <span class="hm-card__title">${ui.esc(title)}</span><span class="hm-card__sub">${ui.esc(sub)}</span></button>`);
          el.addEventListener('click', () => ui.openInJellyfin(it.Id));
          return el;
        };
        hide(container);
        Promise.all([get('Users/' + uid + '/Views'), get('Users/' + uid), HM.homeOrder()]).then(([views, user, order]) => {
          const excl = (user && user.Configuration && user.Configuration.LatestItemsExcludes) || [];
          const libs = ((views && views.Items) || []).filter((v) => KINDS.includes(v.CollectionType) && !excl.includes(v.Id));
          if (!libs.length || order.indexOf('latestmedia') < 0) return hide(container);
          const key = 'hm-latest-lib-' + uid;
          let cur = null; try { cur = localStorage.getItem(key); } catch (e) { /* private mode */ }
          if (cur && !libs.some((l) => l.Id === cur)) cur = null;
          const chipList = [{ id: '', label: t('Alles', 'All') }].concat(libs.map((l) => ({ id: l.Id, label: l.Name })));
          const name = (api.serverName && api.serverName()) || 'Jellyfin';
          const r = ui.row({ title: t(`Nieuw op ${name}`, `New on ${name}`), cls: 'hm-latest',
            chips: libs.length > 1 ? ui.chips(chipList, cur || '', (id) => { cur = id || null; try { if (cur) localStorage.setItem(key, cur); else localStorage.removeItem(key); } catch (e) { /* ignore */ } load(); }) : null });
          const load = () => { r.loading(); latest(cur).then((items) => r.fill(items.map(card))); };
          return latest(null).then((all) => {
            if (!all.length) return hide(container);
            container.innerHTML = ''; container.classList.add('hm-home'); container.appendChild(r); show(container);
            load();
            hideNativeLatest(order.indexOf('latestmedia'));
          });
        }).catch((e) => { console.warn('[HaiMedia] latest row', e); hide(container); });
      }

      // jellyfin-web's own "Recently Added in …" rows (the latestmedia section) are hidden while ours is there
      function hideNativeLatest(index) {
        let st = document.getElementById('hm-hide-latest');
        if (!st) { st = document.createElement('style'); st.id = 'hm-hide-latest'; document.head.appendChild(st); }
        st.textContent = `.homeSectionsContainer > .section${index} { display: none !important; }`;
      }
    }).catch((e) => console.error('[HaiMedia] home: could not load', e));
  });
})();
