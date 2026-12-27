package com.example.eplmatchcenter.domain.model

import com.example.eplmatchcenter.data.api.MatchDto
import com.example.eplmatchcenter.data.api.StandingsRowDto
import com.example.eplmatchcenter.data.api.TeamScoreDto
import com.example.eplmatchcenter.domain.time.WibClock

/**
 * Mapping from the caching proxy's normalized DTOs to domain models.
 * Malformed rows (missing ids/teams) are dropped rather than guessed.
 */

fun MatchDto.toDomain(): Match? {
    val gameId = gameId ?: return null
    val homeScore = home?.score
    val awayScore = away?.score
    val home = home?.toTeam() ?: return null
    val away = away?.toTeam() ?: return null
    return Match(
        gameId = gameId,
        homeTeam = home,
        awayTeam = away,
        // ESPN/proxy provide real numeric scores for live matches — the
        // honest-data placeholders of the old free plan are gone.
        homeScore = homeScore,
        awayScore = awayScore,
        status = mapStatus(state, statusText),
        statusDetail = null,
        clock = clock?.takeIf { it.isNotBlank() },
        kickoffUtc = WibClock.parseKickoffUtc(kickoffUtc),
        leagueRound = null,
        venueName = venue?.takeIf { it.isNotBlank() },
        venueCity = null,
        originalDate = null,
        decidedIn = null,
        winnerTeamId = null,
    )
}

fun StandingsRowDto.toDomain(): StandingsEntry? {
    val team = team?.toTeam() ?: return null
    return StandingsEntry(
        rank = rank ?: 0,
        team = team,
        played = played ?: 0,
        won = won ?: 0,
        drawn = drawn ?: 0,
        lost = lost ?: 0,
        points = points ?: 0,
        goalsFor = goalsFor ?: 0,
        goalsAgainst = goalsAgainst ?: 0,
        goalDifference = goalDifference ?: ((goalsFor ?: 0) - (goalsAgainst ?: 0)),
        pointsDeducted = pointsDeducted ?: 0,
        qualification = qualification,
    )
}

private fun TeamScoreDto.toTeam(): Team? {
    val id = id ?: return null
    return Team(
        id = id,
        name = name ?: shortName ?: id,
        abbreviation = shortName ?: "",
    )
}

private fun com.example.eplmatchcenter.data.api.TeamDto.toTeam(): Team? {
    val id = id ?: return null
    return Team(
        id = id,
        name = name ?: shortName ?: id,
        abbreviation = shortName ?: "",
    )
}

/**
 * Maps the proxy's status vocabulary to domain statuses. ESPN's state is
 * pre/in/post; the short status text disambiguates half time and the
 * exceptional pre-match states (postponed, cancelled, suspended, delayed).
 */
private fun mapStatus(state: String?, statusText: String?): MatchStatus {
    val text = (statusText ?: "").lowercase()
    return when (state) {
        "in" -> if (text == "ht" || text.contains("half")) MatchStatus.HALF_TIME else MatchStatus.LIVE
        "post" -> MatchStatus.FINISHED
        "pre" -> when {
            text.contains("postponed") || text == "ppd" -> MatchStatus.POSTPONED
            text.contains("cancel") -> MatchStatus.CANCELLED
            text.contains("suspend") -> MatchStatus.SUSPENDED
            text.contains("delay") -> MatchStatus.DELAYED
            else -> MatchStatus.SCHEDULED
        }
        else -> MatchStatus.UNKNOWN
    }
}
