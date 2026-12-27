/**
 * NextLaga — Express.js Caching Proxy for ESPN's public soccer API
 * ----------------------------------------------------------------
 * Sits between the Android app (and Glance widget) and ESPN's public soccer
 * endpoints. No API keys anywhere.
 *
 * Legacy routes (kept for the shipped app versions), each taking ?league=
 * (default eng.1):
 *   GET /api/football/today             — today's WIB fixture window (merged UK D-1 + D)
 *   GET /api/football/upcoming          — league fixtures for the next ~9 days
 *   GET /api/football/team/:teamId      — one club's season schedule (ESPN numeric id)
 *   GET /api/football/standings         — full league table
 *   GET /api/football/logo/:teamId      — club crest PNG (ESPN CDN, disk-cached)
 * (the /api/epl/* aliases are preserved too)
 *
 * v2 routes (multi-league + fan analytics):
 *   GET /api/leagues                    — league catalog grouped by category (+ crest, season)
 *   GET /api/:league/schedule/full      — entire season fixtures grouped by Matchweek/Round
 *   GET /api/:league/standings          — full table(s) with qualification zones + form + momentum
 *   GET /api/multi/today?leagues=a,b,c  — today's matches across selected leagues in parallel
 *   GET /api/:league/team/:teamId/full  — a club's season across league + cups/continental
 *   GET /api/:league/match/:eventId/summary — compact key events + last-5 H2H
 *   GET /health                         — liveness probe
 *
 * Run:  npm install && npm start   (PORT env var optional, default 3000)
 * Emulator note: Android reaches this host via http://10.0.2.2:3000/
 */
import express from 'express';
import fs from 'fs';

import {
  CATEGORIES, LEAGUES, SLUGS, leagueBySlug, leagueOf, seasonWindow,
  CLUB_EXTRA_COMPETITIONS,
} from './src/leagues.js';
import {
  espn, siteBase, standingsUrl, ymd, addDays, intScore, monthChunks,
  normEvent, scoreboardDay, scoreboardMonth, mergeMatches, hasAnyLive,
  reconstructMatchweeks, teamSchedule, normStandings, recentResults, matchSummary,
  tsdbList, tsdbWindowWithFallback, tsdbStandings, tsdbBadgeUrl, TSDB_TEAM_ID_FLOOR,
} from './src/espnClient.js';
import {
  CACHE_DIR, LOGO_DIR, withCache, peek, store, fullScheduleNeedsRevalidate,
} from './src/cacheManager.js';
import {
  tagRivalMatches, projectedStandings, decorateRows, momentumFor, computeRivals,
} from './src/analytics.js';

const PORT = process.env.PORT || 3000;

const app = express();
app.set('json spaces', 0);
app.use((req, res, next) => { res.set('Cache-Control', 'no-store'); next(); });

// ------------------------------ fetch builders ------------------------------

/** Today's WIB window for a league (UK dates D-1 + D merged). */
async function todayPayload(lg) {
  const now = new Date();
  const d0 = ymd(addDays(now, -1));
  const d1 = ymd(now);
  if (lg === 'idn.1') return tsdbWindowWithFallback([d0, d1]);
  const matches = mergeMatches(await Promise.all([scoreboardDay(lg, d0), scoreboardDay(lg, d1)]));
  return { cachedAt: new Date().toISOString(), hasLive: hasAnyLive(matches), matches };
}

/** Full-season fixture list for a league: monthly scoreboard chunks merged. */
async function fullSchedulePayload(lg, season) {
  const league = leagueBySlug(lg);
  const { start, end } = seasonWindow(lg, new Date(Date.parse(
    `${String(season).slice(0, 4)}-08-01T00:00:00Z`)));
  const lists = await Promise.all(monthChunks(start, end).map((m) => scoreboardMonth(lg, m)));
  const matches = mergeMatches(lists);
  if (!league || league.type === 'league') reconstructMatchweeks(matches);
  return { cachedAt: new Date().toISOString(), league: lg, season, hasLive: hasAnyLive(matches), matches };
}

