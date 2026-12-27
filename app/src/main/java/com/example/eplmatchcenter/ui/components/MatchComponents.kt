package com.example.eplmatchcenter.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.eplmatchcenter.domain.model.Match
import com.example.eplmatchcenter.domain.model.MatchStatus
import com.example.eplmatchcenter.domain.model.Team
import com.example.eplmatchcenter.domain.time.WibClock
import com.example.eplmatchcenter.ui.theme.BrandAccent
import com.example.eplmatchcenter.ui.theme.LiveRed
import com.example.eplmatchcenter.ui.theme.MutedText
import com.example.eplmatchcenter.ui.theme.WarningAmber
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Human-readable label for a match status, mapped from the API's values. */
fun statusLabel(match: Match): String = when (match.status) {
    MatchStatus.SCHEDULED -> "Scheduled"
    MatchStatus.LIVE -> "LIVE" + (match.clock?.let { " · $it" } ?: "")
    MatchStatus.HALF_TIME -> "Half Time"
    MatchStatus.FINISHED -> "Full Time" + when (match.decidedIn) {
        "extra_time" -> " (AET)"
        "penalties" -> " (Pens)"
        else -> ""
    }
    MatchStatus.POSTPONED -> "Postponed"
    MatchStatus.CANCELLED -> "Cancelled"
    MatchStatus.SUSPENDED -> "Suspended"
    MatchStatus.DELAYED -> "Delayed"
    MatchStatus.UNKNOWN -> "Unknown"
}

private fun statusColor(match: Match) = when (match.status) {
    MatchStatus.LIVE, MatchStatus.HALF_TIME -> LiveRed
    MatchStatus.FINISHED -> MutedText
    MatchStatus.SCHEDULED -> BrandAccent
    else -> WarningAmber
}

private val kickoffTimeFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)

/** Tiny colored dot marking the match status (live = red). */
@Composable
private fun StatusDot(match: Match) {
    Box(
        modifier = Modifier
            .size(7.dp)
            .background(statusColor(match), CircleShape),
    )
}

/**
 * A fixture row: home team — score/kickoff — away team, with a single status
 * meta line underneath. Favorite matches are marked with a soft accent tint
 * plus an accent-colored team name — no stars, no borders.
 */
@Composable
fun MatchRow(
    match: Match,
    favoriteTeamId: String?,
    modifier: Modifier = Modifier,
    /** WIB date label ("Sat 27 Dec") for lists spanning multiple days. */
    dateLabel: String? = null,
) {
    val isFavoriteMatch = favoriteTeamId != null && match.involves(favoriteTeamId)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = if (isFavoriteMatch) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
        } else {
            MaterialTheme.colorScheme.surface
        },
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TeamSide(
                    team = match.homeTeam,
                    isFavorite = favoriteTeamId != null && match.homeTeam.id == favoriteTeamId,
                    alignEnd = true,
                    modifier = Modifier.weight(1f),
                )
                Column(
                    modifier = Modifier.width(76.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    when {
                        match.hasScore -> Text(
                            text = "${match.homeScore} – ${match.awayScore}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        match.isLive -> Text(
                            text = "LIVE*",
                            style = MaterialTheme.typography.titleMedium,
                            color = LiveRed,
                        )
                        match.kickoffUtc != null -> Text(
                            text = match.kickoffUtc.atZone(WibClock.ZONE).format(kickoffTimeFormat),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        match.status == MatchStatus.POSTPONED -> Text(
                            text = "PP",
                            style = MaterialTheme.typography.titleMedium,
                            color = WarningAmber,
                        )
                        else -> Text(text = "vs", style = MaterialTheme.typography.titleMedium)
                    }
                }
                TeamSide(
                    team = match.awayTeam,
                    isFavorite = favoriteTeamId != null && match.awayTeam.id == favoriteTeamId,
                    alignEnd = false,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(7.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                StatusDot(match)
                Spacer(Modifier.width(7.dp))
                Text(
                    text = matchMeta(match, dateLabel),
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** One quiet meta line: date (multi-day lists), status, venue and rescheduling. */
private fun matchMeta(match: Match, dateLabel: String?): String = buildString {
    if (dateLabel != null) {
        append(dateLabel)
        append(" · ")
    }
    append(statusLabel(match))
    match.venueName?.let { append(" · ").append(it) }
    match.originalDate?.let { append(" · rescheduled from ").append(it) }
}

/** Team name + crest. The favorite club is emphasized with color and weight. */
@Composable
private fun TeamSide(
    team: Team,
    isFavorite: Boolean,
    alignEnd: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (alignEnd) Arrangement.End else Arrangement.Start,
    ) {
        if (alignEnd) {
            Text(
                text = team.name,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (isFavorite) FontWeight.SemiBold else FontWeight.Normal,
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(8.dp))
            ClubBadge(team = team, size = 22.dp)
        } else {
            ClubBadge(team = team, size = 22.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                text = team.name,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (isFavorite) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Kick-off countdown as one quiet pill: KICK-OFF IN  2d 04h 31m. */
@Composable
fun CountdownChips(parts: Triple<Long, Long, Long>, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), RoundedCornerShape(50))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "KICK-OFF IN",
            style = MaterialTheme.typography.labelSmall,
            color = MutedText,
        )
        Text(
            text = "${parts.first}d ${parts.second.toString().padStart(2, '0')}h " +
                parts.third.toString().padStart(2, '0') + "m",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/** Small uppercase section label — the app's quiet hierarchy device. */
@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title.uppercase(Locale.ENGLISH),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
        color = MutedText,
        modifier = modifier,
    )
}

/** Calm centered placeholder for empty data states. */
@Composable
fun EmptyState(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MutedText,
        textAlign = TextAlign.Center,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 28.dp),
    )
}

/** Small note line with the WIB label, used under sections. */
@Composable
fun WibNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MutedText,
        modifier = modifier,
    )
}
