/**
 * NextLaga — Express.js Caching Proxy for ESPN's public soccer API
 * ----------------------------------------------------------------
 * Sits between the Android app (and Glance widget) and ESPN's public soccer
 * endpoints. No API keys anywhere. Provides (each accepting ?league=<slug>,
 * default eng.1):
 *
 *   GET /api/football/today             — today's WIB fixture window (merged UK D-1 + D)
 *   GET /api/football/upcoming          — league fixtures for the next ~9 days
 *   GET /api/football/team/:teamId      — one club's season schedule (ESPN numeric id)
 *   GET /api/football/standings         — full league table
 *   GET /api/football/logo/:teamId      — club crest PNG (ESPN CDN, disk-cached)
 *   GET /health                         — liveness probe
 *
 * The legacy /api/epl/* paths are kept as aliases of eng.1.
 *
 * Leagues served (ESPN slugs): eng.1 (Premier League), esp.1 (LaLiga),
 * ita.1 (Serie A), ger.1 (Bundesliga), fra.1 (Ligue 1), ned.1 (Eredivisie).
 * (idn.1 / Indonesian Super League is temporarily disabled -- see LEAGUES.)
 *
 * Two-tier cache (memory + disk with stale fallback). Adaptive TTLs:
 *   today      30 s while any match is in play, otherwise 15 min
 *   team       60 s while a matchday is underway (kickoff within -3.5 h … +3 h),
 *              otherwise 12 h — keeps LIVE states flowing into season schedules
 *   standings  30 min (the app passes ?fresh=1 on manual refresh to bypass)
 *
 * Run:  npm install && npm start   (PORT env var optional, default 3000)
 * Emulator note: Android reaches this host via http://10.0.2.2:3000/
 */
const express = require('express');
const fs = require('fs');
const path = require('path');

const PORT = process.env.PORT || 3000;

// Leagues the proxy serves. Unknown ?league= values fall back to eng.1.
// NOTE: idn.1 (Indonesian Super League) is disabled for now -- ESPN stopped at
// the 2025 season and TheSportsDB (the only live source) rate-limits server
// IPs hard. The TSDB adapter below stays ready; re-add 'idn.1' to reactivate.
const LEAGUES = ['eng.1', 'esp.1', 'ita.1', 'ger.1', 'fra.1', 'ned.1'];
function leagueOf(req) {
  const lg = String(req.query.league || 'eng.1');
  return LEAGUES.includes(lg) ? lg : 'eng.1';
}

function siteBase(lg) { return `https://site.api.espn.com/apis/site/v2/sports/soccer/${lg}`; }
function standingsUrl(lg) { return `https://site.api.espn.com/apis/v2/sports/soccer/${lg}/standings`; }

// ESPN fronts site.api with Akamai, which 403-blocks some datacenter IP
// ranges (e.g. Tencent Cloud). site.web.api serves the identical API from
// an edge that accepts them, so espn() fails over between the hosts.
const ESPN_HOSTS = ['site.api.espn.com', 'site.web.api.espn.com'];

// ---------------------- TheSportsDB adapter (idn.1) ------------------------
// ESPN's idn.1 coverage stopped at the 2025 season (Liga 1) and has no data
// for the rebranded 2026/27 BRI Super League (new clubs: PSIM Yogyakarta,
// Garudayaksa, Java United, ...). The same community source lagakini.com's
// schedule JSON is built from -- TheSportsDB (event ids tsdb-*) -- carries
// the live 2026-2027 season, so for idn.1 the proxy fetches TheSportsDB
// (free community key) and normalizes everything into the exact ESPN shapes
// the routes below produce. The app cannot tell the difference.
const TSDB = {
  base: 'https://www.thesportsdb.com/api/v1/json/123',
  leagueId: '4790', // Indonesian Super League (div 1, season 2026-2027)
  season: '2026-2027',
};
const TSDB_TEAM_ID_FLOOR = 100000; // TSDB club ids are 6+ digits, ESPN's are < 10000

async function tsdb(pathAndQuery) {
  const res = await fetch(`${TSDB.base}${pathAndQuery}`, { headers: { 'User-Agent': 'nextlaga-proxy/1.0' } });
  if (!res.ok) throw new Error(`TSDB HTTP ${res.status}`);
  const text = await res.text();
  try { return JSON.parse(text); } catch (_) { throw new Error('TSDB returned non-JSON'); }
}

