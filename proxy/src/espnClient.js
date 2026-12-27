/**
 * NextLaga proxy — ESPN upstream client + normalizers.
 *
 * All upstream ESPN access lives here. Every fetch carries a User-Agent and
 * fails over between ESPN's two edge hosts (site.api.espn.com fronts Akamai,
 * which 403-blocks some datacenter IP ranges; site.web.api serves the
 * identical API from an edge that accepts them).
 */
const ESPN_HOSTS = ['site.api.espn.com', 'site.web.api.espn.com'];
const UA = 'nextlaga-proxy/2.0';

export function siteBase(lg) { return `https://site.api.espn.com/apis/site/v2/sports/soccer/${lg}`; }
export function standingsUrl(lg) { return `https://site.api.espn.com/apis/v2/sports/soccer/${lg}/standings`; }

/** Fetch JSON from ESPN with host failover. Accepts full URLs or paths. */
export async function espn(urlOrPath) {
  const candidates = urlOrPath.startsWith('http')
    ? [urlOrPath, urlOrPath.replace('site.api.espn.com', 'site.web.api.espn.com')]
    : ESPN_HOSTS.map((h) => `https://${h}${urlOrPath}`);
  let lastErr;
  for (const url of candidates) {
    try {
      const res = await fetch(url, { headers: { 'User-Agent': UA } });
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      return await res.json();
    } catch (err) {
      lastErr = err;
    }
  }
  throw new Error(`all ESPN hosts failed for ${candidates[0]} (${lastErr && lastErr.message})`);
}

// ------------------------------ date helpers -------------------------------

export function ymd(d) { return d.toISOString().slice(0, 10).replace(/-/g, ''); }

export function addDays(d, n) { return new Date(d.getTime() + n * 86400000); }

/** YYYYMM of the month containing d. */
export function ymOf(d) {
  return `${d.getUTCFullYear()}${String(d.getUTCMonth() + 1).padStart(2, '0')}`;
}

/**
 * Monthly (YYYYMM) list covering the window. ESPN's soccer scoreboard only
 * accepts single days (YYYYMMDD) or whole months (YYYYMM) — ranges are a
 * HTTP 400 — so every season-wide pull is built from month queries.
 */
export function monthChunks(start, end) {
  const months = [];
  const cursor = new Date(Date.UTC(+start.slice(0, 4), +start.slice(4, 6) - 1, 1));
  const endYm = `${end.slice(0, 4)}${end.slice(4, 6)}`;
  for (;;) {
    const ym = ymOf(cursor);
    months.push(ym);
    if (ym >= endYm) break;
    cursor.setUTCMonth(cursor.getUTCMonth() + 1);
  }
  return months;
}

// ----------------------------- normalizers ---------------------------------

export function intScore(v) {
  if (v == null) return null;
  if (typeof v === 'number') return v;
  if (typeof v === 'string') { const n = parseInt(v, 10); return Number.isNaN(n) ? null : n; }
  if (typeof v === 'object' && v.displayValue != null) return intScore(v.displayValue);
  if (typeof v === 'object' && v.value != null) return intScore(v.value);
  return null;
}

export function normTeam(competitor) {
  const t = competitor.team || {};
  return {
    id: String(t.id ?? ''),
    name: t.displayName || t.shortDisplayName || t.name || t.location || String(t.id ?? ''),
    shortName: t.abbreviation || '',
    logo: t.logo || (Array.isArray(t.logos) && t.logos[0] && t.logos[0].href) || null,
    score: intScore(competitor.score),
  };
}

function prettifySlug(slug) {
  return String(slug)
    .split('-')
    .map((w) => (w ? w.charAt(0).toUpperCase() + w.slice(1) : w))
    .join(' ');
}

/**
 * Normalize one ESPN event into the proxy contract. `state` is ESPN's
 * pre/in/post; statusText carries the provider's own short label ("FT",
 * "67'", "HT", "Postponed"); clock carries the live display clock. `round`
 * is the competition round: event notes first, then cup season slugs
 * ("second-round", "league-phase"); league seasons use a constant slug, so
 * matchweeks are reconstructed later (see reconstructMatchweeks).
 */
export function normEvent(event, lg = null) {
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
  const note = Array.isArray(comp.notes) && comp.notes[0] && comp.notes[0].headline;
  const slug = event.season && event.season.slug;
  const slugRound = slug && !/^20\d{2}/.test(slug) ? prettifySlug(slug) : null;
  const round = note || (event.week ? `Matchweek ${event.week}` : slugRound);
  return {
    gameId: 'espn-' + event.id,
    // Full ISO-8601 with seconds (Instant.parse-friendly on Android).
    kickoffUtc: new Date(event.date).toISOString(),
    state,
    statusText: detail,
    clock: isLive ? (status.displayClock || '') : '',
    venue: venue || null,
    round: round || null,
    league: lg,
    home: normTeam(home),
    away: normTeam(away),
  };
}

