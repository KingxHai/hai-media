/*
 * Hai Media for Web — audio/subtitle language per series (hm-series-tracks.js). GPL-3.0.
 *
 * Shared with the Android app through the user's Jellyfin DisplayPreferences:
 *   id "haimedia-series-tracks", client "haimedia", CustomPrefs[<seriesId without dashes>] = "a=<lang>;s=<lang|off>"
 *
 * How the web applies it (jellyfin-web 12.4 exposes no playback hooks, so this works on the network layer):
 * - Every POST /Items/{id}/PlaybackInfo for an episode without explicit track indexes gets the series choice:
 *   the request body gets AudioStreamIndex/SubtitleStreamIndex (so a transcode uses the right tracks) and the
 *   response's MediaSources get DefaultAudioStreamIndex/DefaultSubtitleStreamIndex (jellyfin-web plays and shows
 *   those). This covers every way to start an episode without picking tracks: series "Play", Next up and
 *   Continue watching cards, the next episode in the player.
 * - The episode page fills its track pickers from the item (GET /Users/{u}/Items/{id}): for episodes of a series
 *   with a choice, its MediaSources' Default*StreamIndex are rewritten, so the pickers show the choice and
 *   "Play" sends it explicitly.
 * - Changes are saved when the user picks another track on the episode page, or in the player (seen as a
 *   changed AudioStreamIndex/SubtitleStreamIndex in the /Sessions/Playing reports).
 */
