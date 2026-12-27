package id.nextlaga.app.data.api

/**
 * DTOs for the NextLaga proxy's normalized JSON contract
 * (see proxy/server.js and docs/ESPN_MIGRATION.md). The proxy strips ESPN's
 * ~120 KB payloads down to this small shape and pre-flattens the awkward
 * parts (score-as-string-or-object, nested status types, stat arrays).
 *
 * Fields stay nullable because cached payloads and upstream quirks can omit
 * anything; mappers in domain/model drop malformed rows rather than guess.
 */

/** One side of a match: id, display name, abbreviation, crest URL and score. */
data class TeamScoreDto(
    val id: String? = null,
    val name: String? = null,
    val shortName: String? = null,
    val logo: String? = null,
    val score: Int? = null,
)

/**
 * One match. [state] is ESPN's pre/in/post; [statusText] carries the
 * provider's own short label ("FT", "HT", "67'", "Postponed"); [clock] is
 * the live display clock ("67'") and is only non-blank while in play.
 * [round] is the competition round ("Matchweek 18", "League Phase") and
 * [league] the ESPN slug on multi-league feeds.
 */
data class MatchDto(
    val gameId: String? = null,
    val kickoffUtc: String? = null,
    val state: String? = null,
    val statusText: String? = null,
    val clock: String? = null,
    val venue: String? = null,
    val round: String? = null,
    val league: String? = null,
    val home: TeamScoreDto? = null,
    val away: TeamScoreDto? = null,
)

/** Envelope for today / upcoming / team-schedule responses. */
data class MatchesEnvelopeDto(
    val cachedAt: String? = null,
    val hasLive: Boolean? = null,
    val matches: List<MatchDto> = emptyList(),
)

/** Full-season schedule: flat list + rounds grouped by the proxy. */
data class FullScheduleEnvelopeDto(
    val cachedAt: String? = null,
    val league: String? = null,
    val season: String? = null,
    val hasLive: Boolean? = null,
    val matches: List<MatchDto> = emptyList(),
    val rounds: List<RoundDto> = emptyList(),
)

data class RoundDto(
    val label: String? = null,
    val firstKickoff: String? = null,
    val matches: List<MatchDto> = emptyList(),
)

/** Standings team block. */
data class TeamDto(
    val id: String? = null,
    val name: String? = null,
    val shortName: String? = null,
    val logo: String? = null,
)

/** Momentum badge attached to standings rows by the proxy's analytics. */
data class MomentumDto(
    val code: String? = null,
    val label: String? = null,
)

/**
 * One flat standings row. ESPN's stats array ("pointsFor" = goals for,
 * "pointDifferential" = goal difference, …) is pre-flattened by the proxy.
 * [qualification] is the zone description ("Champions League", "Relegation")
 * and [qualificationColor] the provider's hex color for that zone.
 * [form] is the last-5 result string ("WDWWL", oldest first).
 */
data class StandingsRowDto(
    val rank: Int? = null,
    val team: TeamDto? = null,
    val played: Int? = null,
    val won: Int? = null,
    val drawn: Int? = null,
    val lost: Int? = null,
    val goalsFor: Int? = null,
    val goalsAgainst: Int? = null,
    val goalDifference: Int? = null,
    val points: Int? = null,
    val pointsDeducted: Int? = null,
    val qualification: String? = null,
    val qualificationColor: String? = null,
    val form: String? = null,
    val momentum: MomentumDto? = null,
)

/** One named standings table/group (UCL phases, World Cup groups, …). */
data class StandingsGroupDto(
    val name: String? = null,
    val rows: List<StandingsRowDto> = emptyList(),
)

/** Envelope for the standings response. */
data class StandingsEnvelopeDto(
    val cachedAt: String? = null,
    val league: String? = null,
    val rows: List<StandingsRowDto> = emptyList(),
    val groups: List<StandingsGroupDto> = emptyList(),
)

/** /api/leagues catalog. */
data class LeaguesCatalogDto(
    val cachedAt: String? = null,
    val categories: List<LeagueCategoryDto> = emptyList(),
)

data class LeagueCategoryDto(
    val id: String? = null,
    val label: String? = null,
    val leagues: List<LeagueInfoDto> = emptyList(),
)

data class LeagueInfoDto(
    val slug: String? = null,
    val name: String? = null,
    val shortName: String? = null,
    val type: String? = null,
    val totalRounds: Int? = null,
    val seasonYear: Int? = null,
    val crestUrl: String? = null,
)

/** Match summary: key events + last-5 head-to-head (compact, <5 KB). */
data class MatchSummaryDto(
    val gameId: String? = null,
    val state: String? = null,
    val statusText: String? = null,
    val home: SideDto? = null,
    val away: SideDto? = null,
    val keyEvents: List<KeyEventDto> = emptyList(),
    val h2h: H2HDto? = null,
)

data class SideDto(
    val id: String? = null,
    val shortName: String? = null,
    val score: Int? = null,
)

data class KeyEventDto(
    val minute: String? = null,
    val teamId: String? = null,
    val playerName: String? = null,
    val type: String? = null,
    val isGoal: Boolean? = null,
    val isOwnGoal: Boolean? = null,
    val isRedCard: Boolean? = null,
)

data class H2HDto(
    val record: H2HRecordDto? = null,
    val meetings: List<H2HMeetingDto> = emptyList(),
)

data class H2HRecordDto(
    val home: Int? = null,
    val draws: Int? = null,
    val away: Int? = null,
)

data class H2HMeetingDto(
    val date: String? = null,
    val homeTeamId: String? = null,
    val homeShortName: String? = null,
    val awayTeamId: String? = null,
    val awayShortName: String? = null,
    val homeScore: Int? = null,
    val awayScore: Int? = null,
    val winnerTeamId: String? = null,
)