/**
 * Reconstruct "Matchweek N" for a double round-robin league season: ESPN's
 * soccer events carry no round number, so rounds are rebuilt chronologically
 * — a match's week is one past whichever of its teams has played fewer
 * games (robust to postponements shifting matches into later slots).
 */
export function reconstructMatchweeks(matches) {
  const counts = new Map();
  const sorted = [...matches].sort((a, b) => a.kickoffUtc.localeCompare(b.kickoffUtc));
  for (const m of sorted) {
    const h = counts.get(m.home.id) ?? 0;
    const a = counts.get(m.away.id) ?? 0;
    const mw = Math.max(h, a) + 1;
    m.round = `Matchweek ${mw}`;
    counts.set(m.home.id, mw);
    counts.set(m.away.id, mw);
  }
  return matches;
}

/** Fetch and normalize a single UK matchday scoreboard for a league. */
export async function scoreboardDay(lg, ukDate) {
  const data = await espn(`${siteBase(lg)}/scoreboard?dates=${ukDate}&limit=200`);
  return (data.events || []).map((e) => normEvent(e, lg)).filter(Boolean);
}

/** Fetch and normalize a whole-month scoreboard (ESPN accepts YYYYMM only). */
export async function scoreboardMonth(lg, yearMonth) {
  const data = await espn(`${siteBase(lg)}/scoreboard?dates=${yearMonth}&limit=300`);
  return (data.events || []).map((e) => normEvent(e, lg)).filter(Boolean);
}

/** Merge helper preserving order and de-duplicating by gameId. */
export function mergeMatches(lists) {
  const out = [];
  const seen = new Set();
  for (const list of lists) {
    for (const m of list) {
      if (m && !seen.has(m.gameId)) { seen.add(m.gameId); out.push(m); }
    }
  }
  return out;
}

export function hasAnyLive(matches) { return matches.some((m) => m.state === 'in'); }

/**
 * One club's ESPN schedule for a league: results (seasontype=1) merged with
 * fixtures (?fixture=true, upcoming + in-play).
 */
export async function teamSchedule(lg, teamId) {
  const [results, fixtures] = await Promise.all([
    espn(`${siteBase(lg)}/teams/${teamId}/schedule?seasontype=1`),
    espn(`${siteBase(lg)}/teams/${teamId}/schedule?fixture=true`),
  ]);
  const filterOwn = (data) => (data.events || [])
    .filter((e) => !e.league || !e.league.slug || e.league.slug === lg)
    .map((e) => normEvent(e, lg))
    .filter(Boolean);
  return mergeMatches([filterOwn(results), filterOwn(fixtures)]);
}

// ------------------------------ standings ----------------------------------

/** Normalize one ESPN standings child (table/group) into flat rows. */
function normStandingsChild(child) {
  const entries = (child && child.standings && child.standings.entries) || [];
  return entries.map((entry) => {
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
      qualification: (entry.note && entry.note.description) || null,
      qualificationColor: (entry.note && entry.note.color) || null,
    };
  }).filter((r) => r.team.id && r.rank > 0);
}

/**
 * Full standings normalization handling single-table leagues AND multi-group
 * competitions. Returns { rows, groups }: `rows` is the first table (the
 * flat view kept for the app's club picker and legacy screens), `groups`
 * carries every table with its display name (single child → one group).
 */
export function normStandings(data, lg) {
  const children = (data && data.children) || [];
  const groups = children
    .map((child) => ({ name: (child && child.name) || 'Overall', rows: normStandingsChild(child) }))
    .filter((g) => g.rows.length > 0);
  const rows = groups.length > 0 ? groups[0].rows : [];
  return { rows, groups };
}

/**
 * Last-N results per team computed from recent scoreboards. Returns
 * Map<teamId, { form: 'WWDLW' (oldest→newest), results: [{res, ga, gf}] }>
 * where res is W/D/L and ga/gf the goals in that match (newest LAST).
 * Failures resolve to an empty map — form is enrichment, never fatal.
 */