/** Group a flat season match list into rounds, chronologically ordered. */
function groupRounds(matches) {
  const byRound = new Map();
  for (const m of matches) {
    const label = m.round || 'Other';
    if (!byRound.has(label)) byRound.set(label, []);
    byRound.get(label).push(m);
  }
  return [...byRound.entries()]
    .map(([label, ms]) => ({
      label,
      firstKickoff: ms.map((m) => m.kickoffUtc).sort()[0],
      matches: ms.sort((a, b) => a.kickoffUtc.localeCompare(b.kickoffUtc)),
    }))
    .sort((a, b) => a.firstKickoff.localeCompare(b.firstKickoff));
}

/** Standings payload with groups + form + momentum decoration. */
async function standingsPayload(lg) {
  if (lg === 'idn.1') {
    const base = await tsdbStandings();
    return { ...base, decorated: decorateRows(base.rows, new Map()) };
  }
  const data = await espn(standingsUrl(lg));
  const { rows, groups } = normStandings(data, lg);
  const results = await recentResults(lg);
  const decorated = decorateRows(rows, results);
  return {
    cachedAt: new Date().toISOString(),
    league: lg,
    rows: decorated,
    groups: groups.map((g) => ({ name: g.name, rows: decorateRows(g.rows, results) })),
  };
}

/** Club's season across its league + continental/domestic cups. */
async function teamFullPayload(lg, teamId) {
  const competitions = [lg, ...CLUB_EXTRA_COMPETITIONS.filter((c) => c !== lg)];
  const settled = await Promise.allSettled(competitions.map((c) => teamSchedule(c, teamId)));
  const matches = mergeMatches(settled
    .filter((r) => r.status === 'fulfilled')
    .map((r) => r.value));
  return { cachedAt: new Date().toISOString(), teamId, hasLive: hasAnyLive(matches), matches };
}

/** League catalog with crest URLs + season year (probed, 24 h cached). */
async function leaguesCatalogPayload() {
  const probes = await Promise.allSettled(LEAGUES.map(async (l) => {
    const data = await espn(`${siteBase(l.slug)}/scoreboard?limit=1`);
    const meta = (data.leagues && data.leagues[0]) || {};
    return {
      slug: l.slug,
      seasonYear: (meta.season && meta.season.year) || null,
      crestUrl: (Array.isArray(meta.logos) && meta.logos[0] && meta.logos[0].href) || null,
    };
  }));
  const bySlug = new Map();
  probes.forEach((p, i) => {
    bySlug.set(LEAGUES[i].slug, p.status === 'fulfilled' ? p.value : { slug: LEAGUES[i].slug, seasonYear: null, crestUrl: null });
  });
  const withMeta = (l) => ({
    slug: l.slug,
    name: l.name,
    shortName: l.short,
    type: l.type,
    totalRounds: l.totalRounds ?? null,
    seasonYear: bySlug.get(l.slug).seasonYear,
    crestUrl: bySlug.get(l.slug).crestUrl,
  });
  return {
    cachedAt: new Date().toISOString(),
    categories: CATEGORIES.map((c) => ({
      id: c.id,
      label: c.label,
      leagues: LEAGUES.filter((l) => l.category === c.id).map(withMeta),
    })),
  };
}

// --------------------------- legacy routes (v1) -----------------------------

function registerLegacyRoutes(base) {
  app.get(`${base}/today`, async (req, res) => {
    const lg = leagueOf(req);
    await withCache(`today-${lg}`, res, () => todayPayload(lg), req.query.fresh === '1');
  });

  app.get(`${base}/upcoming`, async (req, res) => {
    const lg = leagueOf(req);
    await withCache(`upcoming-${lg}`, res, async () => {
      const now = new Date();
      const days = [];
      for (let i = 0; i <= 8; i++) days.push(ymd(addDays(now, i)));
      if (lg === 'idn.1') return tsdbWindowWithFallback(days);
      const matches = mergeMatches(await Promise.all(days.map((d) => scoreboardDay(lg, d))));
      return { cachedAt: new Date().toISOString(), hasLive: hasAnyLive(matches), matches };
    }, req.query.fresh === '1');
  });

  app.get(`${base}/team/:teamId`, async (req, res) => {
    const lg = leagueOf(req);
    const teamId = String(req.params.teamId).replace(/\D/g, '');
    await withCache(`team-${lg}-${teamId}`, res, async () => {
      const matches = await teamSchedule(lg, teamId);
      return { cachedAt: new Date().toISOString(), hasLive: hasAnyLive(matches), matches };
    }, req.query.fresh === '1');
  });

  app.get(`${base}/standings`, async (req, res) => {
    const lg = leagueOf(req);
    await withCache(`standings-${lg}`, res, () => standingsPayload(lg), req.query.fresh === '1');
  });
}