(function () {
  'use strict';
  var PREF_ID = 'haimedia-series-tracks';
  var CLIENT = 'haimedia';
  var PI_RE = /\/Items\/([0-9a-fA-F-]{32,36})\/PlaybackInfo/i;
  var REPORT_RE = /\/Sessions\/Playing(\/Progress)?(\?|$)/i;

  // ISO 639-2/B → 639-2/T, and common 639-1 → 639-2/T, so "dut", "nld" and "nl" all match.
  var B2T = { alb: 'sqi', arm: 'hye', baq: 'eus', bur: 'mya', chi: 'zho', cze: 'ces', dut: 'nld', fre: 'fra', geo: 'kat', ger: 'deu', gre: 'ell', ice: 'isl', mac: 'mkd', mao: 'mri', may: 'msa', per: 'fas', rum: 'ron', slo: 'slk', tib: 'bod', wel: 'cym' };
  var ONE = { en: 'eng', nl: 'nld', de: 'deu', fr: 'fra', es: 'spa', it: 'ita', pt: 'por', ja: 'jpn', ko: 'kor', zh: 'zho', sv: 'swe', no: 'nor', nb: 'nob', da: 'dan', fi: 'fin', pl: 'pol', ru: 'rus', tr: 'tur', ar: 'ara', hi: 'hin', cs: 'ces', el: 'ell', he: 'heb', hu: 'hun', ro: 'ron', uk: 'ukr', vi: 'vie', th: 'tha', id: 'ind' };

  function normLang(l) {
    if (!l) return '';
    l = String(l).toLowerCase().split(/[-_]/)[0];
    if (l.length === 2) return ONE[l] || l;
    return B2T[l] || l;
  }

  function dashless(id) { return String(id || '').replace(/-/g, '').toLowerCase(); }

  function parse(v) {
    var out = {};
    String(v || '').split(';').forEach(function (part) {
      var kv = part.split('=');
      var k = (kv[0] || '').trim();
      var val = (kv[1] || '').trim();
      if ((k === 'a' || k === 's') && val) out[k] = val;
    });
    return out;
  }

  function format(p) {
    var parts = [];
    if (p.a) parts.push('a=' + p.a);
    if (p.s) parts.push('s=' + p.s);
    return parts.join(';');
  }

  // ---------- DisplayPreferences ----------
  var prefs = { map: null, loaded: 0, loading: null };

  function uid() { return window.ApiClient.getCurrentUserId(); }

  function loadPrefs(maxAgeMs) {
    var fresh = prefs.map && Date.now() - prefs.loaded < (maxAgeMs == null ? 30000 : maxAgeMs);
    if (fresh) return Promise.resolve(prefs.map);
    if (prefs.loading) return prefs.loading;
    prefs.loading = window.ApiClient.getDisplayPreferences(PREF_ID, uid(), CLIENT).then(function (dp) {
      prefs.map = (dp && dp.CustomPrefs) || {};
      prefs.loaded = Date.now();
      return prefs.map;
    }, function () { return prefs.map || {}; }).then(function (m) { prefs.loading = null; return m; });
    return prefs.loading;
  }

  function prefFor(seriesId) {
    return loadPrefs().then(function (m) { return parse(m[dashless(seriesId)]); });
  }

  // Read-modify-write on a fresh copy so a choice made in the app in the meantime isn't lost.
  // One save at a time: two quick picks (audio, then subtitles) would otherwise both read the old value.
  var saveChain = Promise.resolve();
  function savePref(seriesId, change) {
    var run = function () { return savePrefNow(seriesId, change); };
    saveChain = saveChain.then(run, run);
    return saveChain;
  }

  function savePrefNow(seriesId, change) {
    var a = window.ApiClient;
    return a.getDisplayPreferences(PREF_ID, uid(), CLIENT).then(function (dp) {
      dp = dp || {};
      dp.Id = dp.Id || PREF_ID;
      dp.Client = CLIENT;
      dp.CustomPrefs = dp.CustomPrefs || {};
      var key = dashless(seriesId);
      var p = parse(dp.CustomPrefs[key]);
      if ('a' in change) { if (change.a) p.a = change.a; else delete p.a; }
      if ('s' in change) { if (change.s) p.s = change.s; else delete p.s; }
      var v = format(p);
      if (v) dp.CustomPrefs[key] = v; else delete dp.CustomPrefs[key];
      return a.updateDisplayPreferences(PREF_ID, dp, uid(), CLIENT).then(function () {
        prefs.map = dp.CustomPrefs;
        prefs.loaded = Date.now();
        console.debug('[HaiMedia] series tracks saved', key, v || '(automatic)');
        document.dispatchEvent(new CustomEvent('haimedia:series-tracks', { detail: { seriesId: key, value: v } }));
      });
    }).catch(function (e) { console.warn('[HaiMedia] saving series tracks failed', e); });
  }

  // ---------- items ----------
  var items = new Map();
  function getItem(id) {
    id = dashless(id);
    if (!items.has(id)) {
      var p = window.ApiClient.getItem(uid(), id).catch(function () { items.delete(id); return null; });
      items.set(id, p);
    }
    return items.get(id);
  }

  function streamsOf(item, mediaSourceId) {
    var sources = (item && item.MediaSources) || [];
    var src = sources.find(function (s) { return dashless(s.Id) === dashless(mediaSourceId); }) || sources[0];
    return (src && src.MediaStreams) || (item && item.MediaStreams) || [];
  }

  /** Stream indexes for a series choice within one media source; undefined = leave automatic. */
  function choose(streams, p) {
    var out = {};
    if (p.a) {
      var want = normLang(p.a);
      var audio = streams.filter(function (s) { return s.Type === 'Audio' && normLang(s.Language) === want; });
      audio.sort(function (x, y) { return (y.IsDefault ? 1 : 0) - (x.IsDefault ? 1 : 0); });
      if (audio.length) out.audio = audio[0].Index;
    }
    if (p.s === 'off') out.subtitle = -1;
    else if (p.s) {
      var ws = normLang(p.s);
      var subs = streams.filter(function (s) { return s.Type === 'Subtitle' && normLang(s.Language) === ws; });
      // prefer full subtitles over forced ones, then the default flag
      subs.sort(function (x, y) {
        return ((x.IsForced ? 1 : 0) - (y.IsForced ? 1 : 0)) || ((y.IsDefault ? 1 : 0) - (x.IsDefault ? 1 : 0));
      });
      if (subs.length) out.subtitle = subs[0].Index;
    }
    return out;
  }

  function enabled() {
    var H = window.HaiMedia;
    return H && H.config && H.config.features && H.config.features.seriesTracks !== false && window.ApiClient && window.ApiClient.getCurrentUserId();
  }

  function withTimeout(p, ms) {
    return Promise.race([p, new Promise(function (r) { setTimeout(function () { r(null); }, ms); })]);
  }

  function getParam(url, name) {
    try { return new URL(url, location.href).searchParams.get(name); } catch (e) { return null; }
  }

  /**
   * Decides what to do with a PlaybackInfo call. Resolves to null (leave it alone) or
   * { body: <new body string>, patch(responseText) → responseText }.
   */
  function planPlaybackInfo(url, body) {
    if (!enabled()) return Promise.resolve(null);
    var m = PI_RE.exec(url);
    if (!m) return Promise.resolve(null);
    var data;
    try { data = body ? JSON.parse(body) : {}; } catch (e) { return Promise.resolve(null); }
    var qa = getParam(url, 'audioStreamIndex') || getParam(url, 'AudioStreamIndex');
    var qs = getParam(url, 'subtitleStreamIndex') || getParam(url, 'SubtitleStreamIndex');
    // jellyfin-web sends "" for an empty picker (e.g. Play on a series page): that is not a choice.
    var set = function (v) { return v != null && v !== ''; };
    var hasA = set(data.AudioStreamIndex) || set(qa);
    var hasS = set(data.SubtitleStreamIndex) || set(qs);
    if (hasA && hasS) return Promise.resolve(null); // explicit choice (track picker, player menu)
    return withTimeout(getItem(m[1]).then(function (item) {
      if (!item || item.Type !== 'Episode' || !item.SeriesId) return null;
      return prefFor(item.SeriesId).then(function (p) {
        if (!p.a && !p.s) return null;
        var pick = choose(streamsOf(item, data.MediaSourceId), p);
        if (!hasA && pick.audio != null) data.AudioStreamIndex = pick.audio;
        if (!hasS && pick.subtitle != null) data.SubtitleStreamIndex = pick.subtitle;
        return {
          body: JSON.stringify(data),
          patch: function (text) {
            try {
              var res = JSON.parse(text);
              (res.MediaSources || []).forEach(function (src) {
                var c = choose(src.MediaStreams || [], p);
                if (!hasA && c.audio != null) src.DefaultAudioStreamIndex = c.audio;
                if (!hasS && c.subtitle != null) src.DefaultSubtitleStreamIndex = c.subtitle;
              });
              return JSON.stringify(res);
            } catch (e) { return text; }
          },
        };
      });
    }).catch(function () { return null; }), 2500);
  }

  // ---------- remember changes made in the player ----------
  var lastTracks = new Map(); // itemId → { a, s, src }

  function onReport(url, body) {
    if (!enabled() || !body) return;
    var d;
    try { d = JSON.parse(body); } catch (e) { return; }
    if (!d.ItemId || (d.AudioStreamIndex == null && d.SubtitleStreamIndex == null)) return;
    var id = dashless(d.ItemId);
    var now = { a: d.AudioStreamIndex, s: d.SubtitleStreamIndex == null ? -1 : d.SubtitleStreamIndex, src: d.MediaSourceId };
    var prev = lastTracks.get(id);
    lastTracks.set(id, now);
    if (!prev) return;
    var change = {};
    var changedA = now.a != null && prev.a != null && now.a !== prev.a;
    var changedS = now.s !== prev.s;
    if (!changedA && !changedS) return;
    getItem(id).then(function (item) {
      if (!item || item.Type !== 'Episode' || !item.SeriesId) return;
      var streams = streamsOf(item, now.src);
      if (changedA) {
        var as = streams.find(function (s) { return s.Index === now.a; });
        if (as && as.Language && as.Language !== 'und') change.a = as.Language;
      }
      if (changedS) {
        if (now.s === -1) change.s = 'off';
        else {
          var ss = streams.find(function (s) { return s.Index === now.s; });
          if (ss && ss.Language && ss.Language !== 'und') change.s = ss.Language;
        }
      }
      if (Object.keys(change).length) savePref(item.SeriesId, change);
    });
  }

  // ---------- item responses: the episode page fills its track pickers from the item's MediaSources ----------
  var ITEM_RE = /\/(?:Users\/[0-9a-fA-F-]+\/)?Items\/([0-9a-fA-F]{32}|[0-9a-fA-F-]{36})(?:\?|$)/;

  function patchItemText(text) {
    if (!prefs.map || !text || text.indexOf('"Episode"') < 0) return text;
    try {
      var it = JSON.parse(text);
      if (!it || it.Type !== 'Episode' || !it.SeriesId) return text;
      var p = parse(prefs.map[dashless(it.SeriesId)]);
      if (!p.a && !p.s) return text;
      (it.MediaSources || []).forEach(function (src) {
        var c = choose(src.MediaStreams || [], p);
        if (c.audio != null) src.DefaultAudioStreamIndex = c.audio;
        if (c.subtitle != null) src.DefaultSubtitleStreamIndex = c.subtitle;
      });
      return JSON.stringify(it);
    } catch (e) { return text; }
  }

  function planItem() {
    var had = !!prefs.map;
    var ready = loadPrefs(); // cached for 30 s
    // With an older copy in hand, don't hold the request up for the refresh.
    return (had ? Promise.resolve(null) : withTimeout(ready, 1500)).then(function () { return { patch: patchItemText }; });
  }

  /** null = leave the request alone; otherwise a Promise of null or { body?, patch(text) → text }. */
  function planRequest(method, url, body) {
    if (!enabled()) return null;
    if (method === 'POST' && typeof body === 'string') {
      if (REPORT_RE.test(url)) { onReport(url, body); return null; }
      if (PI_RE.test(url)) return planPlaybackInfo(url, body);
      return null;
    }
    if (method === 'GET' && ITEM_RE.test(url)) return planItem();
    return null;
  }

  // ---------- network hooks (XHR: jellyfin-web's SDK/axios; fetch: jellyfin-apiclient) ----------
  var XHR = XMLHttpRequest.prototype;
  var origOpen = XHR.open;
  var origSend = XHR.send;
  var textDesc = Object.getOwnPropertyDescriptor(XHR, 'responseText');
  var respDesc = Object.getOwnPropertyDescriptor(XHR, 'response');

  XHR.open = function (method, url, async) {
    this.__hm = { method: String(method || 'GET').toUpperCase(), url: String(url), sync: async === false };
    return origOpen.apply(this, arguments);
  };

  function installPatch(xhr, patch) {
    var cache = null;
    var patched = function () {
      var raw = textDesc.get.call(xhr);
      if (xhr.readyState !== 4 || xhr.status !== 200) return raw;
      if (cache === null) cache = patch(raw);
      return cache;
    };
    Object.defineProperty(xhr, 'responseText', { configurable: true, get: patched });
    Object.defineProperty(xhr, 'response', {
      configurable: true,
      get: function () {
        var r = respDesc.get.call(xhr);
        if (xhr.readyState !== 4 || xhr.status !== 200) return r;
        if (typeof r === 'string') return patched();
        if (r && typeof r === 'object' && (xhr.responseType === 'json')) { try { return JSON.parse(patch(JSON.stringify(r))); } catch (e) { return r; } }
        return r;
      },
    });
  }

  XHR.send = function (body) {
    var xhr = this;
    var info = xhr.__hm;
    var plan = null;
    try { plan = info && !info.sync ? planRequest(info.method, info.url, body) : null; } catch (e) { plan = null; }
    if (!plan) return origSend.apply(this, arguments);
    plan.then(function (pl) {
      if (pl) {
        installPatch(xhr, pl.patch);
        origSend.call(xhr, pl.body !== undefined ? pl.body : body);
      } else origSend.call(xhr, body);
    }, function () { origSend.call(xhr, body); });
  };

  var origFetch = window.fetch;
  window.fetch = function (input, init) {
    var plan = null;
    try {
      var url = typeof input === 'string' ? input : (input && input.url) || '';
      var method = String((init && init.method) || (input && input.method) || 'GET').toUpperCase();
      var body = init && typeof init.body === 'string' ? init.body : null;
      if (typeof input === 'string' || method === 'GET') plan = planRequest(method, url, body);
    } catch (e) { plan = null; }
    if (!plan) return origFetch.apply(window, arguments);
    var args = arguments;
    return plan.then(function (pl) {
      if (!pl) return origFetch.apply(window, args);
      var nextInit = pl.body !== undefined ? Object.assign({}, init, { body: pl.body }) : init;
      return origFetch.call(window, input, nextInit).then(function (res) {
        if (res.status !== 200) return res;
        return res.text().then(function (txt) {
          return new Response(pl.patch(txt), { status: res.status, statusText: res.statusText, headers: res.headers });
        });
      });
    }, function () { return origFetch.apply(window, args); });
  };

  // ---------- episode page: save picker changes + a small hint ----------
  function langName(code) {
    try {
      var two = Object.keys(ONE).find(function (k) { return ONE[k] === normLang(code); });
      var dn = new Intl.DisplayNames([window.HaiMedia.lang], { type: 'language' });
      return dn.of(two || code) || code;
    } catch (e) { return code; }
  }

  function describe(p) {
    var t = window.HaiMedia.t;
    var parts = [];
    if (p.a) parts.push(t('audio ', 'audio ') + langName(p.a));
    if (p.s) parts.push(p.s === 'off' ? t('ondertitels uit', 'subtitles off') : t('ondertitels ', 'subtitles ') + langName(p.s));
    return parts.join(' · ');
  }

  function showHint(view, seriesId) {
    var box = view.querySelector('.trackSelections');
    if (!box) return;
    prefFor(seriesId).then(function (p) {
      var hint = view.querySelector('.hm-tracks-hint');
      if (!p.a && !p.s) { if (hint) hint.remove(); return; }
      if (!hint) {
        hint = window.HaiMedia.el('<p class="hm-tracks-hint"><span class="material-icons waves" aria-hidden="true"></span><span></span></p>');
        box.appendChild(hint);
      }
      hint.lastChild.textContent = window.HaiMedia.t('Voor deze serie: ', 'For this series: ') + describe(p);
    });
  }

  function hookDetails(view, params) {
    if (!enabled() || !params || !params.id) return;
    getItem(params.id).then(function (item) {
      var oldPickers = view.querySelector('.hm-series-tracks');
      if (item && item.Type === 'Series') { view.__hmItem = item; renderSeriesPickers(view, item); return; }
      if (oldPickers) oldPickers.remove();
      if (!item || item.Type !== 'Episode' || !item.SeriesId) {
        var old = view.querySelector('.hm-tracks-hint');
        if (old) old.remove();
        return;
      }
      view.__hmItem = item;
      loadPrefs(0).then(function () { showHint(view, item.SeriesId); });
      if (view.__hmTracksHooked) return;
      view.__hmTracksHooked = true;
      // jellyfin-web reuses the view element: always read the current item at change time.
      view.addEventListener('change', function (e) {
        var sel = e.target;
        if (!sel || !sel.classList) return; // programmatic .value changes fire no event
        var it = view.__hmItem;
        if (!it || it.Type !== 'Episode') return;
        var source = view.querySelector('.selectSource');
        var streams = streamsOf(it, source && source.value);
        var idx = parseInt(sel.value, 10);
        if (sel.classList.contains('selectAudio')) {
          var a = streams.find(function (s) { return s.Index === idx; });
          if (a && a.Language && a.Language !== 'und') savePref(it.SeriesId, { a: a.Language }).then(function () { showHint(view, it.SeriesId); });
        } else if (sel.classList.contains('selectSubtitles')) {
          var change = null;
          if (idx === -1) change = { s: 'off' };
          else {
            var s = streams.find(function (x) { return x.Index === idx; });
            if (s && s.Language && s.Language !== 'und') change = { s: s.Language };
          }
          if (change) savePref(it.SeriesId, change).then(function () { showHint(view, it.SeriesId); });
        }
      }, true);
    });
  }

  // ---------- series page: two pickers for all episodes (same markup as the episode page's track pickers) ----------
  function seriesLanguages(seriesId) {
    var a = window.ApiClient;
    return a.getJSON(a.getUrl('Shows/' + seriesId + '/Episodes', { UserId: uid(), Fields: 'MediaStreams', Limit: 6, IsMissing: false }))
      .then(function (res) {
        var audio = [], subs = [];
        ((res && res.Items) || []).forEach(function (ep) {
          (ep.MediaStreams || []).forEach(function (m) {
            var l = normLang(m.Language);
            if (!l || l === 'und') return;
            if (m.Type === 'Audio' && audio.indexOf(l) < 0) audio.push(l);
            if (m.Type === 'Subtitle' && subs.indexOf(l) < 0) subs.push(l);
          });
        });
        return { audio: audio, subs: subs };
      }, function () { return { audio: [], subs: [] }; });
  }

  function pickerHtml(cls, label, options, value) {
    var esc = window.HaiMedia.esc;
    return '<div class="selectContainer ' + cls + 'Container trackSelectionFieldContainer flex-shrink-zero">'
      + '<label class="selectLabel">' + esc(label) + '</label>'
      + '<select class="' + cls + ' detailTrackSelect emby-select-withcolor emby-select hm-series-select" aria-label="' + esc(label) + '">'
      + options.map(function (o) { return '<option value="' + esc(o[0]) + '"' + (o[0] === value ? ' selected' : '') + '>' + esc(o[1]) + '</option>'; }).join('')
      + '</select><div class="selectArrowContainer"><span class="selectArrow material-icons keyboard_arrow_down" aria-hidden="true"></span></div></div>';
  }

  function renderSeriesPickers(view, item) {
    var t = window.HaiMedia.t;
    var token = {};
    view.__hmSeriesToken = token;
    Promise.all([seriesLanguages(item.Id), loadPrefs(0).then(function () { return prefFor(item.Id); })]).then(function (r) {
      if (view.__hmSeriesToken !== token) return; // navigated on meanwhile
      var langs = r[0], p = r[1];
      var a = langs.audio.slice(), s = langs.subs.slice();
      if (p.a && a.indexOf(normLang(p.a)) < 0) a.push(normLang(p.a));
      if (p.s && p.s !== 'off' && s.indexOf(normLang(p.s)) < 0) s.push(normLang(p.s));
      if (!a.length && !s.length) { var o = view.querySelector('.hm-series-tracks'); if (o) o.remove(); return; }
      var auto = t('Automatisch', 'Automatic');
      var html = '<p class="hm-series-tracks-title">' + window.HaiMedia.esc(t('Taal voor alle afleveringen', 'Language for all episodes')) + '</p>'
        + pickerHtml('selectAudio', t('Audio', 'Audio'), [['', auto]].concat(a.map(function (l) { return [l, langName(l)]; })), p.a ? normLang(p.a) : '')
        + pickerHtml('selectSubtitles', t('Ondertitels', 'Subtitles'), [['', auto], ['off', t('Uit', 'Off')]].concat(s.map(function (l) { return [l, langName(l)]; })),
          p.s === 'off' ? 'off' : (p.s ? normLang(p.s) : ''));
      var form = view.querySelector('.hm-series-tracks');
      if (!form) {
        form = document.createElement('form');
        form.className = 'trackSelections focuscontainer-x hm-series-tracks';
        form.addEventListener('submit', function (e) { e.preventDefault(); });
        form.addEventListener('change', function (e) {
          var sel = e.target, id = form.dataset.seriesId;
          if (!sel || !id) return;
          e.stopPropagation(); // not an episode track choice (the view-level listener)
          if (sel.classList.contains('selectAudio')) savePref(id, { a: sel.value || null });
          else if (sel.classList.contains('selectSubtitles')) savePref(id, { s: sel.value || null });
        });
        var native = view.querySelector('form.trackSelections:not(.hm-series-tracks)');
        if (native) native.parentNode.insertBefore(form, native.nextSibling);
        else (view.querySelector('.detailPagePrimaryContent') || view).appendChild(form);
      }
      form.dataset.seriesId = item.Id;
      form.innerHTML = html;
    });
  }

  function start() {
    window.HaiMedia.onPage('details', hookDetails);
    // expose for debugging / other modules
    window.HaiMedia.seriesTracks = { get: prefFor, save: savePref, parse: parse, format: format, normLang: normLang, choose: choose };
  }
  if (window.HaiMedia && window.HaiMedia.ready) start();
  else document.addEventListener('haimedia:ready', start, { once: true });
})();
