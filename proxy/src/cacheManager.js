/**
 * NextLaga proxy — two-tier cache (in-memory + ./cache/*.json disk) with
 * stale-while-revalidate fallback. `withCache` is the single funnel every
 * route uses: fresh cache hit → upstream fetch (refreshing the cache) →
 * stale cache flagged `stale: true` so the app can render honestly offline.
 */
import fs from 'fs';
import path from 'path';
import { fileURLToPath } from 'url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
export const CACHE_DIR = path.join(__dirname, '..', '.cache');
if (!fs.existsSync(CACHE_DIR)) fs.mkdirSync(CACHE_DIR, { recursive: true });
export const LOGO_DIR = path.join(CACHE_DIR, 'logos');
if (!fs.existsSync(LOGO_DIR)) fs.mkdirSync(LOGO_DIR, { recursive: true });

// ------------------------------ TTL policy ---------------------------------
const TTL = {
  todayLiveMs: 30 * 1000,            // a match is in play right now
  todayIdleMs: 15 * 60 * 1000,       // idle day
  upcomingMs: 6 * 60 * 60 * 1000,    // next ~9 days
  teamMs: 12 * 60 * 60 * 1000,       // club season schedule, idle day
  teamLiveMs: 60 * 1000,             // club season schedule during its matchday
  standingsMs: 30 * 60 * 1000,       // league table (app passes ?fresh=1 to bypass)
  fullScheduleMs: 12 * 60 * 60 * 1000,  // full season fixture list
  fullScheduleRevalidateMs: 30 * 60 * 1000, // bg revalidation while its matchday is live
  teamFullMs: 6 * 60 * 60 * 1000,    // club's cross-competition schedule
  teamFullLiveMs: 60 * 1000,
  leaguesCatalogMs: 24 * 60 * 60 * 1000, // /api/leagues catalog + crest probes
  summaryLiveMs: 45 * 1000,          // match summary while in play
  summaryPreMs: 6 * 60 * 60 * 1000,  // upcoming match
  summaryPostMs: 24 * 60 * 60 * 1000, // finished match
};

function intScore(v) {
  if (typeof v === 'number') return v;
  if (typeof v === 'string') { const n = parseInt(v, 10); return Number.isNaN(n) ? null : n; }
  return null;
}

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

function summaryTtl(entry) {
  const state = entry && entry.payload && entry.payload.state;
  if (state === 'in') return TTL.summaryLiveMs;
  if (state === 'post') return TTL.summaryPostMs;
  return TTL.summaryPreMs;
}

function ttlForKey(key, entry) {
  if (key.startsWith('today-')) return entry && entry.hasLive ? TTL.todayLiveMs : TTL.todayIdleMs;
  if (key.startsWith('multi-today-')) return entry && entry.hasLive ? TTL.todayLiveMs : TTL.todayIdleMs;
  if (key.startsWith('upcoming-')) return TTL.upcomingMs;
  if (key.startsWith('team-') && !key.startsWith('teamfull-')) return insideMatchdayWindow(entry) ? TTL.teamLiveMs : TTL.teamMs;
  if (key.startsWith('teamfull-')) return insideMatchdayWindow(entry) ? TTL.teamFullLiveMs : TTL.teamFullMs;
  if (key.startsWith('standings-')) return TTL.standingsMs;
  if (key.startsWith('full-schedule-')) return TTL.fullScheduleMs;
  if (key.startsWith('leagues-catalog')) return TTL.leaguesCatalogMs;
  if (key.startsWith('summary-')) return summaryTtl(entry);
  return TTL.todayIdleMs;
}

// --------------------------- two-tier store --------------------------------
const memory = new Map(); // key -> { at, payload, hasLive?: boolean }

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

/** Cached entry (memory first, disk second) or null. */
export function peek(key) {
  return memory.get(key) || readDisk(key);
}

/** Store an entry in both tiers. */
export function store(key, payload) {
  const entry = { at: Date.now(), payload, hasLive: !!payload.hasLive };
  memory.set(key, entry);
  writeDisk(key, entry);
  return entry;
}

/**
 * Serve a route payload through the cache. `fresh` (?fresh=1) bypasses the
 * freshness read for manual refreshes while still refreshing the stored copy.
 */
export async function withCache(key, res, fetcher, fresh = false) {
  const now = Date.now();
  const cached = peek(key);
  if (!fresh && cached && now - cached.at < ttlForKey(key, cached)) {
    res.json({ ...cached.payload, source: 'cache' });
    return;
  }
  try {
    const payload = await fetcher();
    store(key, payload);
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

/**
 * True when a cached full-season schedule should be revalidated in the
 * background: its cache is older than 30 min AND one of its matches sits in
 * the live matchday window (so the active matchweek's states stay fresh
 * while the 12 h cache keeps serving fast responses).
 */
export function fullScheduleNeedsRevalidate(key) {
  const entry = peek(key);
  if (!entry) return false;
  const age = Date.now() - entry.at;
  if (age < TTL.fullScheduleRevalidateMs) return false;
  const matches = (entry.payload && entry.payload.matches) || [];
  const now = Date.now();
  return matches.some((m) => {
    const t = Date.parse(m.kickoffUtc);
    return !Number.isNaN(t) && t > now - 3.5 * 3600e3 && t < now + 6 * 3600e3;
  });
}

export { intScore };