['/api/epl', '/api/football'].forEach(registerLegacyRoutes);

// ------------------------------- v2 routes ----------------------------------

/** v2 routes carry the league in the path (?league= is the legacy query form). */
function leagueOfPath(req) {
  const lg = String(req.params.league || '');
  return SLUGS.includes(lg) ? lg : 'eng.1';
}

app.get('/health', (req, res) =>
  res.json({ ok: true, leagues: SLUGS, uptime: process.uptime() }));
app.get('/api/football/health', (req, res) =>
  res.json({ ok: true, leagues: SLUGS, uptime: process.uptime() }));

/** Supported leagues catalog grouped by category, with season + crest. */
app.get('/api/leagues', async (req, res) => {
  await withCache('leagues-catalog', res, leaguesCatalogPayload, req.query.fresh === '1');
});

/** Rival Radar + live projected rank for the favorite club of a league. */
app.get('/api/:league/analytics/rivals', async (req, res) => {
  const lg = leagueOfPath(req);
  const favoriteTeamId = String(req.query.favorite || '').replace(/\D/g, '');
  const favoriteName = String(req.query.favoriteName || 'your club');
  const cached = peek(`standings-${lg}`);
  const rows = (cached && cached.payload && cached.payload.rows) || [];
  if (!rows.length || !favoriteTeamId) {
    res.json({ cachedAt: new Date().toISOString(), league: lg, rivals: [], projected: null, matches: [] });
    return;
  }
  // Fresh-ish matches: reuse the today cache when present.
  const todayCache = peek(`today-${lg}`);
  const matches = (todayCache && todayCache.payload && todayCache.payload.matches) || [];
  const live = matches.filter((m) => m.state === 'in');
  res.json({
    cachedAt: new Date().toISOString(),
    league: lg,
    rivals: [...computeRivals(rows, favoriteTeamId)].map(([, v]) => ({
      teamId: v.team.id,
      name: v.team.name,
      deltaPts: v.deltaPts,
      deltaPos: v.deltaPos,
    })),
    projected: projectedStandings(rows, live, favoriteTeamId),
    matches: tagRivalMatches(matches, rows, favoriteTeamId, favoriteName)
      .filter((m) => m.isRivalMatch || m.isFavoriteMatch),
  });
});

/** Today's matches across selected leagues, in parallel, WIB-boundary safe. */
app.get('/api/multi/today', async (req, res) => {
  const requested = String(req.query.leagues || 'eng.1')
    .split(',').map((s) => s.trim()).filter((s) => SLUGS.includes(s));
  const selected = [...new Set(requested.length > 0 ? requested : ['eng.1'])];
  const settled = await Promise.allSettled(
    selected.map((lg) => withCacheValue(`today-${lg}`, () => todayPayload(lg))),
  );
  const matches = [];
  const leagues = {};
  let hasLive = false;
  settled.forEach((r, i) => {
    const lg = selected[i];
    if (r.status !== 'fulfilled') { leagues[lg] = { ok: false }; return; }
    const payload = r.value;
    leagues[lg] = { ok: true, count: payload.matches.length, hasLive: payload.hasLive };
    hasLive = hasLive || payload.hasLive;
    matches.push(...payload.matches);
  });
  matches.sort((a, b) => a.kickoffUtc.localeCompare(b.kickoffUtc));
  res.json({
    cachedAt: new Date().toISOString(),
    leagues: selected,
    leagueInfo: leagues,
    hasLive,
    matches,
  });
});

