package com.example.eplmatchcenter.domain.usecase

import com.example.eplmatchcenter.data.local.CachedMatches
import com.example.eplmatchcenter.data.preferences.SettingsRepository
import com.example.eplmatchcenter.data.repository.MatchCenterRepository
import com.example.eplmatchcenter.data.repository.RefreshOutcome
import com.example.eplmatchcenter.domain.model.FavoriteClubSnapshot
import com.example.eplmatchcenter.domain.model.FixturesSnapshot
import com.example.eplmatchcenter.domain.model.Leagues
import com.example.eplmatchcenter.domain.model.Match
import com.example.eplmatchcenter.domain.model.MatchStatus
import com.example.eplmatchcenter.domain.model.StandingsSnapshot
import com.example.eplmatchcenter.domain.model.Team
import com.example.eplmatchcenter.domain.model.toDomain
import com.example.eplmatchcenter.domain.time.WibClock
import kotlinx.coroutines.flow.first
import java.time.Instant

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
    val matchday = (favorite.played + 1).coerceIn(1, league.totalRounds)
    return "Matchday $matchday of ${league.totalRounds}"
}

/**
 * Today's football fixtures for the favorite club's league, selected by the
 * WIB calendar date of each kickoff.
 */
class GetTodayFixturesUseCase(
    private val repository: MatchCenterRepository,
    private val settings: SettingsRepository,
) {
    suspend operator fun invoke(): FixturesSnapshot {
        val leagueId = settings.favoriteTeamLeagueId.first()
        val cached = repository.cachedTodayWindow(leagueId)
        val wibToday = WibClock.wibToday()
        val matches = cached?.matches.orEmpty()
            .mapNotNull { it.toDomain() }
            .filter { it.kickoffUtc != null && WibClock.wibDate(it.kickoffUtc!!) == wibToday }
            .sortedWith(compareBy({ it.kickoffUtc }, { it.gameId }))
        return FixturesSnapshot(
            matches = matches,
            fetchedAtMillis = cached?.fetchedAtMillis,
            liveScoresUnavailable = liveScoresUnavailable(matches),
            matchdayLabel = matchdayLabel(repository, settings),
        )
    }
}

/**
 * Favorite club fixtures: the next match (including live and rescheduled
 * ones), upcoming fixtures and recent results.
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

        // Union with today's fast-refreshing window so a match that is in play
        // RIGHT NOW shows as "Next" even when the season schedule cache
        // predates kick-off (the season endpoint refreshes much less often).
        val todayMatches = repository.cachedTodayWindow(leagueId)?.matches.orEmpty()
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
 * League standings with the favorite club's position and the four clubs
 * around it (two above, two below, clamped at the table edges).
 */
class GetStandingsUseCase(
    private val repository: MatchCenterRepository,
    private val settings: SettingsRepository,
) {
    suspend operator fun invoke(): StandingsSnapshot {
        val teamId = settings.favoriteTeamId.first()
        val leagueId = settings.favoriteTeamLeagueId.first()
        val cached = repository.cachedStandings(leagueId)
        val table = cached?.rows.orEmpty()
            .mapNotNull { it.toDomain() }
            .filter { it.rank > 0 }
            .distinctBy { it.team.id }
            .sortedBy { it.rank }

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
            fullTable = table,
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
