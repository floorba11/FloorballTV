// Schreibt die Livestreams der L-UPL und NLB als Kalender zum Abonnieren (kalender/*.ics), mit Erinnerung vor Beginn.
// Laeuft mehrmals taeglich auf GitHub (.github/workflows/kalender.yml). Aufruf: node tools/kalender.js
const fs = require('fs');
const { chromium } = require('playwright');

const SITE = 'https://myapp.swissunihockey.ch', GAME_HOURS = 2.5, REMIND_MINUTES = 5;
const NAMES = ['L-UPL Männer', 'L-UPL Frauen', 'NLB Männer', 'NLB Frauen'];
const FILES = { 'l-upl': ['L-UPL Männer', 'L-UPL Frauen'], nlb: ['NLB Männer', 'NLB Frauen'] };
// Die Nummern der Ligen stehen nur an einer Stelle; gelesen wird mit demselben Skript wie in der App.
const IDS = fs.readFileSync('app/src/main/java/ch/floorba11/unihockeytv/Feed.java', 'utf8').match(/LEAGUE_IDS = \{([^}]+)\}/)[1].split(',').map(Number);
const READ = fs.readFileSync('app/src/main/assets/medien.js', 'utf8');

/** Ganzer Spielplan einer Liga; weiterlesen, bis nichts mehr dazukommt. */
async function fixtures(browser, id) {
  const page = await (await browser.newContext()).newPage();
  await page.route('**/*', r => ['image', 'media', 'font'].includes(r.request().resourceType()) ? r.abort() : r.continue());
  await page.goto(`${SITE}/league/${id}/fixtures`, { waitUntil: 'domcontentloaded', timeout: 60000 });
  let games = [], quiet = 0;
  for (let i = 0; i < 90 && quiet < (games.length ? 8 : 60); i++) {
    await page.waitForTimeout(500);
    const now = JSON.parse(await page.evaluate(READ)).liste;
    quiet = now.length > games.length ? 0 : quiet + 1;
    if (now.length > games.length) games = now;
  }
  await page.close();
  return games;
}

const stamp = ms => new Date(ms).toISOString().replace(/[-:]|\.\d+/g, '');
const text = s => s.replace(/[\\;,]/g, '\\$&').replace(/\s+/g, ' ');

/** Zeilen duerfen hoechstens 75 Bytes lang sein. */
function fold(line) {
  const out = [''];
  for (const ch of line) {
    if (Buffer.byteLength(out[out.length - 1] + ch) > 73) out.push(' ');
    out[out.length - 1] += ch;
  }
  return out.join('\r\n');
}

function calendar(name, games) {
  const lines = ['BEGIN:VCALENDAR', 'VERSION:2.0', 'PRODID:-//Unihockey TV//Livestreams//DE', `X-WR-CALNAME:${text(name)}`,
    'REFRESH-INTERVAL;VALUE=DURATION:PT6H', 'X-PUBLISHED-TTL:PT6H'];
  for (const g of games) {
    const title = text(`${g.heim} – ${g.gast}`);
    lines.push('BEGIN:VEVENT', `UID:spiel-${g.spiel}@unihockeytv`, `DTSTAMP:${stamp(g.zeit)}`, `DTSTART:${stamp(g.zeit)}`,
      `DTEND:${stamp(g.zeit + GAME_HOURS * 36e5)}`, `SUMMARY:${title} (${text(g.liga)})`,
      'DESCRIPTION:Livestream in Unihockey TV', `URL:${SITE}/game-view/${g.spiel}`, 'TRANSP:TRANSPARENT',
      'BEGIN:VALARM', 'ACTION:DISPLAY', `DESCRIPTION:Livestream: ${title}`, `TRIGGER:-PT${REMIND_MINUTES}M`, 'END:VALARM', 'END:VEVENT');
  }
  return lines.concat('END:VCALENDAR').map(fold).join('\r\n') + '\r\n';
}

(async () => {
  const browser = await chromium.launch(), found = {};
  await Promise.all(IDS.map(async (id, i) => {
    const games = await fixtures(browser, id);
    console.log(`${NAMES[i]}: ${games.length} Spiele, ${games.filter(g => g.stream).length} mit Livestream`);
    found[NAMES[i]] = games.map(g => ({ ...g, liga: NAMES[i] }));
  }));
  await browser.close();
  fs.mkdirSync('kalender', { recursive: true });
  for (const [file, leagues] of Object.entries(FILES)) {
    const games = leagues.flatMap(l => found[l]);
    if (leagues.some(l => !found[l].length)) { // im Sommer normal, waehrend der Saison ein Zeichen fuer eine geaenderte Webseite
      if ([9, 10, 11, 0, 1].includes(new Date().getMonth())) throw new Error(`${file}: Spielplan nicht lesbar`);
      console.log(`${file}: noch kein Spielplan, Kalender bleibt`);
      continue;
    }
    const streams = games.filter(g => g.stream && g.zeit).sort((a, b) => a.zeit - b.zeit || a.spiel - b.spiel);
    fs.writeFileSync(`kalender/${file}.ics`, calendar(`Unihockey live: ${file === 'nlb' ? 'NLB' : 'L-UPL'}`, streams));
  }
})().catch(e => { console.error(e); process.exit(1); });