export async function recentResults(lg, now = new Date(), months = 3) {
  const out = new Map();
  try {
    const cursor = new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), 1));
    const lists = [];
    for (let i = 0; i < months; i++) {
      lists.push(scoreboardMonth(lg, ymOf(cursor)));
      cursor.setUTCMonth(cursor.getUTCMonth() - 1);
    }
    const matches = mergeMatches(await Promise.all(lists))
      .filter((m) => m.state === 'post' && m.home.score != null && m.away.score != null)
      .sort((a, b) => a.kickoffUtc.localeCompare(b.kickoffUtc));
    for (const m of matches) {
      for (const [team, opp, gf, ga] of [
        [m.home, m.away, m.home.score, m.away.score],
        [m.away, m.home, m.away.score, m.home.score],
      ]) {
        if (!out.has(team.id)) out.set(team.id, { form: '', results: [] });
        const entry = out.get(team.id);
        entry.results.push({
          res: gf > ga ? 'W' : gf === ga ? 'D' : 'L',
          gf, ga,
        });
        if (entry.results.length > 5) entry.results.shift();
        entry.form = entry.results.map((r) => r.res).join('');
      }
    }
  } catch (_) { /* enrichment only */ }
  return out;
}

// ------------------------------- summary ------------------------------------

/**
 * Compact match summary (<5 KB): key events (goals, penalties, own goals,
 * red cards) and last-5 head-to-head meetings. Extraction is defensive —
 * ESPN's summary payload varies; anything missing degrades to empty lists.
 */
export async function matchSummary(lg, eventId) {
  const data = await espn(`${siteBase(lg)}/summary?event=${eventId}`);
  const comp = (data.header && data.header.competitions && data.header.competitions[0]) || {};
  const statusType = (comp.status && comp.status.type) || {};
  const competitors = comp.competitors || [];
  const home = competitors.find((c) => c.homeAway === 'home') || null;
  const away = competitors.find((c) => c.homeAway === 'away') || null;

  const GOAL_RE = /goal|penalty - scored/i;
  const OWN_RE = /own goal/i;
  const RED_RE = /red card/i;
  const keyEvents = (Array.isArray(data.keyEvents) ? data.keyEvents : [])
    .map((ev) => {
      const type = (ev.type && ev.type.text) || '';
      // Soccer key events carry the player in participants[0].athlete
      // (athletesInvolved is an NFL field); shortText ("Chris Richards
      // Yellow Card") is the last-resort fallback.
      const athlete =
        (Array.isArray(ev.participants) && ev.participants[0] && ev.participants[0].athlete) ||
        (Array.isArray(ev.athletesInvolved) && ev.athletesInvolved[0]) ||
        null;
      const shortTextName =
        (ev.shortText && type && String(ev.shortText).replace(type, '').trim()) || '';
      const player =
        (athlete && (athlete.displayName || athlete.shortName || athlete.fullName)) ||
        (shortTextName.length > 1 ? shortTextName : null) ||
        null;
      if (!player && !type) return null;
      return {
        minute: (ev.clock && ev.clock.displayValue) || null,
        teamId: String((ev.team && ev.team.id) ?? ''),
        playerName: player,
        type,
        isGoal: GOAL_RE.test(type) && !OWN_RE.test(type),
        isOwnGoal: OWN_RE.test(type),
        isRedCard: RED_RE.test(type),
      };
    })
    .filter(Boolean)
    .slice(0, 30);

  // Head-to-head: ESPN serves this as seasonseries[0].events (fallback:
  // headToHeadGames, array of games). Both normalize to compact meetings.
  let rawH2H = [];
  const series = Array.isArray(data.seasonseries)
    ? data.seasonseries.find((s) => s && s.type === 'head-to-head' && Array.isArray(s.events)) : null;
  if (series) rawH2H = series.events;
  else if (Array.isArray(data.headToHeadGames)) rawH2H = data.headToHeadGames.flat();
  const meetings = rawH2H
    .map((g) => {
      const comps = (g.competitions && g.competitions[0] && g.competitions[0].competitors) ||
        (Array.isArray(g.competitors) ? g.competitors : null);
      if (!comps) return null;
      const h = comps.find((c) => c.homeAway === 'home') || comps[0];
      const a = comps.find((c) => c.homeAway === 'away') || comps[1];
      if (!h || !a) return null;
      const hs = intScore(h.score);
      const as = intScore(a.score);
      if (hs == null || as == null) return null;
      return {
        date: String(g.date || '').slice(0, 10),
        homeTeamId: String((h.team && h.team.id) ?? ''),
        homeShortName: (h.team && (h.team.abbreviation || h.team.shortDisplayName)) || '',
        awayTeamId: String((a.team && a.team.id) ?? ''),
        awayShortName: (a.team && (a.team.abbreviation || a.team.shortDisplayName)) || '',
        homeScore: hs,
        awayScore: as,
        winnerTeamId: hs > as ? String((h.team && h.team.id) ?? '') : as > hs ? String((a.team && a.team.id) ?? '') : null,
      };
    })
    .filter(Boolean)
    .sort((x, y) => String(y.date).localeCompare(String(x.date)))
    .slice(0, 5);

  const record = { home: 0, draws: 0, away: 0 };
  for (const m of meetings) {
    if (m.winnerTeamId == null) record.draws += 1;
    else if (m.winnerTeamId === m.homeTeamId) record.home += 1;
    else record.away += 1;
  }

  return {
    gameId: 'espn-' + eventId,
    state: statusType.state || 'pre',
    statusText: String(statusType.shortDetail || statusType.detail || ''),
    home: home ? { id: String((home.team && home.team.id) ?? ''), shortName: (home.team && home.team.abbreviation) || '', score: intScore(home.score) } : null,
    away: away ? { id: String((away.team && away.team.id) ?? ''), shortName: (away.team && away.team.abbreviation) || '', score: intScore(away.score) } : null,
    keyEvents,
    h2h: { record, meetings },
  };
}

