// Download real club crests + official league logos for the landing page.
// Crests come through our own proxy (validated PNG); league logos are ESPN's
// official league logo URLs extracted from each league's scoreboard payload.
const fs = require('fs');
const path = require('path');

const H = ['https://site.api.espn.com', 'https://site.web.api.espn.com'];
const PROXY = 'https://nextlaga.belanga.dev/api/football';
const LEAGUES = { 'eng.1': 'eng1', 'esp.1': 'esp1', 'ita.1': 'ita1', 'ger.1': 'ger1', 'fra.1': 'fra1', 'ned.1': 'ned1', 'idn.1': 'idn1' };

const CREST_DIR = path.join(__dirname, 'crests');
const LEAGUE_DIR = path.join(__dirname, 'leagues');
fs.mkdirSync(CREST_DIR, { recursive: true });
fs.mkdirSync(LEAGUE_DIR, { recursive: true });

async function espn(p) {
  for (const h of H) {
    try {
      const r = await fetch(h + p, { signal: AbortSignal.timeout(12000), headers: { 'User-Agent': 'nextlaga-site/1.0' } });
      if (r.ok) return await r.json();
    } catch (_) {}
  }
  throw new Error('espn failed: ' + p);
}

async function dlPng(url, file) {
  const r = await fetch(url, { signal: AbortSignal.timeout(15000) });
  if (!r.ok) throw new Error(`HTTP ${r.status} ${url}`);
  const b = Buffer.from(await r.arrayBuffer());
  if (b.length < 400 || b.subarray(1, 4).toString() !== 'PNG') throw new Error('not a PNG: ' + url);
  fs.writeFileSync(file, b);
  return b.length;
}

async function crest(id, abbr) {
  const f = path.join(CREST_DIR, `${id}.png`);
  if (fs.existsSync(f)) return `${abbr}=${id} (cached)`;
  await dlPng(`${PROXY}/logo/${id}`, f);
  return `${abbr}=${id}`;
}

async function run() {
  // 1) league logos (official ESPN league logo hrefs) + league ids
  for (const [slug, out] of Object.entries(LEAGUES)) {
    try {
      const j = await espn(`/apis/site/v2/sports/soccer/${slug}/scoreboard?limit=50`);
      const lg = (j.leagues || [])[0] || {};
      const href = lg.logos && lg.logos[0] && lg.logos[0].href;
      if (href) {
        const size = await dlPng(href.replace(/^http:/, 'https:'), path.join(LEAGUE_DIR, `${out}.png`));
        console.log(`LEAGUE ${slug} id=${lg.id} "${lg.name}" -> leagues/${out}.png (${size}B)`);
      } else {
        console.log(`LEAGUE ${slug} id=${lg.id} "${lg.name}" -> NO LOGO HREF`);
      }
    } catch (e) { console.log(`LEAGUE ${slug} FAILED: ${e.message}`); }
  }

  // 2) club crests via proxy — build shortName -> id maps from live standings
  const map = {}; // abbr -> id
  for (const slug of Object.keys(LEAGUES)) {
    try {
      const st = await (await fetch(`${PROXY}/standings?league=${slug}&fresh=1`, { signal: AbortSignal.timeout(20000) })).json();
      for (const r of st.rows || []) {
        if (r.team && r.team.shortName && r.team.id) map[r.team.shortName] = r.team.id;
      }
    } catch (e) { console.log(`standings ${slug} failed: ${e.message}`); }
  }
  fs.writeFileSync(path.join(__dirname, 'crest-map.json'), JSON.stringify(map, null, 1));
  console.log('MAP:', JSON.stringify(map));

  // 3) the crests the page actually renders
  const wanted = ['COV','CHE','SUN','MCI','ARS','BRE','LIV','TOT','AVL','EVE','WHU','LEI','WOL','NEW',
                  'INT','COM','BAY','M05','PSG','MON','AJA','PSV','PSM','BAL'];
  const got = {}, missing = [];
  for (const abbr of wanted) {
    const id = map[abbr];
    if (!id) { missing.push(abbr); continue; }
    try { await crest(id, abbr); got[abbr] = id; }
    catch (e) { missing.push(`${abbr}(${e.message.slice(0, 30)})`); }
  }
  console.log('CRESTS OK:', JSON.stringify(got));
  console.log('MISSING:', JSON.stringify(missing));
}
run().catch(e => { console.error('FATAL', e); process.exit(1); });
