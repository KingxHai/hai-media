/*
 * Hai Media for Web — "Klaar mee" (done with it, may be deleted): a toggle button on movie and series pages. The marks
 * live in the plugin (HaiMedia/Done); administrators see them in Clean up (hm-cleanup.js). GPL-3.0.
 */
(function () {
  'use strict';
  var mine = null;       // Promise<Set<string>> of the current user's marked item ids (32 hex), null = not loaded
  var mineUser = null;
  var off = false;       // plugin answered 404: feature off → never show the button

  function api() { return window.ApiClient; }
  function t(nl, en) { return window.HaiMedia.t(nl, en); }
  function norm(id) { return String(id || '').replace(/-/g, '').toLowerCase(); }

  function loadMine() {
    var a = api(), uid = a && a.getCurrentUserId && a.getCurrentUserId();
    if (!uid) return Promise.resolve(new Set());
    if (mine && mineUser === uid) return mine;
    mineUser = uid;
    mine = a.getJSON(a.getUrl('HaiMedia/Done/Mine')).then(function (r) {
      return new Set(((r && r.items) || []).map(norm));
    }, function (e) {
      if (e && (e.status === 404 || (e.response && e.response.status === 404))) off = true;
      mine = null;
      return new Set();
    });
    return mine;
  }

  function setDone(id, done) {
    var a = api();
    return a.ajax({ type: 'POST', url: a.getUrl('HaiMedia/Done/' + norm(id)), contentType: 'application/json', data: JSON.stringify({ done: done }), dataType: 'json' })
      .then(function () { return loadMine().then(function (s) { if (done) s.add(norm(id)); else s.delete(norm(id)); }); });
  }

  function label(done) { return done ? t('Klaar mee ✓', 'Done ✓') : t('Klaar mee', 'Done with it'); }

  function paint(btn, done) {
    btn.classList.toggle('hm-done-btn--on', done);
    btn.setAttribute('aria-pressed', done ? 'true' : 'false');
    btn.title = done ? t('Gemarkeerd: de beheerder ziet dat dit weg mag. Klik om het terug te draaien.', 'Marked: the admin can see this may be deleted. Click to undo.')
      : t('Laat de beheerder weten dat je hiermee klaar bent en het weg mag', 'Let the admin know you are done with this and it may be deleted');
    btn.setAttribute('aria-label', label(done));
    var txt = btn.querySelector('.hm-done-btn__text');
    if (txt) txt.textContent = label(done);
    var ic = btn.querySelector('.material-icons');
    if (ic) ic.textContent = 'auto_delete';
  }

  function hook(view, params) {
    if (off || !params || !params.id) return;
    var a = api();
    var token = {};
    view.__hmDoneToken = token;
    Promise.all([a.getItem(a.getCurrentUserId(), params.id), loadMine()]).then(function (r) {
      var item = r[0], set = r[1];
      var old = view.querySelector('.hm-done-btn');
      if (view.__hmDoneToken !== token) return;
      if (off || !item || (item.Type !== 'Movie' && item.Type !== 'Series')) { if (old) old.remove(); return; }
      var tries = 0;
      (function place() {
        if (view.__hmDoneToken !== token) return;
        var row = view.querySelector('.mainDetailButtons');
        if (!row) { if (tries++ < 40) setTimeout(place, 150); return; }
        var btn = row.querySelector('.hm-done-btn');
        if (!btn) {
          btn = document.createElement('button');
          btn.type = 'button';
          btn.setAttribute('is', 'emby-button');
          btn.className = 'button-flat detailButton emby-button hm-done-btn';
          btn.innerHTML = '<div class="detailButton-content"><span class="material-icons detailButton-icon" aria-hidden="true"></span>'
            + '<span class="detailButton-text hm-done-btn__text"></span></div>';
          btn.addEventListener('click', function () {
            var id = btn.dataset.itemId, now = !btn.classList.contains('hm-done-btn--on');
            btn.disabled = true;
            setDone(id, now).then(function () {
              paint(btn, now);
              toast(now ? t('Gemarkeerd: de beheerder ziet dat dit weg mag', 'Marked: the admin can see this may be deleted') : t('Markering weggehaald', 'Mark removed'));
            }, function () { toast(t('Dat lukte niet. Probeer het later opnieuw.', "That didn't work. Try again later.")); })
              .then(function () { btn.disabled = false; });
          });
          row.appendChild(btn);
        }
        btn.dataset.itemId = item.Id;
        paint(btn, set.has(norm(item.Id)));
      })();
    });
  }

  function toast(text) {
    var el = document.createElement('div');
    el.className = 'hm-toast';
    el.setAttribute('role', 'status');
    el.textContent = text;
    document.body.appendChild(el);
    setTimeout(function () { el.classList.add('hm-toast--out'); }, 3000);
    setTimeout(function () { el.remove(); }, 3500);
  }

  function start() {
    var f = window.HaiMedia.config && window.HaiMedia.config.features;
    if (f && f.done === false) return;
    window.HaiMedia.onPage('details', hook);
    window.HaiMedia.done = { mine: loadMine, set: setDone };
  }
  if (window.HaiMedia && window.HaiMedia.ready) start();
  else document.addEventListener('haimedia:ready', start, { once: true });
})();
