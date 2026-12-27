// grab the remaining crests (real ESPN ids from crest-map.json)
const fs = require('fs');
const PROXY = 'https://nextlaga.belanga.dev/api/football/logo/';
const want = { '382': 'Man City', '132': 'Bayern', '2572': 'Como', '384': 'Crystal Palace', '370': 'Fulham', '306': 'Hull', '357': 'Leeds', '17733': 'Bali United', '360': 'Man Utd', '393': 'Forest' };
(async () => {
  for (const [id, name] of Object.entries(want)) {
    const f = `crests/${id}.png`;
    if (fs.existsSync(f)) { console.log(`${id} cached`); continue; }
    const r = await fetch(PROXY + id, { signal: AbortSignal.timeout(15000) });
    if (!r.ok) { console.log(`${id} FAIL ${r.status}`); continue; }
    const b = Buffer.from(await r.arrayBuffer());
    if (b.length < 400 || b.subarray(1, 4).toString() !== 'PNG') { console.log(`${id} not png`); continue; }
    fs.writeFileSync(f, b);
    console.log(`${id} ${name} ok ${b.length}B`);
  }
})();
