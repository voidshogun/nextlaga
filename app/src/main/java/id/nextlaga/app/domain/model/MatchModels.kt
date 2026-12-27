package id.nextlaga.app.domain.model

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
    /** Competition round: "Matchweek 18", "League Phase", "Second Round", … */
    val leagueRound: String?,
    val venueName: String?,
    val venueCity: String?,
    /** Original scheduled date when the match was moved. */
    val originalDate: String?,
    val decidedIn: String?,
    val winnerTeamId: String?,
    /** ESPN league slug this match belongs to (multi-league feeds). */
    val leagueSlug: String? = null,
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
    /** Hex color for the qualification zone from the provider, if any. */
    val qualificationColor: String? = null,
    /** Last-5 form, oldest first, e.g. "WWD LW" → "WWD LW".letters — "WWD LW" as "WWDW L". */
    val form: String? = null,
    /** Momentum badge derived from form/results, if any. */
    val momentum: Momentum? = null,
)

/** One standings table/group: named tables cover UCL phases and WC groups. */
data class StandingsGroup(
    val name: String,
    val entries: List<StandingsEntry>,
)

/**
 * Momentum badge ("Form & Momentum" feature) computed from a team's recent
 * results. [label] is the display text, e.g. "On Fire (4W)".
 */
data class Momentum(
    val code: String,
    val label: String,
)

/** A full season grouped by round, newest rounds at the end. */
data class RoundGroup(
    val label: String,
    val firstKickoff: Instant?,
    val matches: List<Match>,
)

data class FullSeasonSnapshot(
    val leagueId: String,
    val season: String,
    val rounds: List<RoundGroup>,
    val fetchedAtMillis: Long?,
    val isStale: Boolean = false,
) {
    val matchCount: Int get() = rounds.sumOf { it.matches.size }
}

/** One key event from the match summary endpoint. */
data class KeyEvent(
    val minute: String?,
    val teamId: String,
    val playerName: String?,
    val type: String,
    val isGoal: Boolean,
    val isOwnGoal: Boolean,
    val isRedCard: Boolean,
)

/** One past meeting between the two clubs (H2H). */
data class H2HMeeting(
    val date: String?,
    val homeTeamId: String?,
    val homeShortName: String?,
    val awayTeamId: String?,
    val awayShortName: String?,
    val homeScore: Int,
    val awayScore: Int,
    val winnerTeamId: String?,
)

/** Compact summary payload: key events + last-5 head-to-head. */
data class MatchSummarySnapshot(
    val gameId: String,
    val state: String,
    val statusText: String?,
    val homeTeamId: String?,
    val homeShortName: String?,
    val homeScore: Int?,
    val awayTeamId: String?,
    val awayShortName: String?,
    val awayScore: Int?,
    val keyEvents: List<KeyEvent>,
    val h2hMeetings: List<H2HMeeting>,
    val h2hRecord: Triple<Int, Int, Int>?,
    val fetchedAtMillis: Long?,
) {
    /** One-line micro timeline for the widget, e.g. "⚽ Palmer 23', 67' · 🟥 81'". */
    fun microTimeline(homeId: String?, awayId: String?): String? {
        if (keyEvents.isEmpty()) return null
        val goals = keyEvents.filter { it.isGoal || it.isOwnGoal }
        val reds = keyEvents.filter { it.isRedCard }
        val parts = mutableListOf<String>()
        if (goals.isNotEmpty()) {
            val bySide = goals.partition { homeId != null && it.teamId == homeId }
            val side = { list: List<KeyEvent>, prefix: String ->
                if (list.isEmpty()) null else prefix + list.joinToString(", ") { ev ->
                    listOfNotNull(ev.playerName?.substringBefore(' '), ev.minute).joinToString(" ")
                }
            }
            side(bySide.first, "H ")?.let { parts.add(it) }
            side(bySide.second, "A ")?.let { parts.add(it) }
        }
        if (reds.isNotEmpty()) {
            parts.add("🟥 " + reds.joinToString(", ") { it.minute ?: "" })
        }
        return parts.joinToString(" · ").takeIf { it.isNotBlank() }
    }
}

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
    val leagueId: String,
    val fullTable: List<StandingsEntry>,
    /** Grouped tables for multi-group competitions (UCL phases, WC groups). */
    val groups: List<StandingsGroup>,
    /** The favorite club's row, or null when not present in the table. */
    val favoriteEntry: StandingsEntry?,
    /** Favorite club plus the two clubs above and two below (clamped at edges). */
    val contextRows: List<StandingsEntry>,
    val fetchedAtMillis: Long?,
) {
    val hasMultipleGroups: Boolean get() = groups.size > 1
}

/** Rival Radar tag attached to a match row by the analytics use case. */
data class RivalTag(
    /** The rival club on this fixture (not the favorite itself). */
    val rivalTeamId: String,
    val rivalName: String,
    /** Point delta of the rival vs the favorite (negative = behind favorite). */
    val deltaPoints: Int,
    /** Live projected rank shift of the favorite, when a live match moves it. */
    val projectedRank: Int? = null,
    val rankDelta: Int? = null,
)
