package id.nextlaga.app.ui.components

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.nextlaga.app.data.repository.MatchSummaryResult
import id.nextlaga.app.di.ServiceLocator
import id.nextlaga.app.domain.model.Match
import id.nextlaga.app.domain.model.MatchStatus
import id.nextlaga.app.domain.model.toDomain
import id.nextlaga.app.ui.theme.BrandAccent
import id.nextlaga.app.ui.theme.LiveRed
import id.nextlaga.app.ui.theme.MutedText
import id.nextlaga.app.ui.theme.WarningAmber
import kotlinx.coroutines.flow.first

/**
 * Match Detail bottom sheet ("Head-to-Head & Micro Match Drama"): the full
 * key-event timeline (goals, penalties, own goals, red cards) and the
 * last-5 head-to-head record, fetched from the proxy's summary endpoint
 * (45 s live TTL). Respects anti-spoiler mode: while a match is masked the
 * timeline stays hidden until the user reveals it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MatchDetailSheet(
    match: Match,
    masked: Boolean,
    onDismiss: () -> Unit,
) {
    var summary by remember { mutableStateOf<MatchSummaryResult?>(null) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(match.gameId, masked) {
        if (masked) {
            loading = false
            return@LaunchedEffect
        }
        val eventId = match.gameId.removePrefix("espn-")
        if (!eventId.all { it.isDigit() }) {
            loading = false
            return@LaunchedEffect
        }
        val leagueId = match.leagueSlug ?: ServiceLocator.settingsRepository.favoriteTeamLeagueId.first()
        summary = runCatching {
            ServiceLocator.repository.matchSummary(eventId, leagueId)
        }.getOrNull()
        loading = false
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        val snap = summary?.summary?.toDomain()
        LazyColumn(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        ) {
            item {
                Text(
                    text = "${match.homeTeam.name} vs ${match.awayTeam.name}",
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(4.dp))
                when {
                    masked -> Text(
                        text = spoilerStatusLabel(match.isFinished, match.isLive),
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedText,
                    )
                    match.hasScore -> Text(
                        text = "${match.homeScore} – ${match.awayScore}" +
                            (match.clock?.let { " · $it" } ?: ""),
                        style = MaterialTheme.typography.titleLarge,
                        color = if (match.isLive) LiveRed else MaterialTheme.colorScheme.onSurface,
                    )
                    else -> Text(
                        text = "Upcoming",
                        style = MaterialTheme.typography.titleMedium,
                        color = MutedText,
                    )
                }
                Spacer(Modifier.height(16.dp))
            }

            item { SectionHeader("Key events") }
            item { Spacer(Modifier.height(8.dp)) }
            when {
                masked -> item {
                    EmptyState("Reveal the score to see the key events.")
                }
                loading -> item {
                    Text(
                        "Loading events…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedText,
                    )
                }
                snap == null || snap.keyEvents.isEmpty() -> item {
                    EmptyState("No key events recorded for this match yet.")
                }
                else -> items(snap.keyEvents.size) { index ->
                    KeyEventRow(snap.keyEvents[index], match)
                    Spacer(Modifier.height(6.dp))
                }
            }

            item {
                Spacer(Modifier.height(16.dp))
                SectionHeader("Head to head — last 5")
                Spacer(Modifier.height(8.dp))
            }
            when {
                masked -> item { EmptyState("Hidden while the score is masked.") }
                snap == null || snap.h2hMeetings.isEmpty() -> item {
                    EmptyState("No recent meetings on record.")
                }
                else -> {
                    item {
                        snap.h2hRecord?.let { (h, d, a) ->
                            Text(
                                text = "$h wins · $d draws · $a wins",
                                style = MaterialTheme.typography.labelMedium,
                                color = BrandAccent,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                        }
                    }
                    items(snap.h2hMeetings.size) { index ->
                        H2HRow(snap.h2hMeetings[index])
                        Spacer(Modifier.height(6.dp))
                    }
                }
            }

            item { Spacer(Modifier.height(28.dp)) }
        }
    }
}

/** One timeline row: minute pill, event dot, player + type, team side marker. */
@Composable
private fun KeyEventRow(
    event: id.nextlaga.app.domain.model.KeyEvent,
    match: Match,
) {
    val dotColor = when {
        event.isRedCard -> LiveRed
        event.isGoal -> BrandAccent
        event.type.contains("yellow", ignoreCase = true) -> WarningAmber
        else -> MutedText
    }
    val icon = when {
        event.isOwnGoal -> "OG"
        event.isGoal -> "⚽"
        event.isRedCard -> "🟥"
        event.type.contains("yellow", ignoreCase = true) -> "🟨"
        event.type.contains("penalty", ignoreCase = true) && event.isGoal -> "P"
        else -> "·"
    }
    val isHome = event.teamId.isNotBlank() && event.teamId == match.homeTeam.id
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = event.minute ?: "",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MutedText,
            modifier = Modifier.width(44.dp),
        )
        Text(
            text = icon,
            fontSize = 13.sp,
            modifier = Modifier.width(26.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = event.playerName ?: event.type,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = listOfNotNull(
                    if (event.playerName != null) event.type else null,
                    if (isHome) match.homeTeam.name else if (event.teamId.isNotBlank()) match.awayTeam.name else null,
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MutedText,
            )
        }
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(dotColor, CircleShape),
        )
    }
}

/** One H2H meeting row. */
@Composable
private fun H2HRow(
    meeting: id.nextlaga.app.domain.model.H2HMeeting,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
        ) {
            Text(
                text = meeting.date ?: "",
                style = MaterialTheme.typography.labelSmall,
                color = MutedText,
                modifier = Modifier.width(88.dp),
            )
            Text(
                text = "${meeting.homeShortName ?: "?"} ${meeting.homeScore} – ${meeting.awayScore} ${meeting.awayShortName ?: "?"}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
