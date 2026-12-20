/*
 * Hai Media for Web — core (hm-core.js). GPL-3.0.
 * Injected into jellyfin-web's index.html by the Hai Media server plugin (via File Transformation).
 * Provides window.HaiMedia (see docs/briefs/2026-11-25-web-plugin-contract.md), loads the feature modules
 * listed by GET /HaiMedia/Config and fires `haimedia:ready` once they have all been executed.
 */
(function () {
  'use strict';
  if (window.HaiMedia) return;

  var VERSION = '0.1.0';
  var script = document.currentScript;
  var src = new URL(script ? script.src : 'HaiMedia/web/hm-core.js', location.href);
  var BASE = src.href.replace(/[^/]*$/, '');           // …/HaiMedia/web/
  var ASSET_V = src.searchParams.get('v') || VERSION;
  // Bundled into an app (Samsung TV via the Apps2Samsung fork): the files sit next to this one inside the app,
  // not on the server. No cache-busting query on local files, and no "reload for a new version" (a reload
  // wouldn't update the app's copy; reinstalling the app does).
  var BUNDLED = !/\/HaiMedia\/web\/$/i.test(BASE);
  function assetUrl(file) { return BASE + file + (BUNDLED ? '' : '?v=' + encodeURIComponent(ASSET_V)); }

  // Newer TVs (Chromium 80+: optional chaining, ?? and spread work) run the server's own copy, so a plugin
  // update reaches the TV without reinstalling the app. Older TVs, or when the server can't be reached,
  // keep the copy built into the app (transpiled to ES2015 at install).
  if (BUNDLED && !window.__hmLocalOnly && modernBrowser()) {
    window.__hmLocalOnly = true;   // a second run of this file (fallback) uses the app's copy
    window.__hmInApp = true;       // the server's copy still has to know it runs inside the TV app
    var localSrc = src.href, t0 = Date.now();
    var runLocal = function () { var s = document.createElement('script'); s.src = localSrc; document.head.appendChild(s); };
    (function waitForServer() {
      var a = window.ApiClient;
      if (!(a && a.serverAddress && a.serverAddress())) {
        if (Date.now() - t0 < 30000) setTimeout(waitForServer, 300); else runLocal();
        return;
      }
      var x = new XMLHttpRequest();
      x.open('GET', a.getUrl('HaiMedia/web/files.json'));
      x.timeout = 6000;
      x.onload = function () {
        var v = null;
        try { v = x.status === 200 && JSON.parse(x.responseText).version; } catch (e) { v = null; }
        if (!v) return runLocal();
        var css = document.createElement('link');
        css.rel = 'stylesheet'; css.href = a.getUrl('HaiMedia/web/hm.css') + '?v=' + encodeURIComponent(v);
        document.head.appendChild(css);
        var js = document.createElement('script');
        js.src = a.getUrl('HaiMedia/web/hm-core.js') + '?v=' + encodeURIComponent(v);
        js.onerror = function () { css.remove(); runLocal(); };
        document.head.appendChild(js);
      };
      x.onerror = x.ontimeout = runLocal;
      x.send();
    })();
    return;
  }
  // TV app: opened (or reloaded) while Jellyfin was restarting, jellyfin-web stops at "Server Unavailable" and never
  // retries, so it looked logged out after every server restart. The saved login is still there: once the server
  // answers again, reload once. Idle after a real sign-out (jellyfin-web then drops the saved token).
  if ((BUNDLED || window.__hmInApp) && !window.__hmWatchdog) {
    window.__hmWatchdog = true;
    var savedServer = function () {
      try {
        var c = JSON.parse(localStorage.getItem('jellyfin_credentials') || '{}');
        var s = (c.Servers || []).filter(function (x) { return x && x.AccessToken && x.UserId; })
          .sort(function (a, b) { return (b.DateLastAccessed || 0) - (a.DateLastAccessed || 0); })[0];
        return s ? (s.ManualAddress || s.LocalAddress || s.RemoteAddress || '') : '';
      } catch (e) { return ''; }
    };
    setInterval(function () {
      var a = window.ApiClient;
      if (a && a.getCurrentUserId && a.getCurrentUserId()) return;   // signed in: nothing to do
      var url = savedServer();
      if (!url) return;
      try { if (Date.now() - Number(sessionStorage.getItem('hm-watchdog-at') || 0) < 30000) return; } catch (e) { /* no storage */ }
      var x = new XMLHttpRequest();
      x.open('GET', url.replace(/\/+$/, '') + '/System/Info/Public');
      x.timeout = 4000;
      x.onload = function () {
        if (x.status !== 200) return;
        try { sessionStorage.setItem('hm-watchdog-at', String(Date.now())); } catch (e) { /* no storage */ }
        location.reload();
      };
      x.send();
    }, 5000);
  }

  // Player sliders in Firefox (volume and time bar): on every pointer move jellyfin-web re-shows the OSD and, finding
  // a range input "not focusable", focuses the pause button; Firefox ends a range drag as soon as the slider loses
  // focus (Chrome keeps dragging). While a slider is pressed, focus calls that would move the focus away are ignored.
  if (!window.__hmVolumeDrag) {
    window.__hmVolumeDrag = true;
    var VOL_SEL = '.osdVolumeSlider, .nowPlayingBarVolumeSlider, .nowPlayingVolumeSlider, .osdPositionSlider, .nowPlayingBarPositionSlider, .nowPlayingPositionSlider';
    var pressed = null;
    document.addEventListener('pointerdown', function (e) {
      var el = e.target && e.target.closest && e.target.closest(VOL_SEL);
      if (!el) return;
      pressed = el;
    }, true);
    var nativeFocus = HTMLElement.prototype.focus;
    HTMLElement.prototype.focus = function () {
      if (pressed && this !== pressed && pressed.isConnected) return;
      return nativeFocus.apply(this, arguments);
    };
    var release = function () { pressed = null; };
    document.addEventListener('pointerup', release, true);
    document.addEventListener('pointercancel', release, true);
    window.addEventListener('blur', release);
  }

  function modernBrowser() {
    try { new Function('var o={a:{b:1}};var c={...o};async function f(){await 0}return o?.a?.b??c.a.b'); return true; } catch (e) { return false; }
  }

  // Icons are ligatures of jellyfin-web's icon font; hide them (CSS, html:not(.hm-icons)) until it has loaded
  (function () {
    var done = function () { document.documentElement.classList.add('hm-icons'); };
    setTimeout(done, 6000);
    try { if (document.fonts && document.fonts.load) document.fonts.load('24px "Material Icons"').then(done, done); else done(); } catch (e) { done(); }
  })();

  var pages = new Map();          // id → { id, title, icon, render }
  var homeSections = [];          // { id, order, render }
  var pageHooks = [];             // { name, cb }
  var hostEl = null;              // container of the current Hai Media page
  var lastViewKey = '';

  // ---------- small helpers ----------
  function el(html) {
    var t = document.createElement('template');
    t.innerHTML = String(html).trim();
    return t.content.firstElementChild;
  }

  function lang() {
    var l = (document.documentElement.getAttribute('lang') || navigator.language || 'en').toLowerCase();
    return l.indexOf('nl') === 0 ? 'nl' : 'en';
  }

  function t(nl, en) { return lang() === 'nl' ? nl : en; }

  function text(v) { return typeof v === 'function' ? v() : v; }

  function esc(s) {
    return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }

  function api() { return window.ApiClient; }

  function authHeaders(extra) {
    var h = extra || {};
    var a = api();
    if (a && typeof a.setRequestHeaders === 'function') a.setRequestHeaders(h);
    else if (a && a.accessToken && a.accessToken()) h.Authorization = 'MediaBrowser Token="' + a.accessToken() + '"';
    return h;
  }

  function apiUrl(path) { return api().getUrl(path); }

  function log() {
    var args = Array.prototype.slice.call(arguments);
    args.unshift('[HaiMedia]');
    console.debug.apply(console, args);
  }

  // ---------- routing ----------
  // jellyfin-web 12 uses hash routes: #/home, #/details?id=…, #/video. Our pages live at #/home?hm=<page>:
  // jellyfin-web only shows its hamburger + drawer on routes it knows, so an own route (#/haimedia) got the
  // desktop app bar on phones. The old #/haimedia?page=… links still work (redirected).
  function route() {
    var r = rawRoute();
    if (r.name === 'home' && r.params.hm) {
      var p = Object.assign({}, r.params, { page: r.params.hm }); delete p.hm;
      return { name: 'haimedia', path: r.path, params: p };
    }
    return r;
  }

  function hashFor(id, params) {
    var q = new URLSearchParams(Object.assign({ hm: id }, params || {}));
    q.delete('page');
    return '#/home?' + q.toString();
  }

  function rawRoute() {
    var h = location.hash || '';
    var m = h.match(/^#!?\/?([^?]*)(\?(.*))?$/);
    var path = (m && m[1] || '').replace(/\.html$/, '').replace(/\/$/, '');
    var params = {};
    new URLSearchParams(m && m[3] || '').forEach(function (v, k) { params[k] = v; });
    var name = path.split('/').pop() || 'home';
    return { name: name.toLowerCase(), path: path, params: params };
  }

  var ALIASES = { details: ['itemdetails'], itemdetails: ['details'], video: ['videoosd'], videoosd: ['video'] };

  function firePage(name, view, params) {
    var names = [name].concat(ALIASES[name] || []);
    pageHooks.forEach(function (h) {
      if (names.indexOf(h.name) === -1) return;
      try { h.cb(view, params); } catch (e) { console.error('[HaiMedia] onPage(' + h.name + ')', e); }
    });
  }

  function onViewShow(view, params) {
    var r = route();
    var p = Object.assign({}, r.params, params || {});
    lastViewKey = location.hash;
    if (r.name === 'haimedia') return; // our own pages are handled by showPage()
    hidePage();
    if (r.name === 'home' || r.name === 'index') ensureHomeSections(view);
    firePage(r.name, view, p);
  }

  // jellyfin-web fires `viewshow` on the view element for its classic pages.
  document.addEventListener('viewshow', function (e) {
    var d = e.detail || {};
    onViewShow(e.target, d.params);
  }, true);

  // React pages (and our own route) don't fire viewshow: fall back to hashchange.
  window.addEventListener('hashchange', function () {
    var key = location.hash;
    setTimeout(function () {
      if (redirectOldRoute()) return;
      var r = route();
      if (r.name === 'haimedia') { showPage(r.params); return; }
      if (lastViewKey !== key) {
        var wasOurs = hostEl && !hostEl.hidden;
        hidePage();
        lastViewKey = key;
        var view = document.querySelector('.mainAnimatedPage:not(.hide)') || document.querySelector('#reactRoot') || document.body;
        // From one of our pages back to plain #/home: jellyfin-web keeps the same view (no viewshow)
        if (wasOurs && (r.name === 'home' || r.name === 'index')) ensureHomeSections(view);
        firePage(r.name, view, r.params);
      }
    }, 350);
  });

  // ---------- pages ----------
  function registerPage(def) {
    if (!def || !def.id || typeof def.render !== 'function') throw new Error('registerPage needs { id, render }');
    pages.set(def.id, def);
    renderMenus();
    var r = route();
    if (r.name === 'haimedia' && r.params.page === def.id) showPage(r.params);
  }

  function navigate(id, params) {
    var target = hashFor(id, params);
    if (location.hash === target) showPage(route().params); else location.hash = target;
  }

  function redirectOldRoute() {
    var r = rawRoute();
    if (r.name !== 'haimedia' || !r.params.page) return false;
    var p = Object.assign({}, r.params); var id = p.page; delete p.page;
    location.replace(location.pathname + location.search + hashFor(id, p));
    return true;
  }

  function showPage(params) {
    var def = pages.get(params.page);
    if (!def) return; // the module may register later; registerPage() re-checks
    if (!hostEl) {
      hostEl = el('<div class="hm-page-host" role="main"></div>');
      document.body.appendChild(hostEl);
      if (window.MutationObserver) new MutationObserver(tvStops).observe(hostEl, { childList: true, subtree: true });
      // TV header has no background of its own: give it one once the page scrolls under it (hm.css)
      hostEl.addEventListener('scroll', function () {
        var on = hostEl.scrollTop > 8;
        if (document.documentElement.classList.contains('hm-scrolled') !== on) document.documentElement.classList.toggle('hm-scrolled', on);
      }, { passive: true });
    }
    document.documentElement.classList.add('hm-page-open');
    hostEl.innerHTML = '';
    hostEl.scrollTop = 0;
    var container = el('<div class="hm-page" data-hm-page="' + esc(def.id) + '"></div>');
    hostEl.appendChild(container);
    hostEl.hidden = false;
    var title = text(def.title) || 'Hai Media';
    document.title = title;
    // (not in jellyfin-web's TV layout: there the logo sits in that spot and the title ran over it)
    var headerTitle = document.querySelector('.skinHeader .pageTitle');
    if (headerTitle && !document.documentElement.classList.contains('layout-tv')) headerTitle.textContent = title;
    markActiveMenu(def.id);
    try { def.render(container, params); } catch (e) { console.error('[HaiMedia] render(' + def.id + ')', e); }
  }

  // TV layout: Home/Favorites are tabs of the home view, so pressing one on our page (#/home?hm=…) only switched
  // the hidden home tab and the remote got stuck on our page. Leave our page for the home view, on that tab.
  document.addEventListener('click', function (e) {
    var tab = e.target && e.target.closest && e.target.closest('.skinHeader .emby-tab-button, .headerTabs .emby-tab-button');
    if (!tab) return;
    if (tab.classList.contains('hm-tab-req')) { e.preventDefault(); e.stopPropagation(); navigate('requests'); return; }
    if (!hostEl || hostEl.hidden) return;
    var idx = parseInt(tab.getAttribute('data-index'), 10) || 0;
    location.hash = '#/home' + (idx > 0 ? '?tab=' + idx : '');
  }, true);

  // TV layout: the remote moves focus between focusable elements and the page scrolls to follow. Blocks without
  // anything focusable (Logbook's numbers, chart and lists) could never be reached, so the page couldn't scroll
  // past them. Make such blocks focus stops: only leaf blocks (a stop inside a stop traps the focus) and never a
  // <header> element (jellyfin-web treats focus inside a HEADER as being in the app bar and jumps back).
  var tvStopTimer = 0;
  function tvStops() {
    clearTimeout(tvStopTimer);
    tvStopTimer = setTimeout(function () {
      if (!hostEl || hostEl.hidden || !document.documentElement.classList.contains('layout-tv')) return;
      var sel = 'button, a[href], input, select, textarea, [tabindex]';
      hostEl.querySelectorAll('.hm-page section, .hm-page .hm-lb-body > *').forEach(function (b) {
        if (b.tagName === 'HEADER' || b.closest('header') || b.querySelector('section')) return;
        if (b.hasAttribute('tabindex') || b.querySelector(sel) || !b.offsetHeight) return;
        b.tabIndex = 0;
        b.classList.add('hm-tvstop', 'focusable');
      });
    }, 300);
  }

  // TV layout: our own arrow-key navigation while one of our pages is open. On the Samsung app (Tizen user agent)
  // jellyfin-web's focusManager only searches its own view, so "down" from the header never entered our page and,
  // once inside, left/right/up got stuck after a few moves. We handle the arrows here (capture phase, before
  // jellyfin-web's window listener, which skips defaultPrevented events) and leave everything else to jellyfin-web.
  var TV_FOCUSABLE = 'button:not([disabled]), a[href], input:not([type=hidden]), select, textarea, .focusable';
  function tvVisible(el) {
    if (!el.offsetParent && getComputedStyle(el).position !== 'fixed') return false;
    var r = el.getBoundingClientRect();
    return r.width > 0 && r.height > 0;
  }
  function tvCandidates(root) {
    return Array.prototype.filter.call(root.querySelectorAll(TV_FOCUSABLE), function (el) {
      return el.getAttribute('tabindex') !== '-1' && !el.disabled && tvVisible(el);
    });
  }
  // Nearest element in a direction, like jellyfin-web's focusManager.nav: must lie beyond the source edge;
  // overlap on the other axis counts as distance 0 there. Left/right stay within the row (vertical overlap).
  function tvNearest(from, list, dir) {
    var a = from.getBoundingClientRect(), ax = a.left + a.width / 2, ay = a.top + a.height / 2;
    var best = null, bestD = Infinity, cand = [];
    list.forEach(function (el) {
      if (el === from || el.contains(from) || from.contains(el)) return;
      var b = el.getBoundingClientRect(), bx = b.left + b.width / 2, by = b.top + b.height / 2;
      var overlapX = b.left < a.right - 1 && b.right > a.left + 1, overlapY = b.top < a.bottom - 1 && b.bottom > a.top + 1;
      var dx, dy;
      if (dir === 'down') { if (b.top < a.bottom - 2 || b.bottom <= a.bottom) return; dy = b.top - a.bottom; dx = overlapX ? 0 : Math.abs(bx - ax); }
      else if (dir === 'up') { if (b.bottom > a.top + 2 || b.top >= a.top) return; dy = a.top - b.bottom; dx = overlapX ? 0 : Math.abs(bx - ax); }
      else if (dir === 'right') { if (!overlapY || b.left < a.right - 2) return; dx = b.left - a.right; dy = Math.abs(by - ay); }
      else { if (!overlapY || b.right > a.left + 2) return; dx = a.left - b.right; dy = Math.abs(by - ay); }
      cand.push({ el: el, dx: dx, dy: dy });
    });
    if (!cand.length) return null;
    if (dir === 'up' || dir === 'down') {
      // Nearest band first, then nearest sideways: otherwise a row of pills above the cards (right-aligned filters,
      // "See all") lost to the cards of the row above and could never be reached.
      var minDy = Infinity; cand.forEach(function (c) { minDy = Math.min(minDy, c.dy); });
      var band = cand.filter(function (c) { return c.dy <= minDy + 48; });
      // Only what is on screen sideways (a card half outside the row made the row scroll for no reason)
      var vw = window.innerWidth || document.documentElement.clientWidth;
      var onScreen = band.filter(function (c) { var q = c.el.getBoundingClientRect(); return q.left >= -2 && q.right <= vw + 2; });
      if (onScreen.length) band = onScreen;
      // Coming from pills/"See all" into a row of cards: start at the row's first visible card, like TV apps do
      var cards = band.filter(function (c) { return c.el.classList.contains('hm-card'); });
      if (cards.length === band.length && !from.classList.contains('hm-card')) {
        cards.sort(function (x, y) { return x.el.getBoundingClientRect().left - y.el.getBoundingClientRect().left; });
        return cards[0].el;
      }
      band.forEach(function (c) { var d = c.dx * 3 + c.dy; if (d < bestD) { bestD = d; best = c.el; } });
    } else {
      cand.forEach(function (c) { var d = c.dx * 3 + c.dy; if (d < bestD) { bestD = d; best = c.el; } });
    }
    return best;
  }
  // TV: a pill click may redraw its whole row (counts, filters): put the focus back on the same pill
  document.addEventListener('click', function (e) {
    if (!document.documentElement.classList.contains('layout-tv')) return;
    var chip = e.target && e.target.closest && e.target.closest('.hm-chip');
    if (!chip) return;
    var label = chip.textContent.replace(/\s*·.*$/, '').trim(), r = chip.getBoundingClientRect();
    [60, 250, 700].forEach(function (ms) {
      setTimeout(function () {
        var a = document.activeElement;
        if (a && a !== document.body && a.isConnected) return;
        var best = null, bestD = Infinity;
        Array.prototype.forEach.call(document.querySelectorAll('.hm-chip'), function (c) {
          if (!tvVisible(c) || c.textContent.replace(/\s*·.*$/, '').trim() !== label) return;
          var q = c.getBoundingClientRect(), d = Math.abs(q.top - r.top) + Math.abs(q.left - r.left);
          if (d < bestD) { bestD = d; best = c; }
        });
        if (best) { try { best.focus({ preventScroll: true }); } catch (x) { best.focus(); } }
      }, ms);
    });
  }, true);

  function tvFocus(el) {
    try { el.focus({ preventScroll: true }); } catch (e) { el.focus(); }
    try { el.scrollIntoView({ block: 'center', inline: 'nearest', behavior: 'auto' }); } catch (e) { el.scrollIntoView(false); }
  }
  var TV_KEYS = { ArrowDown: 'down', ArrowUp: 'up', ArrowLeft: 'left', ArrowRight: 'right', Down: 'down', Up: 'up', Left: 'left', Right: 'right' };
  var TV_CODES = { 40: 'down', 38: 'up', 37: 'left', 39: 'right' };
  window.addEventListener('keydown', function (e) {
    if (!document.documentElement.classList.contains('layout-tv')) return;
    if (e.defaultPrevented || e.ctrlKey || e.altKey || e.metaKey || e.shiftKey) return;
    // Remote OK (Enter) on a checkbox: browsers only toggle checkboxes with Space
    if ((e.key === 'Enter' || e.keyCode === 13) && document.activeElement && document.activeElement.type === 'checkbox'
        && document.activeElement.closest('.hm-dialog, .hm-page-host, .hm-home')) {
      e.preventDefault(); e.stopPropagation();
      document.activeElement.click();
      return;
    }
    // Remote "Back" (Tizen 10009) / Escape with one of our dialogs open: close the dialog, don't leave the page
    if (e.keyCode === 10009 || e.key === 'XF86Back' || e.key === 'GoBack' || e.key === 'Back' || e.key === 'Escape') {
      var openDlg = Array.prototype.filter.call(document.querySelectorAll('.hm-dialog'), tvVisible).pop();
      if (openDlg) {
        e.preventDefault(); e.stopPropagation();
        var cancel = openDlg.querySelector('[data-x=cancel]');
        if (cancel) cancel.click(); else openDlg.remove();
      }
      return;
    }
    var dir = TV_KEYS[e.key] || TV_CODES[e.keyCode];
    if (!dir) return;
    // One of our dialogs (request seasons, confirm…) is open: the arrows stay inside it
    var dlgs = Array.prototype.filter.call(document.querySelectorAll('.hm-dialog'), tvVisible);
    if (dlgs.length) {
      var dlg = dlgs[dlgs.length - 1], ad = document.activeElement;
      if (ad && ad.tagName === 'INPUT' && ad.type !== 'checkbox' && (dir === 'left' || dir === 'right')) return;
      var td = dlg.contains(ad) ? tvNearest(ad, tvCandidates(dlg), dir) : tvCandidates(dlg)[0];
      e.preventDefault(); e.stopPropagation();
      if (td) { try { td.focus({ preventScroll: true }); } catch (x) { td.focus(); } try { td.scrollIntoView({ block: 'nearest' }); } catch (x) { /* old browser */ } }
      return;
    }
    if (!hostEl || hostEl.hidden) {
      // Our rows on jellyfin-web's home ("New on …", filter pills): up/down between pills and cards inside them;
      // leaving the section stays jellyfin-web's job.
      var a0 = document.activeElement, sec = a0 && a0.closest && a0.closest('.hm-home');
      if (!sec || (dir !== 'up' && dir !== 'down')) return;
      var t0 = tvNearest(a0, tvCandidates(sec), dir);
      if (!t0) return;
      e.preventDefault(); e.stopPropagation();
      tvFocus(t0);
      return;
    }
    if (document.querySelector('.dialogContainer .dialog.opened')) return;   // jellyfin-web dialogs keep their own navigation
    var act = document.activeElement;
    var inHost = act && hostEl.contains(act);
    var header = document.querySelector('.skinHeader');
    var inHeader = act && header && header.contains(act);
    if (inHost && act.tagName === 'INPUT' && (dir === 'left' || dir === 'right')) return;   // move the text cursor
    var target = null;
    if (inHost) {
      target = tvNearest(act, tvCandidates(hostEl), dir);
      if (!target && dir === 'up' && header) target = header.querySelector('.emby-tab-button-active') || tvCandidates(header)[0];
      if (!target && (dir === 'left' || dir === 'right' || dir === 'down')) { e.preventDefault(); e.stopPropagation(); return; }   // edge: stay put
    } else if (dir === 'down' && (inHeader || !act || act === document.body || !act.offsetParent)) {
      var list = tvCandidates(hostEl);
      var top = Infinity; list.forEach(function (el) { top = Math.min(top, el.getBoundingClientRect().top); });
      var row = list.filter(function (el) { return el.getBoundingClientRect().top < top + 8; });
      target = (inHeader ? tvNearest(act, row, 'down') : null) || row[0];
    }
    if (!target) return;   // header left/right and the rest: jellyfin-web
    e.preventDefault(); e.stopPropagation();
    tvFocus(target);
  }, true);

  function hidePage() {
    if (!hostEl || hostEl.hidden) return;
    hostEl.hidden = true;
    hostEl.innerHTML = '';
    document.documentElement.classList.remove('hm-page-open', 'hm-scrolled');
    markActiveMenu(null);
  }

  // ---------- menu entries (drawer + header) ----------
  // Admin-only pages (registerPage({ admin: true })): in the menu only for Jellyfin administrators, per signed-in user
  var adminByUser = {};
  function isAdmin() {
    var a = window.ApiClient, uid = a && a.getCurrentUserId && a.getCurrentUserId();
    if (!uid) return Promise.resolve(false);
    if (!adminByUser[uid]) {
      adminByUser[uid] = Promise.resolve(a.getCurrentUser ? a.getCurrentUser() : null)
        .then(function (u) { return !!(u && u.Policy && u.Policy.IsAdministrator); }, function () { return false; });
      adminByUser[uid].then(function (yes) { adminKnown[uid] = yes; if (yes) renderMenus(); });
    }
    return adminByUser[uid];
  }
  var adminKnown = {};
  function adminNow() {
    var a = window.ApiClient, uid = a && a.getCurrentUserId && a.getCurrentUserId();
    if (!uid) return false;
    if (!(uid in adminKnown)) isAdmin();
    return adminKnown[uid] === true;
  }

  function menuPages() {
    // Menu order: `order` (lower first), then registration order. Requests 10, Logbook 20.
    return Array.from(pages.values()).filter(function (p) { return p.icon && (!p.admin || adminNow()); })
      .map(function (p, i) { return { p: p, i: i }; })
      .sort(function (a, b) { return ((a.p.order != null ? a.p.order : 100) - (b.p.order != null ? b.p.order : 100)) || (a.i - b.i); })
      .map(function (x) { return x.p; });
  }

  function renderMenus() {
    var list = menuPages();
    // main drawer
    var drawer = document.querySelector('.mainDrawer .mainDrawer-scrollContainer');
    if (drawer) {
      var box = drawer.querySelector('.hm-drawer');
      if (!list.length) { if (box) box.remove(); }
      else {
        if (!box) {
          box = el('<div class="hm-drawer verticalSection"></div>');
          var anchor = drawer.querySelector('.libraryMenuOptions') || drawer.querySelector('.customMenuOptions');
          if (anchor && anchor.nextSibling) anchor.parentNode.insertBefore(box, anchor.nextSibling); else drawer.appendChild(box);
        }
        var sig = list.map(function (p) { return p.id + ':' + text(p.title); }).join('|') + lang();
        if (box.dataset.sig !== sig) {
          box.dataset.sig = sig;
          box.innerHTML = '<h3 class="sidebarHeader">Hai Media</h3>' + list.map(function (p) {
            return '<a is="emby-linkbutton" class="navMenuOption lnkMediaFolder hm-nav" data-hm-page="' + esc(p.id) + '" href="' + pageHref(p) + '">'
              + '<span class="material-icons navMenuOptionIcon ' + esc(p.icon) + '" aria-hidden="true"></span>'
              + '<span class="navMenuOptionText">' + esc(text(p.title)) + '</span></a>';
          }).join('');
        }
      }
    }
    // header buttons (left of the user button)
    var right = document.querySelector('.skinHeader .headerRight');
    if (right) {
      list.forEach(function (p) {
        if (right.querySelector('.hm-header-btn[data-hm-page="' + p.id + '"]')) return;
        var b = el('<button type="button" is="paper-icon-button-light" class="headerButton headerButtonRight hm-header-btn" data-hm-page="' + esc(p.id) + '">'
          + '<span class="material-icons ' + esc(p.icon) + '" aria-hidden="true"></span></button>');
        b.title = text(p.title);
        b.setAttribute('aria-label', text(p.title));
        b.addEventListener('click', function () { navigate(p.id); });
        var user = right.querySelector('.headerUserButton');
        right.insertBefore(b, user || null);
      });
    }
    renderMuiMenus(list);
    tvHeaderSwap();
  }

  // TV layout (Samsung app): the big second header tab becomes "+ Requests"; Favorites (that tab's old job, tab 1 of
  // the home view) moves to a heart button on the right, where our Requests icon was.
  function tvHeaderSwap() {
    var on = document.documentElement.classList.contains('layout-tv') && pages.has('requests');
    document.documentElement.classList.toggle('hm-tvswap', on);
    if (!on) return;
    var tab = document.querySelector('.skinHeader .emby-tab-button[data-index="1"]');
    if (tab) {
      var fg = tab.querySelector('.emby-button-foreground') || tab;
      var label = text(pages.get('requests').title);
      if (fg.getAttribute('data-hm-label') !== label) {
        fg.setAttribute('data-hm-label', label);
        fg.textContent = label;   // the icon is the tab's own ::before (hm.css swaps jellyfin-web's heart for a plus)
      }
      if (!tab.classList.contains('hm-tab-req')) {
        tab.classList.add('hm-tab-req');
        // jellyfin-web marks tab 1 active when Favorites shows; that tab now says Requests, so keep it honest
        if (window.MutationObserver) new MutationObserver(function () { syncTabState(); }).observe(tab, { attributes: true, attributeFilter: ['class'] });
      }
    }
    var right = document.querySelector('.skinHeader .headerRight');
    if (right && !right.querySelector('.hm-fav-btn')) {
      var b = el('<button type="button" is="paper-icon-button-light" class="headerButton headerButtonRight hm-fav-btn">'
        + '<span class="material-icons favorite_border" aria-hidden="true"></span></button>');
      b.title = t('Favorieten', 'Favorites');
      b.setAttribute('aria-label', b.title);
      b.addEventListener('click', function () { location.hash = '#/home?tab=1'; });
      right.insertBefore(b, right.querySelector('.headerUserButton') || null);
    }
    syncTabState();
  }

  function syncTabState() {
    var tab = document.querySelector('.skinHeader .hm-tab-req');
    if (!tab) return;
    var onReq = currentPageId() === 'requests';
    if (tab.classList.contains('emby-tab-button-active') !== onReq) tab.classList.toggle('emby-tab-button-active', onReq);
    var home = document.querySelector('.skinHeader .emby-tab-button[data-index="0"]');
    if (home && onReq && home.classList.contains('emby-tab-button-active')) home.classList.remove('emby-tab-button-active');
    var fav = document.querySelector('.skinHeader .hm-fav-btn');
    if (fav) fav.classList.toggle('hm-active', !currentPageId() && /[?&]tab=1\b/.test(location.hash));
  }

  function setText(node, t) { if (node && node.textContent !== t) node.textContent = t; }

  function keepOrder(parent, sel, list) {
    var have = Array.prototype.map.call(parent.querySelectorAll(':scope > ' + sel), function (x) { return x.dataset.hmPage; });
    var want = list.map(function (p) { return p.id; }).filter(function (id) { return have.indexOf(id) >= 0; });
    var kids = parent.children, tail = Array.prototype.slice.call(kids, kids.length - want.length).map(function (x) { return x.dataset.hmPage; });
    if (tail.join('|') === want.join('|')) return;
    want.forEach(function (id) { var x = parent.querySelector(':scope > ' + sel + '[data-hm-page="' + id + '"]'); if (x) parent.appendChild(x); });
  }

  function pageHref(p) { return hashFor(p.id); }

  // jellyfin-web 12 renders its app bar and drawer with React/MUI. We add plain elements next to React's own
  // (React leaves foreign siblings alone) and copy the classes of an existing entry so they look native.
  function renderMuiMenus(list) {
    // app bar: library links on wide screens
    var stack = document.querySelector('header.MuiAppBar-root .MuiToolbar-root > .MuiStack-root');
    if (stack) {
      var model = Array.prototype.slice.call(stack.querySelectorAll('a.MuiButton-root')).filter(function (a) { return !a.classList.contains('hm-mui-link'); }).pop();
      list.forEach(function (p) {
        var a = stack.querySelector('.hm-mui-link[data-hm-page="' + p.id + '"]');
        if (!a && model) {
          var iconWrap = model.querySelector('.MuiButton-startIcon');
          a = el('<a class="hm-mui-link hm-nav" data-hm-page="' + esc(p.id) + '" href="' + pageHref(p) + '">'
            + '<span class="' + esc(iconWrap ? iconWrap.className : 'MuiButton-startIcon') + '"><span class="material-icons ' + esc(p.icon) + '" aria-hidden="true"></span></span>'
            + '<span class="hm-mui-text"></span></a>');
          a.className = model.className.replace(/\bMui-selected\b/g, '') + ' hm-mui-link hm-nav';
          stack.appendChild(a);
        }
        if (a) setText(a.querySelector('.hm-mui-text'), text(p.title));
      });
      // Keep our links in menu order (pages register one by one, in load order). Only move when the order is
      // wrong: every move is a DOM mutation that wakes our observer again (endless loop = hover flicker).
      keepOrder(stack, '.hm-mui-link', list);
    }
    // drawer (phones, or the menu button): first list = Home/Favorites. Not in the admin dashboard's drawer:
    // Requests and Logbook are viewer pages, they only cluttered the server settings menu.
    var admin = /^#\/(dashboard|configurationpage)\b/i.test(location.hash);
    if (admin) Array.prototype.forEach.call(document.querySelectorAll('.MuiDrawer-paper .hm-mui-item'), function (x) { x.remove(); });
    var ul = admin ? null : document.querySelector('.MuiDrawer-paper ul.MuiList-root');
    if (ul) {
      var li = Array.prototype.slice.call(ul.querySelectorAll(':scope > li')).filter(function (x) { return !x.classList.contains('hm-mui-item'); }).pop();
      var btn = li && li.querySelector('a.MuiListItemButton-root');
      list.forEach(function (p) {
        var item = ul.querySelector('.hm-mui-item[data-hm-page="' + p.id + '"]');
        if (!item && btn) {
          var iconDiv = btn.querySelector('.MuiListItemIcon-root');
          var textDiv = btn.querySelector('.MuiListItemText-root');
          var span = textDiv && textDiv.querySelector('span, p, h6');
          item = el('<li class="hm-mui-item" data-hm-page="' + esc(p.id) + '"><a class="hm-nav" data-hm-page="' + esc(p.id) + '" href="' + pageHref(p) + '">'
            + '<div class="' + esc(iconDiv ? iconDiv.className : '') + '"><span class="material-icons ' + esc(p.icon) + '" aria-hidden="true"></span></div>'
            + '<div class="' + esc(textDiv ? textDiv.className : '') + '"><span class="' + esc(span ? span.className : '') + ' hm-mui-text"></span></div></a></li>');
          item.className = li.className + ' hm-mui-item';
          item.firstChild.className = btn.className.replace(/\bMui-selected\b/g, '') + ' hm-nav';
          ul.appendChild(item);
        }
        if (item) setText(item.querySelector('.hm-mui-text'), text(p.title));
      });
      keepOrder(ul, '.hm-mui-item', list);
    }
    markActiveMenu(currentPageId());
  }

  function currentPageId() {
    var r = route();
    return r.name === 'haimedia' ? r.params.page : null;
  }

  function markActiveMenu(id) {
    document.querySelectorAll('.hm-mui-item > a, .hm-mui-link').forEach(function (a) {
      var on = a.dataset.hmPage === id;
      if (a.classList.contains('Mui-selected') !== on) a.classList.toggle('Mui-selected', on);
    });
    document.querySelectorAll('.hm-nav, .hm-header-btn').forEach(function (a) {
      // (header buttons only get hm-active: themes fill .navMenuOption-selected with the accent, and our accent-
      // coloured active icon vanished on it)
      a.classList.toggle('navMenuOption-selected', a.dataset.hmPage === id && !a.classList.contains('hm-header-btn'));
      a.classList.toggle('hm-active', a.dataset.hmPage === id);
    });
    syncTabState();
  }

  // ---------- home sections ----------
  function addHomeSection(def) {
    if (!def || !def.id || typeof def.render !== 'function') throw new Error('addHomeSection needs { id, render }');
    homeSections = homeSections.filter(function (s) { return s.id !== def.id; });
    homeSections.push({ id: def.id, order: def.order || 0, render: def.render });
    homeSections.sort(function (a, b) { return a.order - b.order; });
    var r = route();
    if (r.name === 'home') {
      var view = document.querySelector('.mainAnimatedPage:not(.hide) .homeSectionsContainer');
      if (view) ensureHomeSections(view.closest('.page') || document, true);
    }
  }

  // jellyfin-web renders home rows as .section0….sectionN in the order of the user's display preferences
  // (usersettings/emby: homesection0…), defaulting to this order. "resume" = Continue watching.
  var DEFAULT_HOME = ['smalllibrarytiles', 'resume', 'resumeaudio', 'resumebook', 'livetv', 'nextup', 'latestmedia'];
  // Our home rows go after Next Up (or after Continue Watching when the user has no Next Up row)
  var resumeIndex = { user: null, index: 1, nextUp: 5 };

  function loadHomeOrder() {
    var a = api();
    var u = a && a.getCurrentUserId && a.getCurrentUserId();
    if (!u || resumeIndex.user === u) return Promise.resolve(resumeIndex.index);
    resumeIndex.user = u;
    return a.getDisplayPreferences('usersettings', u, 'emby').then(function (dp) {
      var prefs = (dp && dp.CustomPrefs) || {};
      var order = [];
      for (var i = 0; i < 10; i++) order.push(prefs['homesection' + i] || DEFAULT_HOME[i] || 'none');
      resumeIndex.index = order.indexOf('resume');
      resumeIndex.nextUp = order.indexOf('nextup');
      resumeIndex.order = order;
      return resumeIndex.index;
    }, function () { return resumeIndex.index; });
  }

  function resumeSection(container) {
    if (resumeIndex.nextUp >= 0) {
      var n = container.querySelector(':scope > .section' + resumeIndex.nextUp);
      if (n) return n;
    }
    if (resumeIndex.index >= 0) {
      var s = container.querySelector(':scope > .section' + resumeIndex.index);
      if (s) return s;
    }
    return null;
  }

  // Cards the same size as jellyfin-web's own (its widths depend on the screen and the theme): measure a native card
  function matchCardSizes(container, host) {
    var p = container.querySelector('.overflowPortraitCard .cardScalable');
    var w = container.querySelector('.overflowBackdropCard .cardScalable');
    if (p && p.offsetWidth) host.style.setProperty('--hm-card-w', p.offsetWidth + 'px');
    if (w && w.offsetWidth) host.style.setProperty('--hm-wide-w', w.offsetWidth + 'px');
  }

  function placeHost(container, host) {
    matchCardSizes(container, host);
    var resume = resumeSection(container);
    if (resume) {
      if (resume.nextSibling !== host) container.insertBefore(host, resume.nextSibling);
    } else if (host.parentNode !== container) {
      container.insertBefore(host, container.firstChild);
    }
  }

  function ensureHomeSections(view, rerender) {
    if (!homeSections.length || !view) return;
    var tries = 0;
    loadHomeOrder().then(function attempt() {
      var container = view.querySelector ? view.querySelector('.homeSectionsContainer') : null;
      if (!container || !container.children.length) {
        if (tries++ < 40) setTimeout(attempt, 250);
        return;
      }
      var host = container.querySelector(':scope > .hm-home-sections');
      var fresh = !host;
      if (fresh) host = el('<div class="hm-home-sections"></div>');
      placeHost(container, host);
      // jellyfin-web fills its rows later: measure its cards again once they're there
      [800, 2500, 6000].forEach(function (ms) { setTimeout(function () { matchCardSizes(container, host); }, ms); });
      if (!window.__hmResize) {
        window.__hmResize = true;
        var rt = 0;
        window.addEventListener('resize', function () {
          clearTimeout(rt);
          rt = setTimeout(function () {
            var c = document.querySelector('.homeSectionsContainer'); var h = c && c.querySelector(':scope > .hm-home-sections');
            if (h) matchCardSizes(c, h);
          }, 200);
        });
      }
      if (fresh || rerender || !view.__hmRendered) renderHomeSections(host);
      view.__hmRendered = true;
      if (!container.__hmObserver) {
        // jellyfin-web rebuilds the sections on every show and loads rows lazily: keep our block in place.
        var pending = false;
        container.__hmObserver = new MutationObserver(function () {
          if (pending) return;
          pending = true;
          requestAnimationFrame(function () {
            pending = false;
            var h = container.querySelector(':scope > .hm-home-sections');
            if (!h) { h = el('<div class="hm-home-sections"></div>'); placeHost(container, h); renderHomeSections(h); }
            else placeHost(container, h);
          });
        });
        container.__hmObserver.observe(container, { childList: true });
      }
    });
  }

  function renderHomeSections(host) {
    host.innerHTML = '';
    homeSections.forEach(function (s) {
      var box = el('<div class="hm-home-section verticalSection" data-hm-section="' + esc(s.id) + '"></div>');
      host.appendChild(box);
      try { s.render(box); } catch (e) { console.error('[HaiMedia] home section ' + s.id, e); }
    });
  }

  // ---------- page hooks ----------
  function onPage(name, cb) {
    pageHooks.push({ name: String(name).toLowerCase(), cb: cb });
  }

  // ---------- Seerr proxy ----------
  function seerr(path, opts) {
    opts = opts || {};
    var method = (opts.method || 'GET').toUpperCase();
    var headers = authHeaders({ Accept: 'application/json' });
    var init = { method: method, headers: headers };
    if (opts.body !== undefined) {
      headers['Content-Type'] = 'application/json';
      init.body = typeof opts.body === 'string' ? opts.body : JSON.stringify(opts.body);
    }
    return fetch(apiUrl('HaiMedia/Seerr/' + String(path).replace(/^\/+/, '')), init).then(function (res) {
      return res.text().then(function (txt) {
        var data = null;
        try { data = txt ? JSON.parse(txt) : null; } catch (e) { data = null; }
        if (!res.ok) throw { status: res.status, message: (data && data.message) || res.statusText || 'HTTP ' + res.status };
        return data;
      });
    });
  }

  // ---------- module loading ----------
  function loadCss(file) {
    if (document.querySelector('link[data-hm="' + file + '"]')) return;
    var l = document.createElement('link');
    l.rel = 'stylesheet';
    l.href = assetUrl(file);
    l.dataset.hm = file;
    document.head.appendChild(l);
  }

  function loadJs(file) {
    return new Promise(function (resolve) {
      var s = document.createElement('script');
      s.src = assetUrl(file);
      s.async = false; // execute in list order
      s.dataset.hm = file;
      s.onload = function () { resolve(true); };
      s.onerror = function () {
        // Bundled app without this module (added in a newer plugin version): take the server's copy
        if (BUNDLED && !s.dataset.retry && api()) {
          s.dataset.retry = '1'; s.remove();
          var r = document.createElement('script'); r.src = api().getUrl('HaiMedia/web/' + file); r.async = false;
          r.onload = function () { resolve(true); };
          r.onerror = function () { console.warn('[HaiMedia] could not load ' + file); resolve(false); };
          document.head.appendChild(r); return;
        }
        console.warn('[HaiMedia] could not load ' + file); resolve(false);
      };
      document.head.appendChild(s);
    });
  }

  function whenSignedIn() {
    return new Promise(function (resolve) {
      (function tick() {
        var a = api();
        if (a && typeof a.accessToken === 'function' && a.accessToken() && a.getCurrentUserId && a.getCurrentUserId()) resolve(a);
        else setTimeout(tick, 300);
      })();
    });
  }

  var HaiMedia = {
    version: VERSION,
    get api() { return window.ApiClient; },
    get lang() { return lang(); },
    t: t,
    config: { seerrEnabled: false, features: { requests: false, home: false, logbook: false, seriesTracks: false } },
    ready: false,
    seerr: seerr,
    isAdmin: isAdmin,
    registerPage: registerPage,
    navigate: navigate,
    addHomeSection: addHomeSection,
    onPage: onPage,
    el: el,
    // extras (not in the contract, safe to ignore): asset base URL, escaping, auth headers for fetch()
    base: BASE,
    /** True inside an app that bundles the client (Samsung TV), also when it runs the server's copy there. */
    bundled: BUNDLED || !!window.__hmInApp,
    esc: esc,
    authHeaders: authHeaders,
    /** The user's home section order (jellyfin-web's homesection0…9), e.g. ['smalllibrarytiles', 'resume', …]. */
    homeOrder: function () { return loadHomeOrder().then(function () { return resumeIndex.order || DEFAULT_HOME.slice(); }); },
  };
  window.HaiMedia = HaiMedia;

  // Re-add menu entries when jellyfin-web rebuilds the drawer/header (sign-in, user switch).
  var menuTimer = 0;
  new MutationObserver(function () {
    if (menuTimer || !pages.size) return;
    menuTimer = setTimeout(function () { menuTimer = 0; renderMenus(); }, 200);
  }).observe(document.documentElement, { childList: true, subtree: true });

  // Plugin updated while this tab stayed open (or the browser restored an old tab): the page still runs the old
  // scripts. The server tells us its asset version; differs → reload once (index.html is no-cache, so a reload
  // picks up the new ?v=). Checked at start and when the tab comes back, never during video playback.
  function staleAssets(serverV) {
    if (BUNDLED || !serverV || serverV === ASSET_V) return false;
    var key = 'hm-reloaded-for';
    try { if (sessionStorage.getItem(key) === serverV) return false; sessionStorage.setItem(key, serverV); } catch (e) { return false; }
    if (route().name === 'video') return false;
    log('new plugin version', ASSET_V, '→', serverV, '- reloading');
    location.reload();
    return true;
  }
  var lastVersionCheck = Date.now();
  document.addEventListener('visibilitychange', function () {
    if (document.visibilityState !== 'visible' || Date.now() - lastVersionCheck < 5 * 60 * 1000 || !window.ApiClient) return;
    lastVersionCheck = Date.now();
    var a = window.ApiClient;
    a.getJSON(a.getUrl('HaiMedia/Config')).then(function (cfg) { if (cfg) staleAssets(cfg.version); }).catch(function () {});
  });

  whenSignedIn().then(function (a) {
    return a.getJSON(a.getUrl('HaiMedia/Config')).catch(function (e) {
      console.warn('[HaiMedia] /HaiMedia/Config failed', e);
      return null;
    });
  }).then(function (cfg) {
    if (cfg && staleAssets(cfg.version)) return new Promise(function () {}); // reloading
    if (cfg) {
      HaiMedia.config = { seerrEnabled: !!cfg.seerrEnabled, features: cfg.features || HaiMedia.config.features, version: cfg.version };
    }
    var mods = (cfg && cfg.modules) || [];
    mods.forEach(function (m) { if (m.css) loadCss(m.css); });
    return Promise.all(mods.map(function (m) { return loadJs(m.js); }));
  }).then(function () {
    HaiMedia.ready = true;
    document.dispatchEvent(new CustomEvent('haimedia:ready'));
    log('ready', VERSION, ASSET_V);
    renderMenus();
    redirectOldRoute();
    var r = route();
    if (r.name === 'haimedia') showPage(r.params);
    else {
      var view = document.querySelector('.mainAnimatedPage:not(.hide)');
      if (view) onViewShow(view, r.params);
    }
  });
})();
