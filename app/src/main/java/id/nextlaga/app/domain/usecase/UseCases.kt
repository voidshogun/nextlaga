package id.nextlaga.app.domain.usecase

import id.nextlaga.app.data.local.CachedMatches
import id.nextlaga.app.data.local.CachedStandings
import id.nextlaga.app.data.preferences.SettingsRepository
import id.nextlaga.app.data.repository.MatchCenterRepository
import id.nextlaga.app.data.repository.RefreshOutcome
import id.nextlaga.app.domain.model.FavoriteClubSnapshot
import id.nextlaga.app.domain.model.FixturesSnapshot
import id.nextlaga.app.domain.model.FullSeasonSnapshot
import id.nextlaga.app.domain.model.Leagues
import id.nextlaga.app.domain.model.Match
import id.nextlaga.app.domain.model.MatchStatus
import id.nextlaga.app.domain.model.RivalTag
import id.nextlaga.app.domain.model.StandingsEntry
import id.nextlaga.app.domain.model.StandingsSnapshot
import id.nextlaga.app.domain.model.Team
import id.nextlaga.app.domain.model.toDomain
import id.nextlaga.app.domain.time.WibClock
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalTime

private fun liveScoresUnavailable(matches: List<Match>): Boolean =
    matches.any { it.status == MatchStatus.LIVE && !it.hasScore }

/**
 * "Matchday X of N" computed from the favorite club's gamesPlayed in the
 * standings (ESPN does not expose round numbers): the current or next round
 * is played + 1, clamped to the league's season length. Null while the
 * standings or the favorite's row are missing.
 */
private suspend fun matchdayLabel(
    repository: MatchCenterRepository,
    settings: SettingsRepository,
): String? {
    val leagueId = settings.favoriteTeamLeagueId.first()
    val league = Leagues.byId(leagueId)
    val teamId = settings.favoriteTeamId.first()
    val favorite = repository.cachedStandings(leagueId)?.rows.orEmpty()
        .mapNotNull { it.toDomain() }
        .firstOrNull { it.team.id == teamId }
        ?: return null
    val matchday = (favorite.played + 1).coerceIn(1, league.totalRounds ?: 38)
    return "Matchday $matchday of ${league.totalRounds ?: 38}"
}

/**
 * Today's football fixtures across the followed leagues (plus the favorite
 * club's league), selected by the WIB calendar date of each kickoff.
 */
class GetTodayFixturesUseCase(
    private val repository: MatchCenterRepository,
    private val settings: SettingsRepository,
) {
    suspend operator fun invoke(): FixturesSnapshot {
        val followed = settings.followedLeagueIds.first() + settings.favoriteTeamLeagueId.first()
        val multi = repository.cachedMultiToday()
        val matches = multi?.matches.orEmpty()
            .mapNotNull { it.toDomain() }
            // Legacy single-league caches carry no league tag — keep them.
            .filter { it.leagueSlug == null || it.leagueSlug in followed }
            .filter { it.kickoffUtc != null && WibClock.wibDate(it.kickoffUtc!!) == WibClock.wibToday() }
            .sortedWith(compareBy({ it.kickoffUtc }, { it.gameId }))
        return FixturesSnapshot(
            matches = matches,
            fetchedAtMillis = multi?.fetchedAtMillis,
            liveScoresUnavailable = liveScoresUnavailable(matches),
            matchdayLabel = matchdayLabel(repository, settings),
        )
    }
}

/**
 * Upcoming fixtures over the next 7 days across the followed leagues.
 */
