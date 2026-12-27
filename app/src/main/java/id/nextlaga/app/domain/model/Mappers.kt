package id.nextlaga.app.domain.model

import id.nextlaga.app.data.api.FullScheduleEnvelopeDto
import id.nextlaga.app.data.api.H2HMeetingDto
import id.nextlaga.app.data.api.KeyEventDto
import id.nextlaga.app.data.api.MatchDto
import id.nextlaga.app.data.api.MatchSummaryDto
import id.nextlaga.app.data.api.RoundDto
import id.nextlaga.app.data.api.StandingsGroupDto
import id.nextlaga.app.data.api.StandingsRowDto
import id.nextlaga.app.data.api.TeamScoreDto
import id.nextlaga.app.domain.time.WibClock
import java.time.Instant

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
        leagueRound = round,
        venueName = venue?.takeIf { it.isNotBlank() },
        venueCity = null,
        originalDate = null,
        decidedIn = null,
        winnerTeamId = null,
        leagueSlug = league,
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
        qualificationColor = qualificationColor,
        form = form,
        momentum = momentum?.let { m ->
            val code = m.code ?: return@let null
            Momentum(code, m.label ?: code)
        },
    )
}

fun StandingsGroupDto.toDomain(): StandingsGroup? {
    val entries = rows.mapNotNull { it.toDomain() }
    if (entries.isEmpty()) return null
    return StandingsGroup(name = name ?: "Overall", entries = entries)
}

fun RoundDto.toDomain(): RoundGroup? {
    val label = label ?: return null
    val matches = matches.mapNotNull { it.toDomain() }
    if (matches.isEmpty()) return null
    return RoundGroup(
        label = label,
        firstKickoff = matches.minOfOrNull { it.kickoffUtc ?: Instant.EPOCH },
        matches = matches.sortedWith(compareBy({ it.kickoffUtc ?: Instant.EPOCH }, { it.gameId })),
    )
}

fun FullScheduleEnvelopeDto.toDomain(leagueId: String): FullSeasonSnapshot {
    val rounds = rounds.mapNotNull { it.toDomain() }
        .ifEmpty { fallbackRoundsFromMatches() }
    return FullSeasonSnapshot(
        leagueId = leagueId,
        season = season ?: "",
        rounds = rounds,
        fetchedAtMillis = WibClock.parseKickoffUtc(cachedAt)?.toEpochMilli(),
    )
}

/** Older proxies/caches return only a flat list — rebuild round groups. */
private fun FullScheduleEnvelopeDto.fallbackRoundsFromMatches(): List<RoundGroup> =
    matches.mapNotNull { it.toDomain() }
        .groupBy { it.leagueRound ?: "Other" }
        .map { (label, ms) ->
            RoundGroup(
                label = label,
                firstKickoff = ms.minOfOrNull { it.kickoffUtc ?: Instant.EPOCH },
                matches = ms.sortedWith(compareBy({ it.kickoffUtc ?: Instant.EPOCH }, { it.gameId })),
            )
        }
        .sortedBy { it.firstKickoff ?: Instant.EPOCH }

fun MatchSummaryDto.toDomain(): MatchSummarySnapshot? {
    val gameId = gameId ?: return null
    return MatchSummarySnapshot(
        gameId = gameId,
        state = state ?: "pre",
        statusText = statusText,
        homeTeamId = home?.id,
        homeShortName = home?.shortName,
        homeScore = home?.score,
        awayTeamId = away?.id,
        awayShortName = away?.shortName,
        awayScore = away?.score,
        keyEvents = keyEvents.mapNotNull { it.toDomain() },
        h2hMeetings = h2h?.meetings?.mapNotNull { it.toDomain() }.orEmpty(),
        h2hRecord = h2h?.record?.let {
            Triple(it.home ?: 0, it.draws ?: 0, it.away ?: 0)
        },
        fetchedAtMillis = System.currentTimeMillis(),
    )
}

fun KeyEventDto.toDomain(): KeyEvent? {
    val type = type ?: return null
    return KeyEvent(
        minute = minute,
        teamId = teamId ?: "",
        playerName = playerName,
        type = type,
        isGoal = isGoal == true,
        isOwnGoal = isOwnGoal == true,
        isRedCard = isRedCard == true,
    )
}

fun H2HMeetingDto.toDomain(): H2HMeeting? {
    val homeScore = homeScore ?: return null
    val awayScore = awayScore ?: return null
    return H2HMeeting(
        date = date,
        homeTeamId = homeTeamId,
        homeShortName = homeShortName,
        awayTeamId = awayTeamId,
        awayShortName = awayShortName,
        homeScore = homeScore,
        awayScore = awayScore,
        winnerTeamId = winnerTeamId,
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

private fun id.nextlaga.app.data.api.TeamDto.toTeam(): Team? {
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
