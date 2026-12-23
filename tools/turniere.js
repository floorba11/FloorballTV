// Sucht neue Turniere der IFF und ergaenzt turniere.json. Laeuft taeglich auf GitHub (.github/workflows/turniere.yml).
// Jedes Turnier hat eine fortlaufende Nummer: app.floorball.sport/league-organizer/217. Aufruf: node tools/turniere.js [von bis]
const fs = require('fs');
const { chromium } = require('playwright');

const FILE = 'app/src/main/assets/turniere.json', SITE = 'https://app.floorball.sport/league-organizer/';
const AHEAD = 30, TABS = 4, KEEP_DAYS = 365, FIRST = 180, LONGEST_DAYS = 400;

/** «IFF Men's U19 WFC 2027» wird zu «U19-WM Männer 2027»; unbekannte Namen bleiben, wie sie sind. */
function german(name) {
  const m = name.match(/^(?:IFF )?(Women|Men)['’]s (U19 )?(WFCQ|WFC)\b\s*(.*)$/i);
  if (!m) return name.replace(/^IFF /, '').replace(/ vs?\.? /, ' – ').replace(/\bWomen\b/, 'Frauen').replace(/\bMen\b/, 'Männer').trim();
  const year = (m[4].match(/20\d\d/) || [''])[0], rest = m[4].replace(year, '').replace(/\s+/g, ' ').trim();
  return [(m[2] ? 'U19-' : '') + (m[3].toUpperCase() === 'WFCQ' ? 'WM-Quali' : 'WM'),
    /^w/i.test(m[1]) ? 'Frauen' : 'Männer', year, rest.replace('AOFC', 'Asien')].filter(Boolean).join(' ');
}

/** Die Seite speichert Mitternacht unserer Zeit in UTC, also den Vortag um 22 oder 23 Uhr. */
function day(time) {
  const d = new Date(time);
  return isNaN(d) ? '' : d.toLocaleDateString('sv-SE', { timeZone: 'Europe/Zurich' });
}

/** Name und Daten aus den Angaben, die die Turnierseite selbst laedt; null, wenn es die Nummer nicht gibt. */
async function lookup(page, id) {
  for (let attempt = 0; attempt < 2; attempt++) {
    const answer = page.waitForResponse(r => /getleagueorganizerheader/i.test(r.url()) && r.request().method() !== 'OPTIONS',
      { timeout: 15000 }).catch(() => null);
    await page.goto(SITE + id + '/planned', { waitUntil: 'commit' }).catch(() => null);
    const r = await answer;
    if (!r) continue;
    const h = await r.json().catch(() => null);
    if (!h || h.LeagueOrganizerID !== id || !h.Name) return null;
    return { nummer: id, name: h.Name.trim(), von: day(h.StartDate), bis: day(h.EndDate) };
  }
  return undefined; // keine Antwort
}

(async () => {
  const known = JSON.parse(fs.readFileSync(FILE, 'utf8'));
  const today = new Date().toISOString().slice(0, 10);
  const oldest = new Date(Date.now() - KEEP_DAYS * 864e5).toISOString().slice(0, 10);
  const top = Math.max(...known.map(t => t.nummer));
  const [from, to] = process.argv.length > 3 ? process.argv.slice(2).map(Number) : [
    // Einzelne Turniere bekommen eine lange reservierte alte Nummer (WM Frauen 2027: 216), darum am Monatsersten alle.
    today.endsWith('-01') ? FIRST : top + 1, top + AHEAD];
  const ids = known.filter(t => t.bis >= today).map(t => t.nummer); // Daten koennen sich noch aendern
  for (let i = from; i <= to; i++) if (!ids.includes(i)) ids.push(i);

  const browser = await chromium.launch(), found = [];
  let silent = 0, asked = 0;
  await Promise.all(Array.from({ length: TABS }, async () => {
    const page = await (await browser.newContext()).newPage();
    await page.route('**/*', r => ['image', 'media', 'font', 'stylesheet'].includes(r.request().resourceType()) ? r.abort() : r.continue());
    while (ids.length) {
      const t = await lookup(page, ids.shift());
      asked++;
      if (t === undefined) silent++;
      if (t) { found.push(t); console.log(JSON.stringify(t)); }
    }
  }));
  await browser.close();
  console.log(`${asked} Nummern geprueft, ${found.length} Turniere, ${silent} ohne Antwort`);
  if (!found.length && known.some(t => t.bis >= today)) throw new Error('Kein einziges Turnier lesbar: hat sich die IFF-Seite geaendert?');

  const valid = t => /^\d{4}-\d\d-\d\d$/.test(t.von) && /^\d{4}-\d\d-\d\d$/.test(t.bis) && t.von <= t.bis
    && (new Date(t.bis) - new Date(t.von)) / 864e5 < LONGEST_DAYS; // sonst ein Testeintrag der IFF
  const all = new Map(known.map(t => [t.nummer, t]));
  for (const t of found.filter(valid)) {
    const old = all.get(t.nummer);
    if (old) all.set(t.nummer, { ...t, name: old.name }); // von Hand gewaehlte Namen bleiben
    else if (t.bis >= today) all.set(t.nummer, { ...t, name: german(t.name) });
  }
  const highest = Math.max(...all.keys());
  const list = [...all.values()].filter(t => t.bis >= oldest || t.nummer === highest);
  // Das naechste zuerst, vergangene am Schluss (das neuste zuerst): In dieser Reihenfolge laedt die App.
  list.sort((a, b) => (a.bis < today) - (b.bis < today) || (a.bis < today ? b.bis.localeCompare(a.bis) : a.von.localeCompare(b.von)));
  const line = t => `  { "nummer": ${t.nummer}, "name": ${JSON.stringify(t.name)}, "von": "${t.von}", "bis": "${t.bis}" }`;
  fs.writeFileSync(FILE, '[\n' + list.map(line).join(',\n') + '\n]\n');
})().catch(e => { console.error(e); process.exit(1); });