class GetUpcomingFixturesUseCase(
    private val repository: MatchCenterRepository,
    private val settings: SettingsRepository,
) {
    suspend operator fun invoke(): FixturesSnapshot {
        val followed = settings.followedLeagueIds.first() + settings.favoriteTeamLeagueId.first()
        val all = mutableListOf<Match>()

        // From the combined multi cache: everything after now within 7 days.
        val now = WibClock.now()
        val horizon = now.plus(java.time.Duration.ofDays(7))
        repository.cachedMultiToday()?.matches.orEmpty()
            .mapNotNull { it.toDomain() }
            .filter { it.leagueSlug == null || it.leagueSlug in followed }
            .filter { it.kickoffUtc != null && it.kickoffUtc!! > now && it.kickoffUtc!! <= horizon }
            .let { all += it }

        // Merge each followed league's per-league today cache (fresh window).
        for (leagueId in followed.sorted()) {
            repository.cachedTodayWindow(leagueId)?.matches.orEmpty()
                .mapNotNull { it.toDomain() }
                .filter { it.kickoffUtc != null && it.kickoffUtc!! > now && it.kickoffUtc!! <= horizon }
                .let { all += it }
        }

        // The real 7-day window lives in the full-season schedules (today
        // caches only cover today). Cache-first per league; a missing cache
        // is fetched on demand (12 h TTL, parallel across leagues).
        val fullSnapshots = coroutineScope {
            followed.sorted().map { leagueId ->
                async {
                    runCatching {
                        repository.cachedFullSchedule(leagueId)?.envelope?.toDomain(leagueId)
                            ?: repository.fullSeason(leagueId)?.first?.envelope?.toDomain(leagueId)
                    }.getOrNull()
                }
            }.awaitAll()
        }
        fullSnapshots.forEach { snap ->
            snap?.rounds.orEmpty().forEach { round ->
                all += round.matches.filter {
                    it.kickoffUtc != null && it.kickoffUtc!! > now && it.kickoffUtc!! <= horizon
                }
            }
        }

        val matches = all.distinctBy { it.gameId }
            .sortedWith(compareBy({ it.kickoffUtc }, { it.gameId }))
        return FixturesSnapshot(
            matches = matches,
            fetchedAtMillis = repository.cachedMultiToday()?.fetchedAtMillis,
            liveScoresUnavailable = liveScoresUnavailable(matches),
            matchdayLabel = matchdayLabel(repository, settings),
        )
    }
}

/**
 * Full season schedule for a league, grouped by Matchweek/Round, fetched on
 * demand (12 h TTL upstream) with the current round auto-detected.
 */
class GetFullSeasonUseCase(
    private val repository: MatchCenterRepository,
    private val settings: SettingsRepository,
) {
    /** Returns the snapshot plus the 1-based index of the round in progress. */
    suspend operator fun invoke(leagueId: String, force: Boolean = false): Pair<FullSeasonSnapshot, Int> {
        val result = repository.fullSeason(leagueId, force)
        val snapshot = result?.first?.envelope?.toDomain(leagueId)
            ?: FullSeasonSnapshot(leagueId, "", emptyList(), null, isStale = true)

        // Current round = the last round containing a match that has kicked
        // off (or the first fully-upcoming round when the season is ahead).
        val now = WibClock.now()
        var current = snapshot.rounds.indexOfLast { round ->
            round.matches.any { it.kickoffUtc != null && !it.kickoffUtc!!.isAfter(now) }
        }
        if (current < 0 && snapshot.rounds.isNotEmpty()) current = 0

        return Pair(snapshot, current)
    }

    suspend fun currentMatchdayLabel(leagueId: String): String? = matchdayLabel(repository, settings)
}

/**
 * Favorite club fixtures: the next match (including live and rescheduled
 * ones), upcoming fixtures and recent results — from the club's own season
 * schedule plus its matches in the combined today window.
 */
class GetFavoriteClubFixturesUseCase(
    private val repository: MatchCenterRepository,
    private val settings: SettingsRepository,
) {
    suspend operator fun invoke(): FavoriteClubSnapshot {
        val teamId = settings.favoriteTeamId.first()
        val teamName = settings.favoriteTeamName.first()
        val leagueId = settings.favoriteTeamLeagueId.first()
        val cached = repository.cachedFavoriteMatches()

        // Invalidate the cache if it belongs to a previously selected club.
        val ownCache: CachedMatches? = cached?.takeIf { it.teamId == teamId || it.teamId == null }

        val season = ownCache?.matches.orEmpty()
            .mapNotNull { it.toDomain() }
            .filter { it.involves(teamId) }

        // Union with the combined today window so a match that is in play
        // RIGHT NOW shows as "Next" even when the season schedule cache
        // predates kick-off (the season endpoint refreshes much less often).
        val todayMatches = repository.cachedMultiToday()?.matches.orEmpty()
            .mapNotNull { it.toDomain() }
            .filter { it.involves(teamId) }

        val all = (season + todayMatches).distinctBy { it.gameId }

        val now = WibClock.now()
        val unfinished = all
            .filter { !it.isFinished && it.status != MatchStatus.CANCELLED }
            .filter { it.kickoffUtc != null }
            .sortedBy { it.kickoffUtc }

        val next = unfinished.firstOrNull()
        val upcoming = unfinished.filter { it !== next }.take(5)
        val recent = all
            .filter { it.isFinished }
            .sortedByDescending { it.kickoffUtc ?: Instant.EPOCH }
            .take(5)

        return FavoriteClubSnapshot(
            teamId = teamId,
            teamName = teamName,
            nextMatch = next,
            upcoming = upcoming,
            recent = recent,
            fetchedAtMillis = ownCache?.fetchedAtMillis,
            liveScoresUnavailable = liveScoresUnavailable(all),
            matchdayLabel = matchdayLabel(repository, settings),
        )
    }
}

