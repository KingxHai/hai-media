/*
 * Hai Media for Web — announcements: messages from the administrator above the home page. They are written in the
 * Hai Media app (Admin) and live in the plugin (HaiMedia/Announcements); closing one counts for all your devices. GPL-3.0.
 */
(function () {
  'use strict';
  var FRESH_MS = 60 * 1000;
  var cache = null;   // { user, at, items }

  function api() { return window.ApiClient; }
  function t(nl, en) { return window.HaiMedia.t(nl, en); }
  function uid() { var a = api(); return (a && a.getCurrentUserId && a.getCurrentUserId()) || ''; }
  function el(tag, cls, text) { var e = document.createElement(tag); e.className = cls; if (text != null) e.textContent = text; return e; }

  function load() {
    var who = uid(), a = api();
    if (!who) return Promise.resolve([]);
    if (cache && cache.user === who && Date.now() - cache.at < FRESH_MS) return Promise.resolve(cache.items);
    return a.getJSON(a.getUrl('HaiMedia/Announcements')).then(function (r) {
      cache = { user: who, at: Date.now(), items: (r && r.items) || [] };
      return cache.items;
    });
  }

  function close(item, row, box) {
    var a = api();
    a.ajax({ type: 'POST', url: a.getUrl('HaiMedia/Announcements/' + item.id + '/Close'), dataType: 'json' }).then(null, function () { /* comes back next time */ });
    if (cache) cache.items = cache.items.filter(function (x) { return x.id !== item.id; });
    row.remove();
    var next = box.querySelector('.hm-ann__close');
    if (next) next.focus();
    if (!box.children.length) box.remove();
  }

  function build(items) {
    var box = el('section', 'hm-ann');
    box.setAttribute('aria-label', t('Mededelingen', 'Announcements'));
    items.forEach(function (it) {
      var row = el('div', 'hm-ann__item' + (it.sticky ? ' hm-ann__item--sticky' : ''));
      var ic = el('span', 'material-icons hm-ann__icon', 'campaign'); ic.setAttribute('aria-hidden', 'true');
      var body = el('div', 'hm-ann__body');
      if (it.title) body.appendChild(el('div', 'hm-ann__title', it.title));
      if (it.text) body.appendChild(el('div', 'hm-ann__text', it.text));
      row.appendChild(ic); row.appendChild(body);
      if (!it.sticky) {
        var b = el('button', 'hm-ann__close');
        b.type = 'button'; b.title = t('Sluiten', 'Close'); b.setAttribute('aria-label', t('Sluiten', 'Close'));
        var x = el('span', 'material-icons', 'close'); x.setAttribute('aria-hidden', 'true'); b.appendChild(x);
        b.addEventListener('click', function () { close(it, row, box); });
        row.appendChild(b);
      }
      box.appendChild(row);
    });
    return box;
  }

  function mount(view) {
    var tries = 0, token = view.__hmAnn = {};
    (function attempt() {
      if (view.__hmAnn !== token) return;
      var container = view.querySelector ? view.querySelector('.homeSectionsContainer') : null;
      if (!container) { if (tries++ < 40) setTimeout(attempt, 250); return; }
      load().then(function (items) {
        if (view.__hmAnn !== token) return;
        var parent = container.parentNode, sig = JSON.stringify(items), old = parent.querySelector('.hm-ann');
        if (old && old.__hmSig === sig) return;
        if (old) old.remove();
        if (!items.length) return;
        var box = build(items); box.__hmSig = sig;
        parent.insertBefore(box, parent.firstChild);   // above the featured carousel
      }).catch(function () { /* server too old or unreachable: nothing to show */ });
    })();
  }

  function start() {
    var HM = window.HaiMedia, current = function () { return document.querySelector('.homePage:not(.hide)') || document.querySelector('.mainAnimatedPage:not(.hide)'); };
    HM.onPage('home', mount); HM.onPage('index', mount);
    var v = current();
    if (v && v.querySelector('.homeSectionsContainer')) mount(v);
    // a tab or TV that stays open on the home page: look again when it comes back, and every 10 minutes
    var again = function () { var p = current(); if (!document.hidden && p && p.querySelector('.homeSectionsContainer')) mount(p); };
    document.addEventListener('visibilitychange', again);
    setInterval(again, 10 * 60 * 1000);
  }
  if (window.HaiMedia && window.HaiMedia.config) start();
  else document.addEventListener('haimedia:ready', start, { once: true });
})();
