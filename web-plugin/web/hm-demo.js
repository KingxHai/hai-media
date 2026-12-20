/* Hai Media for Web — demo module (hm-demo.js). Only loaded when "Demo page" is on in the plugin settings.
 * Shows that the core works on its own: a page in the menu, a home row and an onPage hook. GPL-3.0. */
(function () {
  'use strict';
  function start() {
    var HM = window.HaiMedia;
    var t = HM.t;

    HM.registerPage({
      id: 'demo',
      title: function () { return t('Hai Media-demo', 'Hai Media demo'); },
      icon: 'waves',
      render: function (container, params) {
        var f = HM.config.features;
        container.appendChild(HM.el(
          '<div>' +
          '<h1 class="hm-title">' + t('Hai Media werkt', 'Hai Media is running') + '</h1><div class="hm-wave"></div>' +
          '<div class="hm-card">' +
          '<p>' + t('Kern', 'Core') + ' <span class="hm-mono">' + HM.esc(HM.version) + '</span> · ' + t('taal', 'language') + ' <span class="hm-mono">' + HM.lang + '</span></p>' +
          '<p>' + t('Onderdelen', 'Features') + ': ' + Object.keys(f).map(function (k) {
            return '<span class="hm-pill' + (f[k] ? ' hm-on' : '') + '">' + HM.esc(k) + '</span>';
          }).join(' ') + '</p>' +
          '<p>Seerr: ' + (HM.config.seerrEnabled ? t('ingesteld', 'configured') : t('niet ingesteld', 'not configured')) + '</p>' +
          '<p class="hm-muted">' + t('Parameters', 'Parameters') + ': <span class="hm-mono">' + HM.esc(JSON.stringify(params)) + '</span></p>' +
          '<p><button class="hm-pill" data-go>' + t('Opnieuw met een parameter', 'Again with a parameter') + '</button></p>' +
          '</div></div>'));
        container.querySelector('[data-go]').addEventListener('click', function () {
          HM.navigate('demo', { n: String(Date.now() % 1000) });
        });
      },
    });

    HM.addHomeSection({
      id: 'demo',
      order: 0,
      render: function (box) {
        box.appendChild(HM.el(
          '<div class="hm-card" style="margin:0 3.3% 1.5em;display:flex;align-items:center;gap:1em">' +
          '<span class="material-icons waves" style="color:var(--hm-bio)" aria-hidden="true"></span>' +
          '<div><b>' + t('Hai Media-demorij', 'Hai Media demo row') + '</b><br><span class="hm-muted">' +
          t('Ingevoegd na "Verder kijken" door addHomeSection().', 'Inserted after "Continue watching" by addHomeSection().') +
          '</span></div><button class="hm-pill" style="margin-left:auto" data-open>' + t('Open de demopagina', 'Open the demo page') + '</button></div>'));
        box.querySelector('[data-open]').addEventListener('click', function () { HM.navigate('demo'); });
      },
    });

    HM.onPage('details', function (view, params) {
      console.debug('[HaiMedia demo] details page', params && params.id);
    });
  }
  if (window.HaiMedia && window.HaiMedia.ready) start();
  else document.addEventListener('haimedia:ready', start, { once: true });
})();