// ---------------- TheSportsDB adapter (idn.1, dormant) ----------------------
// ESPN's idn.1 coverage stopped at the 2025 season (Liga 1) and has no data
// for the rebranded 2026/27 BRI Super League. TheSportsDB (the community
// source lagakini.com is built on) carries the live season, so for idn.1 the
// proxy fetches TSDB and normalizes into the exact ESPN shapes above. The
// free key is Cloudflare rate-limited, hence the 2.5 s-spaced queue + retry.
// Re-adding 'idn.1' to src/leagues.js reactivates it everywhere.

const TSDB = {
  base: 'https://www.thesportsdb.com/api/v1/json/123',
  leagueId: '4790', // Indonesian Super League (season 2026-2027)
  season: '2026-2027',
};

export const TSDB_TEAM_ID_FLOOR = 100000; // TSDB club ids are 6+ digits, ESPN's < 10000

async function tsdb(pathAndQuery) {
  const res = await fetch(`${TSDB.base}${pathAndQuery}`, { headers: { 'User-Agent': UA } });
  if (!res.ok) throw new Error(`TSDB HTTP ${res.status}`);
  const text = await res.text();
  try { return JSON.parse(text); } catch (_) { throw new Error('TSDB returned non-JSON'); }
}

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
    round: e.intRound ? `Matchweek ${e.intRound}` : null,
    league: 'idn.1',
    home: tsdbTeam({ id: e.idHomeTeam, n: e.strHomeTeam, g: e.intHomeScore }, e.strHomeTeamBadge),
    away: tsdbTeam({ id: e.idAwayTeam, n: e.strAwayTeam, g: e.intAwayScore }, e.strAwayTeamBadge),
  };
}

export function tsdbList(payload) {
  const events = (payload && (payload.events || payload.results)) || [];
  return events.map(tsdbEvent).filter(Boolean);
}

/** Union of TSDB matchdays for the given UTC dates (dedup + order kept). */
export async function tsdbWindow(dates) {
  const dash = (d) => `${d.slice(0, 4)}-${d.slice(4, 6)}-${d.slice(6, 8)}`;
  const lists = await Promise.all(dates.map((d) => tsdbThrottled(`/eventsday.php?d=${dash(d)}&l=${TSDB.leagueId}`)));
  const matches = mergeMatches(lists.map((r) => tsdbList(r)));
  return { cachedAt: new Date().toISOString(), hasLive: hasAnyLive(matches), matches };
}

/** eventsday is the most rate-limited TSDB endpoint; fall back to the
 *  season + next/past league pulls and filter to the window instead. */
export async function tsdbWindowWithFallback(dates) {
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

/** TSDB league table (dormant idn.1 support). */
export async function tsdbStandings() {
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
  return { cachedAt: new Date().toISOString(), rows, groups: [{ name: 'Overall', rows }] };
}

/** TSDB club badge URL for the logo route (dormant idn.1 support). */
export async function tsdbBadgeUrl(teamId) {
  const meta = await tsdbThrottled(`/lookupteam.php?id=${teamId}`);
  const raw = meta && meta.teams && meta.teams[0] && (meta.teams[0].strBadge || meta.teams[0].strTeamBadge) || '';
  const url = String(raw).replace(/\/tiny$/, '');
  if (!url) throw new Error('no TSDB badge for id');
  return url;
}