// TSDB's free key is Cloudflare rate-limited (error 1015 fires after a few
// requests per second), so every call goes through a 1.1 s-spaced queue and
// gets one delayed retry. The two-tier cache above keeps this cheap.
let tsdbChain = Promise.resolve();
function tsdbThrottled(pathAndQuery) {
  const attempt = () => tsdb(pathAndQuery).catch((err) =>
    new Promise((resolve, reject) => setTimeout(() => (err && String(err.message).includes('1015')
      ? tsdb(pathAndQuery).then(resolve, reject)
      : reject(err)), 1700)));
  const result = tsdbChain.then(attempt, attempt);
  tsdbChain = result.catch(() => {}).then(() => new Promise((r) => setTimeout(r, 2500)));
  return result;
}

/** TSDB strStatus -> [espn state, statusText] (Mappers.kt understands both). */
function tsdbState(e) {
  const raw = String((e && e.strStatus) || 'NS').trim();
  const key = raw.toLowerCase();
  const map = {
    ns: ['pre', 'Scheduled'],
    'match finished': ['post', 'FT'],
    ft: ['post', 'FT'],
    aet: ['post', 'FT-AET'],
    pen: ['post', 'FT-PEN'],
    '1h': ['in', '1H'],
    '2h': ['in', '2H'],
    ht: ['in', 'HT'],
    live: ['in', 'LIVE'],
    postponed: ['pre', 'Postponed'],
    ppd: ['pre', 'Postponed'],
    cancelled: ['pre', 'Cancelled'],
    canceled: ['pre', 'Cancelled'],
    suspended: ['pre', 'Suspended'],
  };
  if (map[key]) return map[key];
  if (/^\d+['']?$/.test(key)) return ['in', raw]; // TSDB sometimes reports the live minute
  return ['pre', 'Scheduled'];
}

function tsdbShortName(name) {
  return String(name || '').replace(/[^A-Za-z]/g, '').slice(0, 3).toUpperCase();
}

function tsdbTeam(p, badge) {
  return {
    id: String(p.id ?? ''),
    name: p.n || '',
    shortName: tsdbShortName(p.n),
    logo: badge || null,
    score: intScore(p.g),
  };
}

function tsdbEvent(e) {
  if (!e || !e.idEvent || !e.idHomeTeam || !e.idAwayTeam) return null;
  const [state, statusText] = tsdbState(e);
  let iso = e.strTimestamp || (e.dateEvent ? `${e.dateEvent}T${e.strTime || '00:00:00'}` : null);
  if (!iso) return null;
  if (!/Z$|[+-]\d\d:\d\d$/.test(iso)) iso += 'Z';
  return {
    gameId: 'tsdb-' + e.idEvent,
    kickoffUtc: new Date(iso).toISOString(),
    state,
    statusText,
    clock: state === 'in' ? statusText : '',
    venue: e.strVenue || null,
    home: tsdbTeam({ id: e.idHomeTeam, n: e.strHomeTeam, g: e.intHomeScore }, e.strHomeTeamBadge),
    away: tsdbTeam({ id: e.idAwayTeam, n: e.strAwayTeam, g: e.intAwayScore }, e.strAwayTeamBadge),
  };
}

function tsdbList(payload) {
  const events = (payload && (payload.events || payload.results)) || [];
  return events.map(tsdbEvent).filter(Boolean);
}

/** Union of TSDB matchdays for the given UTC dates (dedup + order kept). */
async function tsdbWindow(dates) {
  const dash = (d) => `${d.slice(0, 4)}-${d.slice(4, 6)}-${d.slice(6, 8)}`;
  const lists = await Promise.all(dates.map((d) => tsdbThrottled(`/eventsday.php?d=${dash(d)}&l=${TSDB.leagueId}`)));
  const matches = mergeMatches(lists.map((r) => tsdbList(r)));
  return { cachedAt: new Date().toISOString(), hasLive: hasAnyLive(matches), matches };
}

/** eventsday is the most rate-limited TSDB endpoint; when it is blocked we
 *  rebuild the window from the season + next/past league pulls instead. */
