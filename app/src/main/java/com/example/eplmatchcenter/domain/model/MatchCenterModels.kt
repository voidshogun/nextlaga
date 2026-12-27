package com.example.eplmatchcenter.domain.model

import java.time.Instant

/**
 * Match statuses supported by the app, mapped from the API's actual response
 * values (see [Mappers]): scheduled, in_progress, final, postponed, canceled,
 * suspended, delayed. Half Time is derived from status_detail = "halftime".
 */
enum class MatchStatus {
    SCHEDULED,
    LIVE,
    HALF_TIME,
    FINISHED,
    POSTPONED,
    CANCELLED,
    SUSPENDED,
    DELAYED,
    UNKNOWN,
}

data class Team(
    val id: String,
    val name: String,
    val abbreviation: String,
)

data class Match(
    val gameId: String,
    val homeTeam: Team,
    val awayTeam: Team,
    val homeScore: Int?,
    val awayScore: Int?,
    val status: MatchStatus,
    /** "halftime" | "extra_time_break" | "penalties" while live (premium). */
    val statusDetail: String?,
    /** Match minute while live, e.g. "67'" (premium). */
    val clock: String?,
    /** Actual kickoff instant in UTC; null when the API omits it. */
    val kickoffUtc: Instant?,
    val leagueRound: String?,
    val venueName: String?,
    val venueCity: String?,
    /** Original scheduled date when the match was moved. */
    val originalDate: String?,
    val decidedIn: String?,
    val winnerTeamId: String?,
) {
    val isLive: Boolean
        get() = status == MatchStatus.LIVE || status == MatchStatus.HALF_TIME

    val isFinished: Boolean
        get() = status == MatchStatus.FINISHED

    val hasScore: Boolean
        get() = homeScore != null && awayScore != null

    fun involves(teamId: String): Boolean =
        homeTeam.id == teamId || awayTeam.id == teamId

    fun opponentOf(teamId: String): Team =
        if (homeTeam.id == teamId) awayTeam else homeTeam

    fun isHome(teamId: String): Boolean = homeTeam.id == teamId
}

data class StandingsEntry(
    val rank: Int,
    val team: Team,
    val played: Int,
    val won: Int,
    val drawn: Int,
    val lost: Int,
    val points: Int,
    val goalsFor: Int,
    val goalsAgainst: Int,
    val goalDifference: Int,
    val pointsDeducted: Int,
    val qualification: String?,
)

/** A collection of matches as returned from cache, with freshness metadata. */
data class FixturesSnapshot(
    val matches: List<Match>,
    val fetchedAtMillis: Long?,
    /** True when a live match's score is hidden (free API plan). */
    val liveScoresUnavailable: Boolean,
    /** "Matchday X of N" for the favorite club's league, or null. */
    val matchdayLabel: String? = null,
) {
    val isEmpty: Boolean get() = matches.isEmpty()
}

data class FavoriteClubSnapshot(
    val teamId: String,
    val teamName: String,
    val nextMatch: Match?,
    val upcoming: List<Match>,
    val recent: List<Match>,
    val fetchedAtMillis: Long?,
    val liveScoresUnavailable: Boolean,
    /** "Matchday X of N" for the favorite club's league, or null. */
    val matchdayLabel: String? = null,
)

data class StandingsSnapshot(
    val fullTable: List<StandingsEntry>,
    /** The favorite club's row, or null when not present in the table. */
    val favoriteEntry: StandingsEntry?,
    /** Favorite club plus the two clubs above and two below (clamped at edges). */
    val contextRows: List<StandingsEntry>,
    val fetchedAtMillis: Long?,
)
