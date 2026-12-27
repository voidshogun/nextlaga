package com.example.eplmatchcenter.data.api

/**
 * DTOs for the EPL caching proxy's normalized JSON contract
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
 */
data class MatchDto(
    val gameId: String? = null,
    val kickoffUtc: String? = null,
    val state: String? = null,
    val statusText: String? = null,
    val clock: String? = null,
    val venue: String? = null,
    val home: TeamScoreDto? = null,
    val away: TeamScoreDto? = null,
)

/** Envelope for today / upcoming / team-schedule responses. */
data class MatchesEnvelopeDto(
    val cachedAt: String? = null,
    val hasLive: Boolean? = null,
    val matches: List<MatchDto> = emptyList(),
)

/** Standings team block. */
data class TeamDto(
    val id: String? = null,
    val name: String? = null,
    val shortName: String? = null,
    val logo: String? = null,
)

/**
 * One flat standings row. ESPN's stats array ("pointsFor" = goals for,
 * "pointDifferential" = goal difference, …) is pre-flattened by the proxy.
 * [qualification] is omitted for most mid-table rows.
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
)

/** Envelope for the standings response. */
data class StandingsEnvelopeDto(
    val cachedAt: String? = null,
    val rows: List<StandingsRowDto> = emptyList(),
)