async function tsdbWindowWithFallback(dates) {
  try {
    return await tsdbWindow(dates);
  } catch (err) {
    const start = dates[0], end = dates[dates.length - 1];
    const lists = await Promise.all([
      tsdbThrottled(`/eventspastleague.php?id=${TSDB.leagueId}`),
      tsdbThrottled(`/eventsnextleague.php?id=${TSDB.leagueId}`),
      tsdbThrottled(`/eventsseason.php?id=${TSDB.leagueId}&s=${TSDB.season}`),
    ]);
    const all = mergeMatches(lists.map((r) => tsdbList(r)));
    const matches = all.filter((m) => {
      const d = m.kickoffUtc.slice(0, 10).replace(/-/g, '');
      return d >= start && d <= end;
    });
    return { cachedAt: new Date().toISOString(), hasLive: hasAnyLive(matches), matches };
  }
}

const CACHE_DIR = path.join(__dirname, '.cache');
if (!fs.existsSync(CACHE_DIR)) fs.mkdirSync(CACHE_DIR, { recursive: true });
const LOGO_DIR = path.join(CACHE_DIR, 'logos');
if (!fs.existsSync(LOGO_DIR)) fs.mkdirSync(LOGO_DIR, { recursive: true });

// ----------------------------- TTL policy ---------------------------------
const TTL = {
  todayLiveMs: 30 * 1000,          // a match is in play right now
  todayIdleMs: 15 * 60 * 1000,     // idle day
  upcomingMs: 6 * 60 * 60 * 1000,  // next ~9 days
  teamMs: 12 * 60 * 60 * 1000,     // club season schedule, idle day
  teamLiveMs: 60 * 1000,           // club season schedule during its matchday
  standingsMs: 30 * 60 * 1000,     // league table
};

/**
 * True when the cached season schedule has a match inside the live window
 * (kickoff between 3.5 h ago and 3 h ahead): scores/states can change every
 * minute, so the schedule must be re-fetched almost live.
 */
function insideMatchdayWindow(entry) {
  const matches = (entry && entry.payload && entry.payload.matches) || [];
  const now = Date.now();
  return matches.some((m) => {
    const t = Date.parse(m.kickoffUtc);
    return !Number.isNaN(t) && t > now - 3.5 * 3600e3 && t < now + 3 * 3600e3;
  });
}

function ttlForKey(key, entry) {
  if (key.startsWith('today-')) return entry && entry.hasLive ? TTL.todayLiveMs : TTL.todayIdleMs;
  if (key.startsWith('upcoming-')) return TTL.upcomingMs;
  if (key.startsWith('team-')) return insideMatchdayWindow(entry) ? TTL.teamLiveMs : TTL.teamMs;
  if (key.startsWith('standings-')) return TTL.standingsMs;
  return TTL.todayIdleMs;
}

// --------------------------- two-tier cache -------------------------------
const memory = new Map(); // key -> { at, payload, stale?: boolean, hasLive?: boolean }

function diskPath(key) { return path.join(CACHE_DIR, key.replace(/[^a-z0-9_-]/gi, '_') + '.json'); }

function readDisk(key) {
  try {
    const raw = fs.readFileSync(diskPath(key), 'utf8');
    return JSON.parse(raw);
  } catch (_) { return null; }
}

function writeDisk(key, entry) {
  try {
    const tmp = diskPath(key) + '.tmp';
    fs.writeFileSync(tmp, JSON.stringify(entry));
    fs.renameSync(tmp, diskPath(key));
  } catch (_) { /* best effort */ }
}

/**
 * Shared route handler: serve fresh cache, else fetch upstream, else fall
 * back to stale cache (flagged `stale: true`) so the app can render its
 * offline state honestly. `fresh` (?fresh=1) bypasses the cache read for
 * manual refreshes while still refreshing the stored copy.
 */
async function serve(key, res, fetcher, fresh = false) {
  const now = Date.now();
  const mem = memory.get(key);
  const cached = mem || readDisk(key);
  if (!fresh && cached && now - cached.at < ttlForKey(key, cached)) {
    res.json({ ...cached.payload, source: 'cache' });
    return;
  }
  try {
    const payload = await fetcher();
    const entry = { at: now, payload, hasLive: !!payload.hasLive };
    memory.set(key, entry);
    writeDisk(key, entry);
    res.json({ ...payload, source: 'live' });
  } catch (err) {
    if (cached) {
      res.json({ ...cached.payload, source: 'stale', stale: true });
      console.error(`[${key}] upstream failed, serving stale: ${err.message}`);
    } else {
      console.error(`[${key}] upstream failed, no cache: ${err.message}`);
      res.status(502).json({ error: 'Upstream ESPN fetch failed', detail: String(err.message || err) });
    }
  }
}

