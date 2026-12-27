/**
 * NextLaga proxy — fan analytics: Rival Radar + Form & Momentum.
 *
 * Pure functions over the normalized standings rows and match lists produced
 * by src/espnClient.js. The Android app runs the identical math locally for
 * instant, offline-friendly pills; these endpoints exist so any client
 * (widget, web, scripts) gets the same insights without re-implementing it.
 */

/**
 * Table rivals of `favoriteTeamId`: every club within ±3 points or ±2 table
 * positions of the favorite. Returns Map<teamId, { deltaPts, deltaPos, team }>.
 */
export function computeRivals(rows, favoriteTeamId) {
  const fav = rows.find((r) => r.team.id === favoriteTeamId);
  if (!fav) return new Map();
  const rivals = new Map();
  for (const row of rows) {
    if (row.team.id === favoriteTeamId) continue;
    const deltaPts = row.points - fav.points;
    const deltaPos = row.rank - fav.rank;
    if (Math.abs(deltaPts) <= 3 || Math.abs(deltaPos) <= 2) {
      rivals.set(row.team.id, { deltaPts, deltaPos, team: row.team });
    }
  }
  return rivals;
}

/** Human impact note from the rival's point delta vs the favorite's name. */
export function rivalImpactNote(rival, favoriteName) {
  const d = rival.deltaPts;
  if (d === 0) return `Level on points with ${favoriteName}`;
  if (d < 0) return `${-d} pt${-d === 1 ? '' : 's'} behind ${favoriteName}`;
  return `${d} pt${d === 1 ? '' : 's'} above ${favoriteName}`;
}

/**
 * Tag fixtures involving a table rival with isRivalMatch + rivalImpactNote.
 * Matches involving the favorite itself are tagged isFavoriteMatch.
 */
export function tagRivalMatches(matches, rows, favoriteTeamId, favoriteName) {
  const rivals = computeRivals(rows, favoriteTeamId);
  return matches.map((m) => {
    const isFavorite = favoriteTeamId != null &&
      (m.home.id === favoriteTeamId || m.away.id === favoriteTeamId);
    const rival = rivals.get(m.home.id) || rivals.get(m.away.id) || null;
    if (!isFavorite && !rival) return m;
    return {
      ...m,
      isFavoriteMatch: isFavorite || undefined,
      isRivalMatch: rival ? true : undefined,
      rivalImpactNote: rival ? rivalImpactNote(rival, favoriteName) : undefined,
    };
  });
}

/**
 * Live provisional table: every in-play match's current score is projected
 * forward (+3 winner / +1 each on a draw), then the table is re-sorted
 * (points, GD, GF). Returns the favorite's current + projected rank and the
 * delta, e.g. { currentRank: 4, projectedRank: 5, rankDelta: 1 }.
 */
export function projectedStandings(rows, liveMatches, favoriteTeamId) {
  const fav = rows.find((r) => r.team.id === favoriteTeamId);
  if (!fav) return null;
  const live = new Map(liveMatches.filter((m) => m.home.score != null && m.away.score != null)
    .flatMap((m) => [[m.home.id, m], [m.away.id, m]]));

  const adjusted = rows.map((row) => {
    const m = live.get(row.team.id);
    if (!m) return { ...row };
    const isHome = m.home.id === row.team.id;
    const gf = (isHome ? m.home.score : m.away.score) ?? 0;
    const ga = (isHome ? m.away.score : m.home.score) ?? 0;
    const pts = gf > ga ? 3 : gf === ga ? 1 : 0;
    return {
      ...row,
      points: row.points + pts,
      played: row.played + 1,
      goalsFor: row.goalsFor + gf,
      goalsAgainst: row.goalsAgainst + ga,
      goalDifference: row.goalDifference + (gf - ga),
    };
  });

  adjusted.sort((a, b) =>
    b.points - a.points ||
    b.goalDifference - a.goalDifference ||
    b.goalsFor - a.goalsFor ||
    a.team.name.localeCompare(b.team.name));

  const projectedRank = adjusted.findIndex((r) => r.team.id === favoriteTeamId) + 1;
  if (projectedRank < 1) return null;
  return {
    currentRank: fav.rank,
    projectedRank,
    rankDelta: projectedRank - fav.rank,
    table: adjusted.map((r, i) => ({ rank: i + 1, teamId: r.team.id })),
  };
}

/**
 * Form & Momentum badge from a team's recent results (newest LAST).
 * Priority: ON_FIRE > SOLID_WALL > SLUMP > UNBEATEN > plain form string.
 */
export function momentumFromResults(results, formString) {
  const last = (n) => (results || []).slice(-n);
  const wins4 = last(4);
  const clean3 = last(3);
  const lost3 = last(3);
  const five = last(5);
  if (wins4.length >= 4 && wins4.every((r) => r.res === 'W')) {
    return { code: 'ON_FIRE', label: `On Fire (${wins4.length}W)` };
  }
  if (clean3.length >= 3 && clean3.every((r) => r.ga === 0)) {
    return { code: 'SOLID_WALL', label: `Clean Sheet Streak (${clean3.length})` };
  }
  if (lost3.length >= 3 && lost3.every((r) => r.res === 'L')) {
    return { code: 'SLUMP', label: `Winless Run (${lost3.length}L)` };
  }
  if (five.length >= 5 && five.every((r) => r.res !== 'L')) {
    return { code: 'UNBEATEN', label: `Unbeaten (${five.length})` };
  }
  if (formString) return { code: 'FORM', label: formString };
  return { code: 'FORM', label: '—' };
}

/** Momentum from just the last-5 form string (no GA available → no SOLID_WALL). */
export function momentumFromForm(form) {
  if (!form) return { code: 'FORM', label: '—' };
  const f = String(form).toUpperCase().slice(-5);
  const last = (n) => f.slice(-n);
  if (f.length >= 4 && last(4) === 'WWWW') return { code: 'ON_FIRE', label: `On Fire (${f.replace(/W+$/, (m) => m.length)}W)` };
  if (f.length >= 3 && last(3) === 'LLL') return { code: 'SLUMP', label: `Winless Run (3L)` };
  if (f.length >= 5 && !f.includes('L')) return { code: 'UNBEATEN', label: `Unbeaten (${f.length})` };
  return { code: 'FORM', label: f.split('').join('-') };
}

/** Attach momentum + form to standings rows (uses recentResults output). */
export function decorateRows(rows, resultsByTeam) {
  return rows.map((row) => {
    const res = resultsByTeam.get(row.team.id);
    const form = res ? res.form : null;
    const momentum = res
      ? momentumFromResults(res.results, form)
      : momentumFromForm(form);
    return { ...row, form, momentum };
  });
}

/** Attach momentum to a single team (row-level helper for match feeds). */
export function momentumFor(teamId, resultsByTeam) {
  const res = resultsByTeam.get(teamId);
  if (res) return momentumFromResults(res.results, res.form);
  return null;
}
