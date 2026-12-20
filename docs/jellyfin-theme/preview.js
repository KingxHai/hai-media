// Voorbeeld van het Jellyfin-thema: logt in met de testaccount (env HM_SERVER/HM_USER/HM_PASS) en maakt screenshots.
// NODE_PATH=/usr/local/lib/node_modules node preview.js <uitvoermap> [css-bestand]   (zonder css: zonder thema)
const { chromium } = require('playwright');
const fs = require('fs');
(async () => {
  const [out, cssFile] = process.argv.slice(2);
  fs.mkdirSync(out, { recursive: true });
  const css = cssFile ? fs.readFileSync(cssFile, 'utf8') : null;
  const b = await chromium.launch({ executablePath: '/usr/bin/chromium' });
  const ctx = await b.newContext({ viewport: { width: 1440, height: 900 } });
  const p = await ctx.newPage();
  // Huidige server-CSS (ElegantFin e.d.) uitzetten als we ons thema laten zien, zodat het een eerlijke vergelijking is
  if (css) await p.route('**/Branding/Css*', r => r.fulfill({ status: 200, contentType: 'text/css', body: '' }));
  const inject = async () => { if (css) await p.addStyleTag({ content: css }).catch(() => {}); };
  const server = process.env.HM_SERVER.replace(/\/$/, '');
  await p.goto(server + '/web/#/login.html', { waitUntil: 'networkidle' });
  await inject(); await p.waitForTimeout(800);
  await p.screenshot({ path: `${out}/0-login.png` });
  // Handmatig inloggen (gebruikersnaam + wachtwoord) — wachtwoord komt uit de omgeving, wordt nergens gelogd
  // Inloggen via de API (testaccount) en de sessie aan jellyfin-web geven via localStorage
  const auth = 'MediaBrowser Client="Hai Media theme preview", Device="preview", DeviceId="hm-theme-preview", Version="1"';
  const info = await (await fetch(server + '/System/Info/Public')).json();
  const res = await (await fetch(server + '/Users/AuthenticateByName', { method: 'POST', headers: { 'Content-Type': 'application/json', Authorization: auth },
    body: JSON.stringify({ Username: process.env.HM_USER, Pw: process.env.HM_PASS }) })).json();
  const creds = { Servers: [{ ManualAddress: server, LastConnectionMode: 2, Name: info.ServerName, Id: info.Id, UserId: res.User.Id, AccessToken: res.AccessToken, DateLastAccessed: Date.now() }] };
  await p.evaluate(c => { localStorage.setItem('jellyfin_credentials', JSON.stringify(c)); localStorage.setItem('enableAutoLogin', 'true'); }, creds);
  await p.goto(server + '/web/#/home.html', { waitUntil: 'networkidle' });
  await p.reload({ waitUntil: 'networkidle' });
  await p.waitForTimeout(4000); await inject(); await p.waitForTimeout(1200);
  await p.screenshot({ path: `${out}/1-home.png` });
  if (process.argv.includes('--dump')) {
    const classes = await p.evaluate(() => { const s = new Map(); document.querySelectorAll('*').forEach(e => e.classList.forEach(c => s.set(c, (s.get(c) || 0) + 1))); return [...s.entries()].sort((a, b) => b[1] - a[1]).slice(0, 160).map(x => x[0]).join(' '); });
    console.log(classes);
  }
  // Detailpagina van een film (eerste film uit de bibliotheek, via de API)
  const items = await (await fetch(server + `/Users/${res.User.Id}/Items?IncludeItemTypes=Movie&Recursive=true&SearchTerm=Sahara&Limit=1&Fields=Overview`,
    { headers: { Authorization: auth + `, Token="${res.AccessToken}"` } })).json();
  const id = items.Items?.[0]?.Id;
  if (id) {
    await p.goto(server + `/web/#/details?id=${id}&serverId=${info.Id}`, { waitUntil: 'networkidle' });
    await p.waitForSelector('.itemName', { timeout: 20000 }).catch(() => {});
    await p.waitForTimeout(3000); await inject(); await p.waitForTimeout(800);
    await p.screenshot({ path: `${out}/2-detail.png` });
    if (process.argv.includes('--probe')) console.log(await p.evaluate(() => { const r=[]; for (const y of [560, 680, 760]) { let e=document.elementFromPoint(300,y); const c=[]; while(e&&c.length<6){const cs=getComputedStyle(e); if(cs.backgroundColor!=='rgba(0, 0, 0, 0)'||cs.backgroundImage!=='none') c.push(`${e.tagName}.${[...e.classList].join('.')} bg=${cs.backgroundColor} img=${cs.backgroundImage.slice(0,90)}`); e=e.parentElement;} r.push(y+': '+c.join(' | ')); } return r.join('\n'); }));
  }
  // Bibliotheek: eerste kaart in "Mijn media"
  await p.goto(server + '/web/#/home.html', { waitUntil: 'networkidle' }); await p.waitForTimeout(2000);
  const lib = p.locator('.section0 .card, .homeSection .card').first();
  if (await lib.count()) { await lib.click().catch(() => {}); await p.waitForTimeout(3500); await inject(); await p.waitForTimeout(800); await p.screenshot({ path: `${out}/3-library.png` }); }
  // Speler: film afspelen en de bediening tonen
  if (id && process.argv.includes('--player')) {
    await p.goto(server + `/web/#/details?id=${id}&serverId=${info.Id}`, { waitUntil: 'networkidle' }); await p.waitForTimeout(2000);
    const play = p.locator('.mainDetailButtons .btnPlay:visible, .mainDetailButtons button[data-action="resume"]:visible, .mainDetailButtons button:visible').first();
    if (await play.count()) { await play.click().catch(() => {}); await p.waitForTimeout(10000); await inject(); for (let k = 0; k < 4; k++) { await p.mouse.move(600 + k * 40, 500 + k * 10); await p.waitForTimeout(150); } await p.waitForTimeout(300); await p.screenshot({ path: `${out}/4-player.png` });
      if (process.argv.includes('--probe')) console.log(await p.evaluate(() => { const sl=document.querySelector('.osdPositionSlider, .videoOsdBottom .mdl-slider'); if(!sl) return 'geen slider'; let c=sl.closest('.sliderContainer')||sl.parentElement; const walk=(e,d)=>{const cs=getComputedStyle(e); let o='  '.repeat(d)+e.tagName+'.'+[...e.classList].join('.')+' h='+cs.height+' bg='+cs.backgroundColor+' mask='+(cs.maskImage||cs.webkitMaskImage||'').slice(0,20)+'\n'; [...e.children].forEach(ch=>o+=walk(ch,d+1)); return o;}; return walk(c.parentElement,0); })); }
  }
  await b.close();
})();
