/**
 * NextLaga proxy — league registry.
 *
 * Every league/cup the proxy can serve, grouped by category and tagged with
 * its competition type. `slug` is ESPN's league path segment; `totalRounds`
 * is the double round-robin length (null for cups, which use named rounds).
 */
export const CATEGORIES = [
  { id: 'top-europe', label: 'Top Europe' },
  { id: 'continental', label: 'Continental & International' },
  { id: 'domestic-cups', label: 'Domestic Cups' },
];

export const LEAGUES = [
  // --- Top Europe (domestic leagues) --------------------------------------
  { slug: 'eng.1', name: 'Premier League', short: 'EPL', category: 'top-europe', type: 'league', totalRounds: 38 },
  { slug: 'esp.1', name: 'Spanish LaLiga', short: 'LAL', category: 'top-europe', type: 'league', totalRounds: 38 },
  { slug: 'ita.1', name: 'Italian Serie A', short: 'SEA', category: 'top-europe', type: 'league', totalRounds: 38 },
  { slug: 'ger.1', name: 'German Bundesliga', short: 'BUN', category: 'top-europe', type: 'league', totalRounds: 34 },
  { slug: 'fra.1', name: 'French Ligue 1', short: 'FL1', category: 'top-europe', type: 'league', totalRounds: 34 },
  { slug: 'ned.1', name: 'Dutch Eredivisie', short: 'ERE', category: 'top-europe', type: 'league', totalRounds: 34 },
  { slug: 'por.1', name: 'Primeira Liga', short: 'POR', category: 'top-europe', type: 'league', totalRounds: 34 },

  // --- Continental & International ----------------------------------------
  { slug: 'uefa.champions', name: 'UEFA Champions League', short: 'UCL', category: 'continental', type: 'cup' },
  { slug: 'uefa.europa', name: 'UEFA Europa League', short: 'UEL', category: 'continental', type: 'cup' },
  { slug: 'uefa.europa.conf', name: 'UEFA Conference League', short: 'UECL', category: 'continental', type: 'cup' },
  {
    slug: 'fifa.world', name: 'FIFA World Cup', short: 'WC', category: 'continental', type: 'cup',
    // The World Cup is a standalone summer tournament outside the Euro season window.
    windowOverride: { start: '20260601', end: '20260731', seasonYear: 2026 },
  },

  // --- Domestic cups -------------------------------------------------------
  { slug: 'eng.fa', name: 'FA Cup', short: 'FAC', category: 'domestic-cups', type: 'cup' },
  { slug: 'eng.league_cup', name: 'Carabao Cup', short: 'EFL', category: 'domestic-cups', type: 'cup' },
  { slug: 'esp.copa_del_rey', name: 'Copa del Rey', short: 'CDR', category: 'domestic-cups', type: 'cup' },
];

export const SLUGS = LEAGUES.map((l) => l.slug);

/** Competitions whose combined feed is used for a club's "full schedule". */
export const CLUB_EXTRA_COMPETITIONS = [
  'uefa.champions', 'uefa.europa', 'uefa.europa.conf',
  'eng.fa', 'eng.league_cup', 'esp.copa_del_rey',
];

export function leagueBySlug(slug) {
  return LEAGUES.find((l) => l.slug === slug) || null;
}

/** Request ?league= slug, falling back to the Premier League when unknown. */
export function leagueOf(req) {
  const lg = String(req.query.league || 'eng.1');
  return SLUGS.includes(lg) ? lg : 'eng.1';
}

/**
 * The European season window a slug belongs to (Jul 1 → Jun 30), e.g.
 * 2026-12 → { seasonYear: 2026, start: '20260701', end: '20270630' }.
 * Leagues with a windowOverride (FIFA World Cup) return that instead.
 */
export function seasonWindow(slug, now = new Date()) {
  const league = leagueBySlug(slug);
  if (league && league.windowOverride) return league.windowOverride;
  const y = now.getUTCFullYear();
  const seasonYear = now.getUTCMonth() + 1 >= 7 ? y : y - 1;
  return {
    seasonYear,
    start: `${seasonYear}0701`,
    end: `${seasonYear + 1}0630`,
  };
}
