/*
 * Hai Media for Web — featured carousel at the top of the home page (hm-hero.js). Replaces the Media Bar plugin.
 * Mix of personal picks (resume, next up, new, favourites) and some random available titles, sharp backdrops at the
 * real screen size, title logo, cross-fade, muted YouTube trailer after a few seconds (desktop/tablet), preloads the next slide, pauses on hover/focus/hidden tab,
 * ←/→ on the keyboard, thumbnails (desktop) or dots (phone). Play starts in this browser via a session command.
 * GPL-3.0.
 */
(function () {
  'use strict';
  var ROTATE_MS = 9000;
  var CACHE_MS = 10 * 60 * 1000;
  var HM, cache = null;

  function whenReady(f) {
    if (window.HaiMedia && window.HaiMedia.ready) f();
    else document.addEventListener('haimedia:ready', f, { once: true });
  }

  function api() { return window.ApiClient; }
  function uid() { return api().getCurrentUserId(); }
  function get(path, q) { return api().getJSON(api().getUrl(path, q)); }
  function esc(s) { return HM.esc(s); }
  function t(nl, en) { return HM.t(nl, en); }

  var FIELDS = 'Overview,Genres,ProductionYear,OfficialRating,CommunityRating,RunTimeTicks,ChildCount,ImageTags,BackdropImageTags,ParentBackdropImageTags,ParentLogoImageTag,UserData,Taglines,RemoteTrailers';
  var TRAILER_DELAY = 3500, TRAILER_MS = 32000;

  // ---------- data ----------
  function pick() {
    var u = uid();
    var base = { Fields: FIELDS, EnableImageTypes: 'Primary,Backdrop,Logo,Thumb', ImageTypeLimit: 1, EnableUserData: true };
    var q = function (o) { return Object.assign({}, base, o); };
    var safe = function (p) { return p.then(function (r) { return (r && r.Items) || r || []; }, function () { return []; }); };
    return Promise.all([
      safe(get('Users/' + u + '/Items/Resume', q({ Limit: 4, MediaTypes: 'Video' }))),
      safe(get('Shows/NextUp', q({ UserId: u, Limit: 4, EnableResumable: false }))),
      safe(get('Users/' + u + '/Items/Latest', q({ Limit: 8, IncludeItemTypes: 'Movie,Series' }))),
      safe(get('Users/' + u + '/Items', q({ Recursive: true, IncludeItemTypes: 'Movie,Series', Filters: 'IsFavorite,IsUnplayed', SortBy: 'Random', Limit: 3 }))),
      // Something the algorithm wouldn't pick: random unwatched titles that have a backdrop
      safe(get('Users/' + u + '/Items', q({ Recursive: true, IncludeItemTypes: 'Movie,Series', Filters: 'IsUnplayed', ImageTypes: 'Backdrop', SortBy: 'Random', Limit: 6 }))),
    ]).then(function (r) {
      var tag = function (list, kind) { return list.map(function (it) { return { it: it, kind: kind }; }); };
      var personal = interleave([tag(r[0], 'resume'), tag(r[1], 'next'), tag(r[2], 'new'), tag(r[3], 'fav')]);
      var random = tag(r[4], 'random');
      // Two personal, then one random (and so on), at most 10 slides, one per series/movie
      var out = [], seen = {}, pi = 0, ri = 0;
      while (out.length < 10 && (pi < personal.length || ri < random.length)) {
        var takeRandom = (out.length % 3 === 2 && ri < random.length) || pi >= personal.length;
        var s = takeRandom ? random[ri++] : personal[pi++];
        var key = s.it.SeriesId || s.it.Id;
        if (seen[key] || !backdropOf(s.it)) continue;
        seen[key] = true; out.push(s);
      }
      return out;
    });
  }

  function interleave(lists) {
    var out = [], i = 0, more = true;
    while (more) { more = false; lists.forEach(function (l) { if (i < l.length) { out.push(l[i]); more = true; } }); i++; }
    return out;
  }

  // Episodes use the series' backdrop and logo
  function backdropOf(it) {
    if (it.BackdropImageTags && it.BackdropImageTags.length) return { id: it.Id, tag: it.BackdropImageTags[0] };
    if (it.ParentBackdropItemId && it.ParentBackdropImageTags && it.ParentBackdropImageTags.length) return { id: it.ParentBackdropItemId, tag: it.ParentBackdropImageTags[0] };
    return null;
  }
  function logoOf(it) {
    if (it.ImageTags && it.ImageTags.Logo) return { id: it.Id, tag: it.ImageTags.Logo };
    if (it.ParentLogoItemId && it.ParentLogoImageTag) return { id: it.ParentLogoItemId, tag: it.ParentLogoImageTag };
    return null;
  }
  function backdropUrl(it) {
    var b = backdropOf(it); if (!b) return null;
    var w = Math.min(3840, Math.ceil(window.innerWidth * (window.devicePixelRatio || 1) / 320) * 320 || 1920);
    return api().getUrl('Items/' + b.id + '/Images/Backdrop/0', { maxWidth: w, quality: 92, tag: b.tag });
  }
  function logoUrl(it) {
    var l = logoOf(it); if (!l) return null;
    return api().getUrl('Items/' + l.id + '/Images/Logo', { maxWidth: 900, quality: 92, tag: l.tag });
  }

  function kicker(s) {
    var it = s.it;
    switch (s.kind) {
      case 'resume': return t('VERDER KIJKEN', 'CONTINUE WATCHING');
      case 'next': return t('VOLGENDE AFLEVERING', 'NEXT EPISODE');
      case 'new': return t('NIEUW TOEGEVOEGD', 'RECENTLY ADDED');
      case 'fav': return t('UIT JE FAVORIETEN', 'FROM YOUR FAVOURITES');
      default: return it.Type === 'Series' ? t('ZOMAAR EEN SERIE', 'A SHOW TO TRY') : t('ZOMAAR EEN FILM', 'A MOVIE TO TRY');
    }
  }
  function title(it) { return it.Type === 'Episode' ? (it.SeriesName || it.Name) : it.Name; }
  function ticksToTime(t) {
    var m = Math.round(t / 600000000); var h = Math.floor(m / 60);
    return h ? h + ' h ' + (m % 60) + ' min' : m + ' min';
  }
  function meta(it) {
    var parts = [];
    if (it.Type === 'Episode') {
      if (it.ParentIndexNumber != null && it.IndexNumber != null) parts.push('S' + it.ParentIndexNumber + ':E' + it.IndexNumber + (it.Name ? ' · ' + it.Name : ''));
    } else {
      if (it.ProductionYear) parts.push(it.ProductionYear);
      if (it.Type === 'Movie' && it.RunTimeTicks) parts.push(ticksToTime(it.RunTimeTicks));
      if (it.Type === 'Series' && it.ChildCount) parts.push(it.ChildCount === 1 ? t('1 seizoen', '1 season') : t(it.ChildCount + ' seizoenen', it.ChildCount + ' seasons'));
      if (it.OfficialRating) parts.push(it.OfficialRating);
      if (it.CommunityRating) parts.push('★ ' + it.CommunityRating.toFixed(1));
      if (it.Genres && it.Genres.length) parts.push(it.Genres.slice(0, 3).join(', '));
    }
    return parts.join('  ·  ');
  }
  function resumeTicks(it) { return (it.UserData && it.UserData.PlaybackPositionTicks) || 0; }

  // ---------- actions ----------
  function openDetails(it) {
    var sid = api().serverId ? api().serverId() : '';
    location.hash = '#/details?id=' + it.Id + (sid ? '&serverId=' + sid : '');
  }
  // Play in this browser: send a Play command to our own session (jellyfin-web obeys it like a remote command)
  function play(it) {
    var a = api(), dev = a.deviceId();
    return get('Sessions', { DeviceId: dev }).then(function (list) {
      var me = (list || []).find(function (s) { return s.DeviceId === dev; });
      if (!me) throw new Error('no session');
      var q = { playCommand: 'PlayNow', itemIds: it.Id };
      if (resumeTicks(it)) q.startPositionTicks = resumeTicks(it);
      return a.ajax({ type: 'POST', url: a.getUrl('Sessions/' + me.Id + '/Playing', q) });
    }).catch(function (e) { console.warn('[HaiMedia] hero play fallback', e); openDetails(it); });
  }
  function toggleFav(it, btn) {
    var on = !(it.UserData && it.UserData.IsFavorite);
    var a = api();
    return a.ajax({ type: on ? 'POST' : 'DELETE', url: a.getUrl('Users/' + uid() + '/FavoriteItems/' + it.Id) }).then(function () {
      it.UserData = Object.assign({}, it.UserData, { IsFavorite: on });
      btn.classList.toggle('hm-feat__icon--on', on);
      btn.querySelector('.material-icons').textContent = on ? 'favorite' : 'favorite_border';
    }).catch(function (e) { console.warn('[HaiMedia] favourite', e); });
  }

  // ---------- view ----------
  function build(slides) {
    var root = HM.el('<section class="hm-feat" tabindex="-1" aria-roledescription="carousel" aria-label="' + esc(t('Uitgelicht', 'Featured')) + '">'
      + '<div class="hm-feat__stage"><div class="hm-feat__img"></div><div class="hm-feat__img"></div><div class="hm-feat__video"></div><div class="hm-feat__shade"></div></div>'
      + '<button type="button" class="hm-feat__mute" hidden aria-pressed="false"><span class="material-icons" aria-hidden="true">volume_off</span></button>'
      + '<div class="hm-feat__body"></div>'
      + '<div class="hm-feat__nav"></div></section>');
    var imgs = root.querySelectorAll('.hm-feat__img'), body = root.querySelector('.hm-feat__body'), nav = root.querySelector('.hm-feat__nav');
    var cur = -1, front = 0, timer = 0, paused = false, startedAt = 0, remaining = ROTATE_MS;
    var videoBox = root.querySelector('.hm-feat__video'), muteBtn = root.querySelector('.hm-feat__mute');
    var trailerTimer = 0, frame = null, muted = true, playingTrailer = false, suspended = false;

    function yt(func, args) {
      if (!frame) return;
      try {
        if (frame.__bridge) {   // Apps2Samsung's YouTube helper on the TV: its own small command set
          var map = { mute: ['mute', true], unMute: ['mute', false], pauseVideo: ['pause'], playVideo: ['play'], stopVideo: ['stop'] };
          var c = map[func]; if (c) frame.contentWindow.postMessage({ __ytbridge_cmd: true, cmd: c[0], val: c[1] }, '*');
        } else frame.contentWindow.postMessage(JSON.stringify({ event: 'command', func: func, args: args || [] }), '*');
      } catch (e) { /* gone */ }
    }
    // Sound is always off when a trailer starts; turning it on only counts for that one trailer
    function setMuted(m) {
      muted = m;
      muteBtn.setAttribute('aria-pressed', String(!m));
      muteBtn.title = m ? t('Geluid aan', 'Unmute') : t('Geluid uit', 'Mute');
      muteBtn.querySelector('.material-icons').textContent = m ? 'volume_off' : 'volume_up';
    }
    function stopTrailer() {
      clearTimeout(trailerTimer); playingTrailer = false;
      if (!muted) yt('mute');
      setMuted(true);
      videoBox.classList.remove('hm-feat__video--on'); muteBtn.hidden = true;
      var f = frame; frame = null;
      if (!f) return;
      // fade out on the home page, but gone at once when something else plays: a TV has one video decoder
      if (suspended) { f.src = 'about:blank'; f.remove(); } else setTimeout(function () { f.remove(); }, 700);
    }
    function sizeFrame() {
      if (!frame) return;
      var w = videoBox.clientWidth, h = videoBox.clientHeight;
      var fw = Math.max(w, h * 16 / 9), fh = Math.max(h, w * 9 / 16);
      // a bit larger so YouTube's title bar and corner logo fall outside the card
      fw *= 1.18; fh *= 1.18;
      frame.style.width = fw + 'px'; frame.style.height = fh + 'px';
      frame.style.left = (w - fw) / 2 + 'px'; frame.style.top = (h - fh) / 2 + 'px';
    }
    function scheduleTrailer(i) {
      clearTimeout(trailerTimer);
      var tid = trailersAllowed() && (!HM.bundled || bridge) && trailerId(slides[i].it);
      if (tid) trailerTimer = setTimeout(function () { startTrailer(tid, i); }, TRAILER_DELAY);
    }
    function startTrailer(id, i) {
      if (cur !== i || document.hidden || suspended) return;
      frame = document.createElement('iframe');
      frame.className = 'hm-feat__frame'; frame.tabIndex = -1; frame.title = ''; frame.setAttribute('aria-hidden', 'true');
      frame.allow = 'autoplay; encrypted-media';
      // YouTube refuses to play without a Referer (error 153); Jellyfin's page sends none by default
      frame.referrerPolicy = 'strict-origin-when-cross-origin';
      if (bridge) {
        // TV app: play through the helper's own page (a real web origin), muted as soon as it is ready
        frame.__bridge = true;
        frame.src = bridge + '/player.html?videoId=' + encodeURIComponent(id);
        videoBox.appendChild(frame); sizeFrame();
        return;
      }
      frame.src = 'https://www.youtube-nocookie.com/embed/' + id + '?autoplay=1&mute=1&controls=0&disablekb=1&fs=0&iv_load_policy=3&modestbranding=1&playsinline=1&rel=0&loop=1&playlist=' + id + '&enablejsapi=1&origin=' + encodeURIComponent(location.origin);
      frame.addEventListener('load', function () {
        try { frame.contentWindow.postMessage(JSON.stringify({ event: 'listening', id: 'hm-hero' }), '*'); } catch (e) { /* ignore */ }
        yt('addEventListener', ['onStateChange']);
      });
      videoBox.appendChild(frame); sizeFrame();
    }
    window.addEventListener('message', function (e) {
      if (!frame || e.source !== frame.contentWindow) return;
      var d; try { d = typeof e.data === 'string' ? JSON.parse(e.data) : e.data; } catch (x) { return; }
      if (d && d.__ytbridge) {   // helper player: mute on ready, then the same state numbers as YouTube
        if (d.type === 'ready') yt('mute');
        if (d.type === 'error') { stopTrailer(); return; }
        if (d.type !== 'state') return;
        d = { event: 'onStateChange', info: d.data };
      }
      var st = d && (d.event === 'onStateChange' ? d.info : d.info && d.info.playerState);
      if (st === 1 && !playingTrailer) {
        // playing: fade the video in and give the slide time for the trailer
        playingTrailer = true; videoBox.classList.add('hm-feat__video--on'); muteBtn.hidden = false;
        restartFor(TRAILER_MS);
      } else if (st === 0 && playingTrailer) next();
    });
    muteBtn.addEventListener('click', function () { setMuted(!muted); yt(muted ? 'mute' : 'unMute'); });
    setMuted(true);
    window.addEventListener('resize', sizeFrame);

    slides.forEach(function (s, i) {
      var b = backdropOf(s.it);
      var thumb = b ? api().getUrl('Items/' + b.id + '/Images/Backdrop/0', { maxWidth: 320, quality: 80, tag: b.tag }) : '';
      var dot = HM.el('<button type="button" class="hm-feat__thumb" aria-label="' + esc(title(s.it)) + '"><img alt="" loading="lazy" src="' + esc(thumb) + '"><span class="hm-feat__bar"></span></button>');
      dot.addEventListener('click', function () { show(i, true); });
      nav.appendChild(dot);
    });

    function preload(i) { var s = slides[i % slides.length]; if (s) { var im = new Image(); im.src = backdropUrl(s.it); } }

    function show(i, user) {
      if (user) wake();
      if (suspended) return;
      i = (i + slides.length) % slides.length;
      if (i === cur) return;
      var s = slides[i], it = s.it;
      stopTrailer();
      var back = 1 - front, el = imgs[back];
      var url = backdropUrl(it);
      var im = new Image();
      var swap = function () {
        el.style.backgroundImage = 'url("' + url.replace(/"/g, '%22') + '")';
        el.classList.add('hm-feat__img--on');
        imgs[front].classList.remove('hm-feat__img--on');
        front = back;
      };
      im.onload = swap; im.onerror = swap; im.src = url;
      cur = i;
      var logo = logoUrl(it);
      var fav = it.UserData && it.UserData.IsFavorite;
      var rt = resumeTicks(it);
      body.innerHTML = '<div class="hm-feat__kicker">' + esc(kicker(s)) + '</div>'
        + (logo ? '<img class="hm-feat__logo" alt="' + esc(title(it)) + '" src="' + esc(logo) + '">' : '<h2 class="hm-feat__title">' + esc(title(it)) + '</h2>')
        + '<div class="hm-feat__meta">' + esc(meta(it)) + '</div>'
        + (it.Overview ? '<p class="hm-feat__overview">' + esc(it.Overview) + '</p>' : '')
        + '<div class="hm-feat__actions">'
        + '<button type="button" class="hm-feat__play" data-act="play"><span class="material-icons" aria-hidden="true">play_arrow</span><span>'
        + esc(rt ? t('Verder vanaf ', 'Resume from ') + ticksToClock(rt) : t('Afspelen', 'Play')) + '</span></button>'
        + (trailerId(it) && (!HM.bundled || bridge) ? '<button type="button" class="hm-feat__icon" data-act="trailer" title="' + esc(t('Trailer bekijken', 'Watch trailer')) + '"><span class="material-icons" aria-hidden="true">theaters</span></button>' : '')
        + '<button type="button" class="hm-feat__icon" data-act="info" title=""' + esc(t('Meer info', 'More info')) + '"><span class="material-icons" aria-hidden="true">info</span></button>'
        + '<button type="button" class="hm-feat__icon' + (fav ? ' hm-feat__icon--on' : '') + '" data-act="fav" title="' + esc(t('Favoriet', 'Favourite')) + '"><span class="material-icons" aria-hidden="true">' + (fav ? 'favorite' : 'favorite_border') + '</span></button>'
        + '</div>';
      body.classList.remove('hm-feat__body--in'); void body.offsetWidth; body.classList.add('hm-feat__body--in');
      body.querySelector('[data-act=play]').addEventListener('click', function () { play(it); });
      body.querySelector('[data-act=info]').addEventListener('click', function () { openDetails(it); });
      var trBtn = body.querySelector('[data-act=trailer]');
      if (trBtn) trBtn.addEventListener('click', function () { openTrailer(trailerId(it), title(it)); });
      var favBtn = body.querySelector('[data-act=fav]'); favBtn.addEventListener('click', function () { toggleFav(it, favBtn); });
      Array.prototype.forEach.call(nav.children, function (d, k) { d.classList.toggle('hm-feat__thumb--on', k === i); });
      preload(i + 1);
      glowFor(it, function (col) { if (cur === i) root.style.setProperty('--hm-glow', col); });
      restart(user);
      scheduleTrailer(i);
    }

    // Full-screen trailer with sound (the background one pauses meanwhile)
    function openTrailer(id, name) {
      pause(); yt('pauseVideo');
      var ov = HM.el('<div class="hm-feat-trailer" role="dialog" aria-modal="true" aria-label="' + esc(t('Trailer', 'Trailer') + ' · ' + name) + '">'
        + '<button type="button" class="hm-feat-trailer__close" aria-label="' + esc(t('Sluiten', 'Close')) + '"><span class="material-icons" aria-hidden="true">close</span></button>'
        + '<div class="hm-feat-trailer__box"><iframe allow="autoplay; encrypted-media; picture-in-picture; fullscreen" allowfullscreen referrerpolicy="strict-origin-when-cross-origin" title="'
        + esc(t('Trailer', 'Trailer')) + '" src="' + (bridge ? bridge + '/player.html?videoId=' + encodeURIComponent(id)
          : 'https://www.youtube-nocookie.com/embed/' + encodeURIComponent(id) + '?autoplay=1&rel=0&modestbranding=1&playsinline=1') + '"></iframe></div></div>');
      var close = function () {
        document.removeEventListener('keydown', onKey, true);
        if (document.fullscreenElement === ov) document.exitFullscreen().catch(function () {});
        ov.remove(); if (playingTrailer) yt('playVideo');
        if (!root.matches(':hover')) resume();
        var b = root.querySelector('[data-act=trailer]'); if (b) b.focus();
      };
      var onKey = function (e) { if (e.key === 'Escape') { e.preventDefault(); e.stopPropagation(); close(); } };
      ov.addEventListener('click', function (e) { if (e.target === ov) close(); });
      ov.querySelector('.hm-feat-trailer__close').addEventListener('click', close);
      document.addEventListener('keydown', onKey, true);
      document.addEventListener('fullscreenchange', function fc() { if (!document.fullscreenElement && document.body.contains(ov)) { document.removeEventListener('fullscreenchange', fc); close(); } });
      document.body.appendChild(ov);
      ov.querySelector('.hm-feat-trailer__close').focus();
      if (ov.requestFullscreen) ov.requestFullscreen().catch(function () { /* stays a full-window overlay */ });
    }

    function restart() { restartFor(ROTATE_MS); }
    function restartFor(ms) {
      clearTimeout(timer); remaining = ms; startedAt = Date.now();
      root.style.setProperty('--hm-feat-ms', ms + 'ms');
      root.classList.remove('hm-feat--tick'); void root.offsetWidth; root.classList.add('hm-feat--tick');
      if (!paused && !suspended) timer = setTimeout(next, remaining);
    }
    function next() { if (document.body.contains(root)) show(cur + 1); }
    function pause() {
      if (paused) return; paused = true; clearTimeout(timer);
      remaining = Math.max(800, remaining - (Date.now() - startedAt)); root.classList.add('hm-feat--paused');
    }
    function resume() {
      if (!paused || suspended) return; paused = false; startedAt = Date.now(); root.classList.remove('hm-feat--paused');
      timer = setTimeout(next, remaining);
    }

    root.addEventListener('mouseenter', pause); root.addEventListener('mouseleave', resume);
    root.addEventListener('focusin', pause);
    root.addEventListener('focusout', function (e) { if (!root.contains(e.relatedTarget)) resume(); });
    root.addEventListener('keydown', function (e) {
      if (e.key === 'ArrowRight') { show(cur + 1, true); e.preventDefault(); }
      else if (e.key === 'ArrowLeft') { show(cur - 1, true); e.preventDefault(); }
    });
    // swipe on phones
    var x0 = null;
    root.addEventListener('touchstart', function (e) { x0 = e.touches[0].clientX; }, { passive: true });
    root.addEventListener('touchend', function (e) {
      if (x0 == null) return; var dx = e.changedTouches[0].clientX - x0; x0 = null;
      if (Math.abs(dx) > 50) show(cur + (dx < 0 ? 1 : -1), true);
    });
    document.addEventListener('visibilitychange', function () {
      if (document.hidden) { pause(); yt('pauseVideo'); }
      else { if (playingTrailer) yt('playVideo'); if (!root.matches(':hover')) resume(); }
    });
    // the home page stays in the DOM under our own pages, and for a moment when the player opens, so the carousel
    // must stop itself: no trailer and no rotation until the home page is shown again.
    function suspend() {
      if (suspended) return;
      suspended = true; clearTimeout(timer); stopTrailer(); root.classList.remove('hm-feat--tick');
    }
    function wake() {
      if (!suspended || !onHome()) return;
      suspended = false; paused = root.contains(document.activeElement); root.classList.toggle('hm-feat--paused', paused);
      restart(); scheduleTrailer(cur);
    }
    root.__hmStop = suspend; root.__hmWake = wake;
    show(0);
    if (!onHome()) suspend();   // left the home page while the picks were loading
    return root;
  }

  // Soft glow in the colour of the current image: average of a tiny thumbnail (same-origin, so the canvas may read it)
  var glowCache = {};
  function glowFor(it, done) {
    var b = backdropOf(it); if (!b) return;
    if (glowCache[b.tag]) return done(glowCache[b.tag]);
    var im = new Image();
    im.onload = function () {
      try {
        var c = document.createElement('canvas'); c.width = 16; c.height = 9;
        var g = c.getContext('2d'); g.drawImage(im, 0, 0, 16, 9);
        var d = g.getImageData(0, 0, 16, 9).data, r = 0, gr = 0, bl = 0, n = 0;
        for (var i = 0; i < d.length; i += 4) {
          var mx = Math.max(d[i], d[i + 1], d[i + 2]), mn = Math.min(d[i], d[i + 1], d[i + 2]);
          var w = 1 + (mx - mn) / 32;              // favour colourful pixels over grey ones
          r += d[i] * w; gr += d[i + 1] * w; bl += d[i + 2] * w; n += w;
        }
        r /= n; gr /= n; bl /= n;
        // brighten a bit so dark images still give a visible (but faint) glow
        var k = 170 / Math.max(60, Math.max(r, gr, bl));
        var col = [r, gr, bl].map(function (v) { return Math.min(255, Math.round(v * k)); }).join(', ');
        glowCache[b.tag] = col; done(col);
      } catch (e) { /* tainted canvas or no 2D: keep the default glow */ }
    };
    im.src = api().getUrl('Items/' + b.id + '/Images/Backdrop/0', { maxWidth: 96, quality: 70, tag: b.tag });
  }

  // ---------- trailer (muted YouTube embed behind the text) ----------
  function trailerId(it) {
    if (it.Type !== 'Movie' && it.Type !== 'Series') return null;
    var list = it.RemoteTrailers || [];
    for (var i = 0; i < list.length; i++) {
      var m = /(?:youtube\.com\/(?:watch\?(?:.*&)?v=|embed\/|shorts\/)|youtu\.be\/)([A-Za-z0-9_-]{11})/.exec(list[i].Url || '');
      if (m) return m[1];
    }
    return null;
  }
  function trailersAllowed() {
    var f = HM.config && HM.config.features || {};
    if (f.heroTrailers === false) return false;   // (TV app: only through the YouTube helper, see `bridge`)
    if (window.matchMedia && (window.matchMedia('(max-width: 40em)').matches || window.matchMedia('(prefers-reduced-motion: reduce)').matches)) return false;
    var c = navigator.connection; if (c && (c.saveData || /2g/.test(c.effectiveType || ''))) return false;
    return true;
  }

  // Apps2Samsung's "Fix YouTube" option installs a helper on the TV (localhost:8123, or 8124 for the second
  // Jellyfin app) that plays YouTube from a real web page; plain embeds fail there with error 153.
  var bridge = null, bridgeChecked = null;
  function findBridge() {
    if (!HM.bundled) return Promise.resolve(null);
    if (bridgeChecked) return bridgeChecked;
    var probe = function (port) {
      return new Promise(function (res) {
        var x = new XMLHttpRequest(); x.open('GET', 'http://localhost:' + port + '/debug/logs'); x.timeout = 1500;
        x.onload = function () { res(x.status === 200 ? 'http://localhost:' + port : null); };
        x.onerror = x.ontimeout = function () { res(null); }; x.send();
      });
    };
    bridgeChecked = probe(8123).then(function (b) { return b || probe(8124); }).then(function (b) { bridge = b; return b; });
    return bridgeChecked;
  }

  function ticksToClock(t) {
    var s = Math.floor(t / 10000000), h = Math.floor(s / 3600), m = Math.floor(s % 3600 / 60), sec = s % 60;
    var p = function (n) { return (n < 10 ? '0' : '') + n; };
    return h ? h + ':' + p(m) + ':' + p(sec) : m + ':' + p(sec);
  }

  // ---------- only while the home page is on screen ----------
  function onHome() {
    var m = (location.hash || '').match(/^#!?\/?([^?]*)(?:\?(.*))?$/), name = (m && m[1] || 'home').replace(/\.html$/, '').replace(/\/$/, '').toLowerCase();
    return (name === 'home' || name === 'index') && !/(^|&)hm=/.test(m && m[2] || '');
  }
  function each(fn) { Array.prototype.forEach.call(document.querySelectorAll('.hm-feat'), function (o) { if (o[fn]) o[fn](); }); }
  function stopAll() { each('__hmStop'); }
  // (back from one of our own pages there is no viewshow: jellyfin-web never left its home view)
  window.addEventListener('hashchange', function () { each(onHome() ? '__hmWake' : '__hmStop'); });
  document.addEventListener('viewshow', function () { if (!onHome()) stopAll(); }, true);
  // the player loads its video before it changes the address: media events don't bubble, but they can be captured
  ['loadstart', 'play'].forEach(function (n) { document.addEventListener(n, function (e) { if (e.target && e.target.tagName === 'VIDEO') stopAll(); }, true); });

  // ---------- placement on the home page ----------
  function mount(view) {
    var tries = 0;
    (function attempt() {
      var container = view && view.querySelector ? view.querySelector('.homeSectionsContainer') : null;
      if (!container) { if (tries++ < 40) setTimeout(attempt, 250); return; }
      var parent = container.parentNode;
      var old = parent.querySelector(':scope > .hm-feat');
      // (per user: on a shared TV the next profile kept the previous one's Continue watching and picks)
      var fresh = cache && cache.user === uid() && Date.now() - cache.at < CACHE_MS;
      if (old && fresh) { if (old.__hmWake) old.__hmWake(); return; }
      if (parent.__hmHeroBusy) return;   // home 'viewshow' and the initial check can both fire
      parent.__hmHeroBusy = true;
      var who = uid();
      var slidesP = fresh ? Promise.resolve(cache.slides) : pick().then(function (s) { cache = { at: Date.now(), user: who, slides: s }; return s; });
      var load = Promise.all([slidesP, findBridge()]).then(function (r) { return r[0]; });   // know about the TV helper before drawing buttons
      load.then(function (slides) {
        parent.__hmHeroBusy = false;
        parent.querySelectorAll(':scope > .hm-feat').forEach(function (o) { o.__hmStop && o.__hmStop(); o.remove(); });
        if (!slides.length) { document.documentElement.classList.remove('hm-feat-on'); return; }
        var hero = build(slides);
        parent.insertBefore(hero, container);
        document.documentElement.classList.add('hm-feat-on');
      }).catch(function (e) { parent.__hmHeroBusy = false; console.warn('[HaiMedia] hero', e); });
    })();
  }

  whenReady(function () {
    HM = window.HaiMedia;
    var f = (HM.config && HM.config.features) || {};
    if (f.hero === false) return;
    HM.onPage('home', function (view) { mount(view); });
    HM.onPage('index', function (view) { mount(view); });
    // already on the home page when the module loads
    var v = document.querySelector('.homePage:not(.hide)') || document.querySelector('.mainAnimatedPage:not(.hide)');
    if (v && v.querySelector('.homeSectionsContainer')) mount(v);
  });
})();
