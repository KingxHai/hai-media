// Voorbeeld van de site op desktop en telefoon: NODE_PATH=/usr/local/lib/node_modules node docs/site/preview.js <uitvoermap>
const { chromium } = require('playwright');
const path = require('path');
(async () => {
  const out = process.argv[2] || '/tmp';
  require('fs').mkdirSync(out, { recursive: true });
  const b = await chromium.launch({ executablePath: '/usr/bin/chromium' });
  for (const [name, w, h] of [['desktop', 1280, 900], ['phone', 390, 844]]) {
    const p = await b.newPage({ viewport: { width: w, height: h } });
    for (const page of ['index', 'privacy']) {
      await p.goto('file://' + path.resolve(__dirname, page + '.html'));
      await p.waitForTimeout(400);
      await p.screenshot({ path: `${out}/${page}-${name}.png`, fullPage: true });
      console.log(page, name, 'breedte', await p.evaluate(() => document.documentElement.scrollWidth));
    }
  }
  await b.close();
})();