// --------------------------- upstream helpers ------------------------------
async function espn(urlOrPath) {
  const candidates = urlOrPath.startsWith('http')
    ? [urlOrPath, urlOrPath.replace('site.api.espn.com', 'site.web.api.espn.com')]
    : ESPN_HOSTS.map((h) => `https://${h}${urlOrPath}`);
  let lastErr;
  for (const url of candidates) {
    try {
      const res = await fetch(url, { headers: { 'User-Agent': 'nextlaga-proxy/1.0' } });
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      return res.json();
    } catch (err) {
      lastErr = err;
    }
  }
  throw new Error(`all ESPN hosts failed for ${candidates[0]} (${lastErr && lastErr.message})`);
}

function ymd(d) { return d.toISOString().slice(0, 10).replace(/-/g, ''); }

function addDays(d, n) { return new Date(d.getTime() + n * 86400000); }

function intScore(v) {
  if (v == null) return null;
  if (typeof v === 'number') return v;
  if (typeof v === 'string') { const n = parseInt(v, 10); return Number.isNaN(n) ? null : n; }
  if (typeof v === 'object' && v.displayValue != null) return intScore(v.displayValue);
  if (typeof v === 'object' && v.value != null) return intScore(v.value);
  return null;
}

function normTeam(competitor) {
  const t = competitor.team || {};
  return {
    id: String(t.id ?? ''),
    name: t.displayName || t.shortDisplayName || t.name || t.location || String(t.id ?? ''),
    shortName: t.abbreviation || '',
    logo: t.logo || (Array.isArray(t.logos) && t.logos[0] && t.logos[0].href) || null,
    score: intScore(competitor.score),
  };
}

/**
 * Normalize one ESPN event into the proxy contract. `state` is ESPN's
 * pre/in/post; statusText carries the provider's own short label ("FT",
 * "67'", "HT", "Postponed"); clock carries the live display clock.
 */
function normEvent(event) {
  const comp = event.competitions && event.competitions[0];
  if (!comp) return null;
  const status = comp.status || {};
  const type = status.type || {};
  const state = type.state || 'pre';
  const detail = String(type.shortDetail || type.detail || type.description || '');
  const isLive = state === 'in';
  const home = (comp.competitors || []).find((c) => c.homeAway === 'home');
  const away = (comp.competitors || []).find((c) => c.homeAway === 'away');
  if (!home || !away) return null;
  const venueFullName = comp.venue && comp.venue.fullName;
  const venueCity = comp.venue && comp.venue.address && comp.venue.address.city;
  const venue = [venueFullName, venueCity].filter(Boolean).join(', ');
  return {
    gameId: 'espn-' + event.id,
    // Full ISO-8601 with seconds (Instant.parse-friendly on Android).
    kickoffUtc: new Date(event.date).toISOString(),
    state,
    statusText: detail,
    clock: isLive ? (status.displayClock || '') : '',
    venue: venue || null,
    home: normTeam(home),
    away: normTeam(away),
  };
}

/** Fetch and normalize a single UK matchday scoreboard for a league. */
async function scoreboardDay(lg, ukDate) {
  const data = await espn(`${siteBase(lg)}/scoreboard?dates=${ukDate}&limit=200`);
  return (data.events || []).map(normEvent).filter(Boolean);
}

/** Merge helper preserving order and de-duplicating by gameId. */
function mergeMatches(lists) {
  const out = [];
  const seen = new Set();
  for (const list of lists) {
    for (const m of list) {
      if (m && !seen.has(m.gameId)) { seen.add(m.gameId); out.push(m); }
    }
  }
  return out;
}

function hasAnyLive(matches) { return matches.some((m) => m.state === 'in'); }

/** Normalize one club's ESPN schedule payload, keeping only the league's own
 *  events (schedules can include cup competitions with different slugs). */
function normScheduleEvents(data, lg) {
  return (data.events || [])
    .filter((e) => !e.league || e.league.slug === lg)
    .map(normEvent)
    .filter(Boolean);
}// -------------------------------- routes -----------------------------------
const app = express();
app.set('json spaces', 0);
app.use((req, res, next) => { res.set('Cache-Control', 'no-store'); next(); });

