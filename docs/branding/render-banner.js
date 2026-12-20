const { chromium } = require('playwright'); const fs = require('fs');
(async () => {
  const logo = fs.readFileSync('docs/site/img/logo.svg', 'utf8');
  const out = process.argv[2]; const bg = process.argv[3] || 'transparent';
  const W = 1240, H = 300;
  // Wave through the lower part of the letters
  let wave = 'M0 205'; for (let x = 0; x <= 1000; x += 10) wave += ` L${x} ${(170 + 7 * Math.sin(x / 70)).toFixed(1)}`; wave += ' L1000 320 L0 320 Z';
  const html = `<html><head><link href="https://fonts.googleapis.com/css2?family=Montserrat:wght@700;800&display=block" rel="stylesheet">
  <style>html,body{margin:0;background:${bg}} .w{width:${W}px;height:${H}px;display:flex;align-items:center;gap:26px;padding:0 40px;box-sizing:border-box}
  .fin{width:240px;height:236px;flex:none} .fin svg{width:100%;height:100%;filter:drop-shadow(0 0 1.5px rgba(255,255,255,.85))}</style></head><body>
  <div class="w"><div class="fin">${logo}</div>
  <svg width="880" height="300" viewBox="0 0 880 300">
    <defs>
      <linearGradient id="top" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#ffffff"/><stop offset="1" stop-color="#eef4f7"/></linearGradient>
      <linearGradient id="water" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#bfe0ee"/><stop offset="1" stop-color="#d9ecf4"/></linearGradient>
      <clipPath id="txt"><text x="0" y="210" font-family="Montserrat" font-weight="800" font-size="150" letter-spacing="2">Hai Media</text></clipPath>
    </defs>
    <text x="0" y="210" font-family="Montserrat" font-weight="800" font-size="150" letter-spacing="2" fill="#c9d3d8" stroke="#c9d3d8" stroke-width="4" stroke-linejoin="round">Hai Media</text>
    <g clip-path="url(#txt)"><rect width="900" height="300" fill="url(#top)"/><path d="${wave}" fill="url(#water)"/></g>
  </svg></div></body></html>`;
  const b = await chromium.launch({ executablePath: '/usr/bin/chromium' });
  const p = await b.newPage({ viewport: { width: W, height: H } });
  await p.setContent(html, { waitUntil: 'networkidle' }); await p.evaluate(() => document.fonts.ready); await p.waitForTimeout(300);
  const tw = await p.evaluate(() => document.querySelector('svg text').getBBox().width);
  console.log('text width', Math.round(tw));
  await p.screenshot({ path: out, omitBackground: bg === 'transparent' });
  await b.close();
})();