/** In-process cache wrapper mirroring withCache but returning the payload. */
async function withCacheValue(key, fetcher) {
  const cached = peek(key);
  if (cached && Date.now() - cached.at < 60 * 1000) return cached.payload; // hot cache fast path
  try {
    const payload = await fetcher();
    store(key, payload);
    return payload;
  } catch (err) {
    if (cached) return cached.payload;
    throw err;
  }
}

/** Full season schedule grouped by Matchweek/Round (12 h cache). */
app.get('/api/:league/schedule/full', async (req, res) => {
  const lg = leagueOfPath(req);
  const { seasonYear } = seasonWindow(lg);
  const season = String(req.query.season || seasonYear);
  const key = `full-schedule-${lg}-${season}`;
  await withCache(key, res, async () => {
    const payload = await fullSchedulePayload(lg, season);
    return { ...payload, rounds: groupRounds(payload.matches) };
  }, req.query.fresh === '1');
  // Background revalidation of the active matchweek window (fire-and-forget).
  if (fullScheduleNeedsRevalidate(key)) {
    fullSchedulePayload(lg, season)
      .then((payload) => store(key, { ...payload, rounds: groupRounds(payload.matches) }))
      .catch(() => {});
  }
});

/** League standings — single table or multi-group, with form + momentum. */
app.get('/api/:league/standings', async (req, res) => {
  const lg = leagueOfPath(req);
  await withCache(`standings-${lg}`, res, () => standingsPayload(lg), req.query.fresh === '1');
});

/** A club's complete season across league + cups/continental competitions. */
app.get('/api/:league/team/:teamId/full', async (req, res) => {
  const lg = leagueOfPath(req);
  const teamId = String(req.params.teamId).replace(/\D/g, '');
  await withCache(`teamfull-${lg}-${teamId}`, res, () => teamFullPayload(lg, teamId), req.query.fresh === '1');
});

/** Compact match summary: key events + last-5 H2H (45 s live TTL). */
app.get('/api/:league/match/:eventId/summary', async (req, res) => {
  const lg = leagueOfPath(req);
  const eventId = String(req.params.eventId).replace(/\D/g, '');
  if (!eventId) return res.status(400).json({ error: 'numeric eventId required' });
  await withCache(`summary-${lg}-${eventId}`, res, () => matchSummary(lg, eventId), req.query.fresh === '1');
});

/** Club crest PNG (ESPN CDN / TSDB), cached on disk. */
app.get(['/api/epl/logo/:teamId', '/api/football/logo/:teamId'], async (req, res) => {
  const id = String(req.params.teamId).replace(/\D/g, '');
  if (!id) return res.status(400).json({ error: 'numeric teamId required' });
  const file = `${LOGO_DIR}/${id}.png`;
  res.set('Cache-Control', 'public, max-age=604800, immutable');
  if (fs.existsSync(file) && fs.statSync(file).size > 0) {
    res.type('image/png').send(fs.readFileSync(file));
    return;
  }
  try {
    let buf;
    if (+id >= TSDB_TEAM_ID_FLOOR) {
      const url = await tsdbBadgeUrl(id);
      const upstream = await fetch(url, { headers: { 'User-Agent': 'nextlaga-proxy/2.0' } });
      if (!upstream.ok) throw new Error(`HTTP ${upstream.status}`);
      buf = Buffer.from(await upstream.arrayBuffer());
      if (buf.length < 500) throw new Error('badge too small');
      const tmp = `${file}.tmp`;
      fs.writeFileSync(tmp, buf);
      fs.renameSync(tmp, file);
      res.type(buf.subarray(1, 4).toString() === 'PNG' ? 'image/png' : 'image/jpeg').send(buf);
      return;
    }
    const upstream = await fetch(`https://a.espncdn.com/i/teamlogos/soccer/500/${id}.png`, {
      headers: { 'User-Agent': 'nextlaga-proxy/2.0' },
    });
    if (!upstream.ok) throw new Error(`HTTP ${upstream.status}`);
    buf = Buffer.from(await upstream.arrayBuffer());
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
  console.log(`NextLaga caching proxy (v2) listening on http://localhost:${PORT}`);
  console.log(`Leagues (${SLUGS.length}): ${SLUGS.join(', ')}`);
  console.log(`Android emulator base URL: http://10.0.2.2:${PORT}/`);
});