function registerRoutes(base) {
  /**
   * Today's WIB fixture window. ESPN indexes matchdays by UK date, while the
   * app operates in WIB (UTC+7): a match at 00:30–04:00 WIB belongs to the
   * previous UK day. ESPN does not accept date ranges on this endpoint
   * (HTTP 400), so the proxy fetches UK dates D-1 and D and merges them —
   * the app then filters by exact WIB calendar day.
   */
  app.get(`${base}/today`, async (req, res) => {
    const lg = leagueOf(req);
    const now = new Date();
    const d0 = ymd(addDays(now, -1));
    const d1 = ymd(now);
    await serve(`today-${lg}`, res, async () => {
      if (lg === 'idn.1') return tsdbWindowWithFallback([d0, d1]);
      const matches = mergeMatches(await Promise.all([scoreboardDay(lg, d0), scoreboardDay(lg, d1)]));
      return { cachedAt: new Date().toISOString(), hasLive: hasAnyLive(matches), matches };
    }, req.query.fresh === '1');
  });

  /** League-wide fixtures for the next ~9 days (extra day covers WIB rollover). */
  app.get(`${base}/upcoming`, async (req, res) => {
    const lg = leagueOf(req);
    await serve(`upcoming-${lg}`, res, async () => {
      const now = new Date();
      const days = [];
      for (let i = 0; i <= 8; i++) days.push(ymd(addDays(now, i)));
      if (lg === 'idn.1') return tsdbWindowWithFallback(days);
      const matches = mergeMatches(await Promise.all(days.map((d) => scoreboardDay(lg, d))));
      return { cachedAt: new Date().toISOString(), hasLive: hasAnyLive(matches), matches };
    }, req.query.fresh === '1');
  });

  /**
   * One club's season schedule (ESPN numeric team id, e.g. Chelsea = 363).
   * ESPN splits this into two views: results (default/seasontype=1 → played
   * matches) and fixtures (?fixture=true → upcoming ones, including in-play).
   * Both are fetched and merged so the app can compute next / upcoming /
   * recent from one call.
   */
  app.get(`${base}/team/:teamId`, async (req, res) => {
    const lg = leagueOf(req);
    const teamId = String(req.params.teamId).replace(/\D/g, '');
    await serve(`team-${lg}-${teamId}`, res, async () => {
      if (lg === 'idn.1') {
        // TSDB free tier: next + last fixtures per club, merged into one view.
        const [nx, last] = await Promise.all([
          tsdbThrottled(`/eventsnext.php?id=${teamId}`).replace_PLACEHOLDER,
          tsdbThrottled(`/eventslast.php?id=${teamId}`),
        ]);
        const matches = mergeMatches([tsdbList(nx), tsdbList(last)]);
        return { cachedAt: new Date().toISOString(), hasLive: hasAnyLive(matches), matches };
      }
      const data = await espn(`${siteBase(lg)}/teams/${teamId}/schedule?seasontype=1`);
      const fixtures = await espn(`${siteBase(lg)}/teams/${teamId}/schedule?fixture=true`);
      const matches = mergeMatches([
        normScheduleEvents(data, lg), // played (post)
        normScheduleEvents(fixtures, lg), // upcoming + in-play (pre/in)
      ]);
      return { cachedAt: new Date().toISOString(), hasLive: hasAnyLive(matches), matches };
    }, req.query.fresh === '1');
  });

  /** Full league table, normalized to flat rows with numeric stats. */
  app.get(`${base}/standings`, async (req, res) => {
    const lg = leagueOf(req);
    await serve(`standings-${lg}`, res, async () => {
      if (lg === 'idn.1') {
        const t = await tsdbThrottled(`/lookuptable.php?l=${TSDB.leagueId}&s=${TSDB.season}`);
        const rows = ((t && t.table) || []).map((r) => ({
          rank: intScore(r.intRank) ?? 0,
          team: {
            id: String(r.idTeam ?? ''),
            name: r.strTeam || '',
            shortName: tsdbShortName(r.strTeam),
            logo: String(r.strBadge || '').replace(/\/tiny$/, '') || null,
          },
          played: intScore(r.intPlayed) ?? 0,
          won: intScore(r.intWin) ?? 0,
          drawn: intScore(r.intDraw) ?? 0,
          lost: intScore(r.intLoss) ?? 0,
          goalsFor: intScore(r.intGoalsFor) ?? 0,
          goalsAgainst: intScore(r.intGoalsAgainst) ?? 0,
          goalDifference: intScore(r.intGoalDifference) ?? 0,
          points: intScore(r.intPoints) ?? 0,
          pointsDeducted: 0,
          qualification: r.strDescription || null,
        })).filter((r) => r.team.id && r.rank > 0);
        return { cachedAt: new Date().toISOString(), rows };
      }
      const data = await espn(standingsUrl(lg));
      const entries = data.children?.[0]?.standings?.entries || [];
      const rows = entries.map((entry) => {
        const stats = {};
        for (const s of entry.stats || []) stats[s.name] = s.value;
        const t = entry.team || {};
        const num = (name, fallback = 0) => {
          const v = stats[name];
          return typeof v === 'number' ? Math.round(v) : fallback;
        };
        return {
          rank: num('rank'),
          team: {
            id: String(t.id ?? ''),
            name: t.displayName || t.shortDisplayName || t.name || '',
            shortName: t.abbreviation || '',
            logo: (t.logo || (Array.isArray(t.logos) && t.logos[0] && t.logos[0].href)) || null,
          },
          played: num('gamesPlayed'),
          won: num('wins'),
          drawn: num('ties'),
          lost: num('losses'),
          goalsFor: num('pointsFor'),
          goalsAgainst: num('pointsAgainst'),
          goalDifference: num('pointDifferential'),
          points: num('points'),
          pointsDeducted: num('deductions'),
          qualification: (entry.note && (entry.note.color || entry.note.description)) || null,
        };
      }).filter((r) => r.team.id && r.rank > 0);
      return { cachedAt: new Date().toISOString(), rows };
    }, req.query.fresh === '1');
  });
}