/**
 * League standings with groups, the favorite club's position and the four
 * clubs around it (two above, two below, clamped at the table edges).
 * Works for any league in the registry (league switcher).
 */
class GetStandingsUseCase(
    private val repository: MatchCenterRepository,
    private val settings: SettingsRepository,
) {
    suspend operator fun invoke(leagueId: String? = null): StandingsSnapshot {
        val teamId = settings.favoriteTeamId.first()
        val league = Leagues.byId(leagueId ?: settings.favoriteTeamLeagueId.first())
        val cached: CachedStandings? = repository.cachedStandings(league.id)
        val table = cached?.rows.orEmpty()
            .mapNotNull { it.toDomain() }
            .filter { it.rank > 0 }
            .distinctBy { it.team.id }
            .sortedBy { it.rank }

        val groups = cached?.groups.orEmpty().mapNotNull { g ->
            val entries = g.rows.mapNotNull { it.toDomain() }
            if (entries.isEmpty()) null else id.nextlaga.app.domain.model.StandingsGroup(g.name ?: "Overall", entries)
        }

        val favoriteIndex = table.indexOfFirst { it.team.id == teamId }
        val favorite = table.getOrNull(favoriteIndex)
        val contextRows = if (favoriteIndex >= 0) {
            val from = (favoriteIndex - 2).coerceAtLeast(0)
            val to = (favoriteIndex + 2).coerceAtMost(table.size - 1)
            table.subList(from, to + 1)
        } else {
            emptyList()
        }

        return StandingsSnapshot(
            leagueId = league.id,
            fullTable = table,
            groups = groups,
            favoriteEntry = favorite,
            contextRows = contextRows,
            fetchedAtMillis = cached?.fetchedAtMillis,
        )
    }
}

/** Full data refresh; [force] bypasses cache freshness TTLs. */
class RefreshDataUseCase(private val repository: MatchCenterRepository) {
    suspend operator fun invoke(force: Boolean): RefreshOutcome = repository.refresh(force)
}

/**
 * Football clubs of [leagueId] for the favorite-club picker, derived from the
 * cached standings rows — they contain all clubs with verified ESPN team ids.
 * No club ids are ever invented; the caller falls back to a live standings
 * fetch (repository.clubsForLeague) when the cache is empty.
 */
class GetEplClubsUseCase(
    private val repository: MatchCenterRepository,
    private val settings: SettingsRepository,
) {
    suspend operator fun invoke(leagueId: String): List<Team> {
        val standings = repository.cachedStandings(leagueId)
        return standings?.rows.orEmpty()
            .mapNotNull { row -> row.team?.let { dto ->
                dto.id?.let { id ->
                    Team(id, dto.name ?: dto.shortName ?: id, dto.shortName ?: "")
                }
            } }
            .distinctBy { it.id }
            .sortedBy { it.name }
    }

    suspend fun favoriteTeamId(): String = settings.favoriteTeamId.first()
}

/**
 * Rival Radar: computes the favorite's table rivals (±3 points / ±2
 * positions), tags today's matches with rival badges and, when a rival or
 * favorite match is live, projects the favorite's provisional rank.
 */
