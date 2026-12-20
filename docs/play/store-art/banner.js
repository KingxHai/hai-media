// Android TV-banners: node banner.js <uitvoermap> [launcher-png]
// - tv-banner-1280x720.png: Play Console (Store listing → Android TV banner)
// - launcher-png (640×360, xhdpi 320×180 dp): de banner in het Google TV-startscherm (app/src/main/res/drawable-xhdpi/tv_banner.png)
const fs = require('fs'), path = require('path');
const { chromium } = require('playwright');
const [out, launcher] = process.argv.slice(2);
const here = __dirname, font = path.resolve(here, '../../../app/src/main/res/font');
const logo = fs.readFileSync(path.join(here, 'logo.svg'), 'utf8');
const ttf = f => 'data:font/ttf;base64,' + fs.readFileSync(path.join(font, f)).toString('base64');
const wave = (w, h, y, amp, wl, color, sw) => {
  let d = `M0 ${y}`; for (let x = 0; x <= w; x += 4) d += ` L${x} ${(y - amp * Math.sin(x / wl * 2 * Math.PI)).toFixed(1)}`;
  return `<svg style="position:absolute;left:0;top:0" width="${w}" height="${h}"><path d="${d}" fill="none" stroke="${color}" stroke-width="${sw}" stroke-linecap="round"/></svg>`;
};
// Eén ontwerp, geschaald: s = breedte / 1280
const page = (w, h) => { const s = w / 1280; return `<html><head><style>
@font-face{font-family:Bricolage;src:url(${ttf('bricolage_grotesque.ttf')})}
*{margin:0}
body{width:${w}px;height:${h}px;overflow:hidden;position:relative;
 background:radial-gradient(${900*s}px ${650*s}px at 78% 18%,#15475A 0%,transparent 62%),radial-gradient(${700*s}px ${500*s}px at 5% 110%,#0b2a35 0%,transparent 60%),#06121A}
.row{position:absolute;left:0;right:0;top:0;bottom:${40*s}px;display:flex;align-items:center;justify-content:center;gap:${44*s}px}
.logo{width:${250*s}px;height:${246*s}px}
.name{font:800 ${168*s}px/1 Bricolage;letter-spacing:${-4*s}px;color:#E6F1F2}
.name b{color:#4FE0C1;font-weight:800}
</style></head><body>
${wave(w, h, 600*s, 10*s, 70*s, 'rgba(79,224,193,.28)', 5*s)}
<div class="row"><div class="logo">${logo}</div><div class="name"><b>Hai</b> Media</div></div>
</body></html>`; };
(async () => {
  fs.mkdirSync(out, { recursive: true });
  const b = await chromium.launch({ executablePath: '/usr/bin/chromium' });
  const p = await b.newPage();
  const shot = async (w, h, file) => {
    await p.setViewportSize({ width: w, height: h });
    await p.setContent(page(w, h), { waitUntil: 'load' });
    await p.evaluate(() => document.fonts.ready);
    await p.screenshot({ path: file });
    console.log('ok', file);
  };
  await shot(1280, 720, path.join(out, 'tv-banner-1280x720.png'));
  if (launcher) await shot(640, 360, launcher);
  await b.close();
})();
