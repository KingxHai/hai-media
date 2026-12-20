// Store-afbeeldingen voor Google Play: node render.js <map-met-ruwe-screenshots> <uitvoermap>
// Telefoon 1080×1920 (9:16), feature graphic 1024×500, icoon 512×512. Lettertypen uit de app.
const fs = require('fs'), path = require('path');
const { chromium } = require('playwright');
const [raw, out] = process.argv.slice(2);
const here = __dirname, font = path.resolve(here, '../../../app/src/main/res/font');
const logo = fs.readFileSync(path.join(here, 'logo.svg'), 'utf8');
const slides = JSON.parse(fs.readFileSync(path.join(here, 'slides.json'), 'utf8'));
const img = f => 'data:image/png;base64,' + fs.readFileSync(path.join(raw, f)).toString('base64');
// Lettertypen ingesloten (een setContent-pagina mag geen file://-bestanden laden)
const ttf = f => 'data:font/ttf;base64,' + fs.readFileSync(path.join(font, f)).toString('base64');
const css = `
@font-face{font-family:Bricolage;src:url(${ttf('bricolage_grotesque.ttf')})}
@font-face{font-family:Atkinson;src:url(${ttf('atkinson_next.ttf')})}
@font-face{font-family:AtkMono;src:url(${ttf('atkinson_mono.ttf')})}
*{margin:0;box-sizing:border-box}
body{width:1080px;height:1920px;overflow:hidden;color:#E6F1F2;font-family:Atkinson;
 background:radial-gradient(1200px 900px at 85% 8%,#123947 0%,transparent 60%),radial-gradient(900px 700px at 0% 100%,#0b2a35 0%,transparent 60%),#06121A;position:relative}
.wave{position:absolute;left:0;right:0}
.head{position:absolute;top:84px;left:84px;right:100px}
.brand{display:flex;align-items:center;gap:16px;font:600 34px Bricolage;color:#8BA3AA}
.brand svg{width:46px;height:46px}
.brand b{color:#4FE0C1;font-weight:600}
h1{margin-top:44px;font:800 92px/1.02 Bricolage;letter-spacing:-2px}
h1 em{font-style:normal;color:#4FE0C1}
p.sub{margin-top:30px;font:400 40px/1.35 Atkinson;color:#8BA3AA}
.phone{position:absolute;background:#0d1b22;border:3px solid #2A4752;box-shadow:0 40px 120px rgba(0,0,0,.6),0 0 0 14px #0a161c}
.phone img{display:block;width:100%;height:100%;object-fit:cover}
.chips{position:absolute;left:84px;right:84px;display:flex;flex-wrap:wrap;gap:16px}
.chip{font:500 30px AtkMono;color:#4FE0C1;border:2px solid #2A4752;background:#11252E;border-radius:40px;padding:14px 26px;letter-spacing:.5px}
`;
const wave = (y, amp, wl, color, w = 1080, sw = 4) => {
  let d = `M0 ${y}`; for (let x = 0; x <= w; x += 6) d += ` L${x} ${(y - amp * Math.sin(x / wl * 2 * Math.PI)).toFixed(1)}`;
  return `<svg class="wave" style="top:0" width="${w}" height="1920"><path d="${d}" fill="none" stroke="${color}" stroke-width="${sw}" stroke-linecap="round"/></svg>`;
};
const ICONS = {
  // Material Symbols-achtige pictogrammen, eigen paden (24×24)
  download: '<path d="M12 3v11m0 0-4.5-4.5M12 14l4.5-4.5M5 19h14" fill="none" stroke="#4FE0C1" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>',
  cast: '<path d="M3 17a4 4 0 0 1 4 4M3 13a8 8 0 0 1 8 8M3 9a12 12 0 0 1 12 12" fill="none" stroke="#4FE0C1" stroke-width="2" stroke-linecap="round"/><path d="M3 7V6a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-4" fill="none" stroke="#4FE0C1" stroke-width="2" stroke-linecap="round"/>',
};
function slide(s) {
  const brand = `<div class="brand">${logo}<span><b>Hai</b> Media</span></div>`;
  if (s.feature) {
    // Zonder screenshot: twee grote tegels met pictogram (voor functies die je niet eerlijk kunt fotograferen)
    const tile = t => `<div style="background:#11252E;border:2px solid #2A4752;border-radius:44px;padding:52px 56px;margin-bottom:36px">
        <svg viewBox="0 0 24 24" width="120" height="120" style="background:#183340;border-radius:32px;padding:18px">${ICONS[t.icon]}</svg>
        <div style="font:800 58px/1.1 Bricolage;margin:34px 0 16px;letter-spacing:-1px">${t.h}</div>
        <div style="font:400 38px/1.4 Atkinson;color:#8BA3AA">${t.p}</div></div>`;
    return `<div class="head">${brand}<h1>${s.title}</h1><p class="sub">${s.sub}</p></div>
      ${wave(1840, 10, 70, 'rgba(79,224,193,.16)')}
      <div style="position:absolute;left:84px;right:84px;top:640px">${s.tiles.map(tile).join('')}</div>`;
  }
  if (s.land) {
    // Liggend: twee brede telefoons (speler + tweede beeld) schuin over elkaar, kenmerken als chips onderaan
    const land = (shot, w, left, top, rot) =>
      `<div class="phone" style="left:${left}px;top:${top}px;width:${w}px;height:${Math.round(w * 1080 / 2400)}px;border-radius:${Math.round(w / 20)}px;overflow:hidden;transform:rotate(${rot}deg)"><img src="${img(shot)}"></div>`;
    return `<div class="head">${brand}<h1>${s.title}</h1><p class="sub">${s.sub}</p></div>
      ${wave(1560, 10, 70, 'rgba(79,224,193,.16)')}
      ${land(s.shot, 940, 40, 640, -3)}
      ${s.shot2 ? land(s.shot2, 860, 190, 1130, 3) : ''}
      <div class="chips" style="top:1640px">${(s.chips || []).map(c => `<span class="chip">${c}</span>`).join('')}</div>`;
  }
  // Staand: telefoon loopt onderaan uit beeld
  const w = 760, h = Math.round(w * 2400 / 1080), top = 640;
  return `<div class="head">${brand}<h1>${s.title}</h1><p class="sub">${s.sub}</p></div>
    ${wave(1180, 12, 80, 'rgba(79,224,193,.16)')}
    <div class="phone" style="left:${(1080 - w) / 2}px;top:${top}px;width:${w}px;height:${h}px;border-radius:72px;overflow:hidden"><img src="${img(s.shot)}"></div>`;
}
(async () => {
  fs.mkdirSync(out, { recursive: true });
  const b = await chromium.launch({ executablePath: '/usr/bin/chromium' });
  const p = await b.newPage({ viewport: { width: 1080, height: 1920 } });
  for (const s of slides) {
    await p.setContent(`<html><head><style>${css}</style></head><body>${slide(s)}</body></html>`, { waitUntil: 'load' });
    await p.evaluate(() => document.fonts.ready);
    await p.screenshot({ path: path.join(out, s.out + '.png') });
    console.log('ok', s.out);
  }
  // Feature graphic 1024×500
  await p.setViewportSize({ width: 1024, height: 500 });
  await p.setContent(`<html><head><style>${css}
    body{width:1024px;height:500px;background:radial-gradient(700px 500px at 80% 30%,#123947,transparent 70%),#06121A}
    .fg-logo{position:absolute;left:64px;top:96px;width:120px;height:120px}
    .fg-t{position:absolute;left:64px;top:236px;font:800 76px Bricolage;letter-spacing:-1.5px}
    .fg-t b{color:#4FE0C1}
    .fg-s{position:absolute;left:66px;top:336px;width:430px;font:400 28px/1.3 Atkinson;color:#8BA3AA}
    </style></head><body>
    <div class="fg-logo">${logo}</div><div class="fg-t"><b>Hai</b> Media</div>
    <div class="fg-s">The Jellyfin player with the player at its heart.</div>
    ${wave(430, 7, 46, 'rgba(79,224,193,.25)', 1024, 3)}
    <div class="phone" style="left:530px;top:70px;width:620px;height:279px;border-radius:30px;overflow:hidden;transform:rotate(-6deg)"><img src="${img('player.png')}"></div>
    </body></html>`, { waitUntil: 'load' });
  await p.evaluate(() => document.fonts.ready);
  await p.screenshot({ path: path.join(out, 'feature-graphic.png') });
  // Icoon 512×512 (Play legt zelf de ronde hoeken eroverheen)
  await p.setViewportSize({ width: 512, height: 512 });
  await p.setContent(`<html><body style="margin:0;width:512px;height:512px;background:linear-gradient(#0A1B25,#06121A);display:flex;align-items:center;justify-content:center">
    <div style="width:330px;height:325px;margin-left:12px">${logo}</div></body></html>`);
  await p.screenshot({ path: path.join(out, 'icon-512.png') });
  await b.close();
  console.log('klaar');
})();