class GetRivalRadarUseCase(
    private val repository: MatchCenterRepository,
    private val settings: SettingsRepository,
) {
    suspend operator fun invoke(matches: List<Match>): Map<String, RivalTag> {
        val teamId = settings.favoriteTeamId.first()
        val leagueId = settings.favoriteTeamLeagueId.first()
        val rows = repository.cachedStandings(leagueId)?.rows.orEmpty()
            .mapNotNull { it.toDomain() }
        val favorite = rows.firstOrNull { it.team.id == teamId } ?: return emptyMap()

        // Rivals: within ±3 points or ±2 positions of the favorite.
        val rivals = rows.filter { row ->
            row.team.id != teamId &&
                (kotlin.math.abs(row.points - favorite.points) <= 3 ||
                    kotlin.math.abs(row.rank - favorite.rank) <= 2)
        }
        if (rivals.isEmpty()) return emptyMap()

        // Live provisional rank: current score projected onto the table
        // (+3 winner / +1 each on a draw), re-sorted by points/GD/GF.
        val live = matches.filter { it.isLive && it.hasScore }
        val projected = projectRank(rows, live, teamId)

        val tags = mutableMapOf<String, RivalTag>()
        for (match in matches) {
            val rival = rivals.firstOrNull { match.involves(it.team.id) } ?: continue
            tags[match.gameId] = RivalTag(
                rivalTeamId = rival.team.id,
                rivalName = rival.team.name,
                deltaPoints = rival.points - favorite.points,
                projectedRank = projected?.first,
                rankDelta = projected?.second,
            )
        }
        if (projected != null) {
            // Also tag the favorite's own live match so the pill can show there.
            for (match in matches.filter { it.involves(teamId) }) {
                tags[match.gameId] = tags[match.gameId] ?: RivalTag(
                    rivalTeamId = match.opponentOf(teamId).id,
                    rivalName = match.opponentOf(teamId).name,
                    deltaPoints = 0,
                    projectedRank = projected.first,
                    rankDelta = projected.second,
                )
            }
        }
        return tags
    }

    /**
     * Projects the favorite's rank with live scores applied.
     * Returns (projectedRank, rankDelta) or null when nothing is live.
     */
    private fun projectRank(
        rows: List<StandingsEntry>,
        liveMatches: List<Match>,
        favoriteTeamId: String,
    ): Pair<Int, Int>? {
        if (liveMatches.isEmpty()) return null
        val favorite = rows.firstOrNull { it.team.id == favoriteTeamId } ?: return null
        val adjusted = rows.map { row ->
            val live = liveMatches.firstOrNull { it.involves(row.team.id) }
            if (live == null || !live.hasScore) row
            else {
                val isHome = live.isHome(row.team.id)
                val gf = (if (isHome) live.homeScore else live.awayScore) ?: 0
                val ga = (if (isHome) live.awayScore else live.homeScore) ?: 0
                val pts = if (gf > ga) 3 else if (gf == ga) 1 else 0
                row.copy(
                    points = row.points + pts,
                    played = row.played + 1,
                    goalsFor = row.goalsFor + gf,
                    goalsAgainst = row.goalsAgainst + ga,
                    goalDifference = row.goalDifference + (gf - ga),
                )
            }
        }.sortedWith(
            compareByDescending<StandingsEntry> { it.points }
                .thenByDescending { it.goalDifference }
                .thenByDescending { it.goalsFor }
                .thenBy { it.team.name },
        )
        val projectedRank = adjusted.indexOfFirst { it.team.id == favoriteTeamId } + 1
        if (projectedRank < 1) return null
        return Pair(projectedRank, projectedRank - favorite.rank)
    }
}

/**
 * Anti-Spoiler policy: a match is masked when the mode is on, the user has
 * not revealed it, the match is live or finished <12 h ago, and its kickoff
 * falls in the 00:00–06:30 WIB window (early-morning games recorded overnight).
 */
class SpoilerPolicy(private val settings: SettingsRepository) {

    suspend fun isMasked(match: Match, revealedEventIds: Set<String>, spoilerFreeMode: Boolean): Boolean {
        if (!spoilerFreeMode) return false
        if (match.gameId in revealedEventIds) return false
        val kickoff = match.kickoffUtc ?: return false
        val wibTime = LocalTime.ofInstant(kickoff, WibClock.ZONE)
        val inLateNightWindow = wibTime >= LocalTime.MIDNIGHT && wibTime <= LATE_NIGHT_END
        if (!inLateNightWindow) return false
        val now = WibClock.now()
        val withinTwelveHoursOfEnd = when {
            match.isLive -> true
            match.isFinished -> {
                // Finished matches: mask for 12 h after kickoff (approximating
                // the end; the exact FT instant is not in the payload).
                val hoursSince = java.time.Duration.between(kickoff, now).toHours()
                hoursSince in 0..12
            }
            else -> false
        }
        return withinTwelveHoursOfEnd
    }

    companion object {
        val LATE_NIGHT_END: LocalTime = LocalTime.of(6, 30)
    }
}