['/api/epl', '/api/football'].forEach(registerRoutes);

app.get(['/health', '/api/football/health'], (req, res) =>
  res.json({ ok: true, leagues: LEAGUES, uptime: process.uptime() }));

/** Club crest PNG (ESPN CDN), cached on disk — the app/widget use this for
 *  any club without a bundled badge. Crest ids are global across leagues. */
app.get(['/api/epl/logo/:teamId', '/api/football/logo/:teamId'], async (req, res) => {
  const id = String(req.params.teamId).replace(/\D/g, '');
  if (!id) return res.status(400).json({ error: 'numeric teamId required' });
  const file = path.join(LOGO_DIR, `${id}.png`);
  res.set('Cache-Control', 'public, max-age=604800, immutable');
  if (fs.existsSync(file) && fs.statSync(file).size > 0) {
    res.type('image/png').send(fs.readFileSync(file));
    return;
  }
  try {
    if (+id >= TSDB_TEAM_ID_FLOOR) {
      // TSDB club badge (idn.1 rosters use TSDB ids); same disk cache.
      const meta = await tsdbThrottled(`/lookupteam.php?id=${id}`);
      const raw = meta && meta.teams && meta.teams[0] && (meta.teams[0].strBadge || meta.teams[0].strTeamBadge) || '';
      const url = String(raw).replace(/\/tiny$/, '');
      if (!url) throw new Error('no TSDB badge for id');
      const upstream = await fetch(url, { headers: { 'User-Agent': 'nextlaga-proxy/1.0' } });
      if (!upstream.ok) throw new Error(`HTTP ${upstream.status}`);
      const buf = Buffer.from(await upstream.arrayBuffer());
      if (buf.length < 500) throw new Error('badge too small');
      const tmp = `${file}.tmp`;
      fs.writeFileSync(tmp, buf);
      fs.renameSync(tmp, file);
      res.type(buf.subarray(1, 4).toString() === 'PNG' ? 'image/png' : 'image/jpeg').send(buf);
      return;
    }
    const upstream = await fetch(`https://a.espncdn.com/i/teamlogos/soccer/500/${id}.png`, {
      headers: { 'User-Agent': 'nextlaga-proxy/1.0' },
    });
    if (!upstream.ok) throw new Error(`HTTP ${upstream.status}`);
    const buf = Buffer.from(await upstream.arrayBuffer());
    if (buf.length < 1000 || buf.subarray(1, 4).toString() !== 'PNG') throw new Error('not a PNG');
    const tmp = `${file}.tmp`;
    fs.writeFileSync(tmp, buf);
    fs.renameSync(tmp, file);
    res.type('image/png').send(buf);
  } catch (err) {
    console.error(`[logo:${id}] ${err.message}`);
    res.status(404).json({ error: 'crest unavailable', detail: String(err.message || err) });
  }
});

app.listen(PORT, () => {
  console.log(`NextLaga caching proxy listening on http://localhost:${PORT}`);
  console.log(`Leagues: ${LEAGUES.join(', ')}`);
  console.log(`Android emulator base URL: http://10.0.2.2:${PORT}/`);
});
