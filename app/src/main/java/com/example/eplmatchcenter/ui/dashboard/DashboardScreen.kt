package com.example.eplmatchcenter.ui.dashboard

import android.app.Application
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.eplmatchcenter.data.repository.RefreshOutcome
import com.example.eplmatchcenter.di.ServiceLocator
import com.example.eplmatchcenter.domain.model.FavoriteClubSnapshot
import com.example.eplmatchcenter.domain.model.FixturesSnapshot
import com.example.eplmatchcenter.domain.model.Match
import com.example.eplmatchcenter.domain.model.MatchStatus
import com.example.eplmatchcenter.domain.model.Team
import com.example.eplmatchcenter.R
import com.example.eplmatchcenter.domain.time.WibClock
import com.example.eplmatchcenter.ui.common.RefreshableViewModel
import com.example.eplmatchcenter.ui.components.ClubBadge
import com.example.eplmatchcenter.ui.components.CountdownChips
import com.example.eplmatchcenter.ui.components.EmptyState
import com.example.eplmatchcenter.ui.components.MatchRow
import com.example.eplmatchcenter.ui.components.SectionHeader
import com.example.eplmatchcenter.ui.components.statusLabel
import com.example.eplmatchcenter.ui.theme.AppSurfaceHigh
import com.example.eplmatchcenter.ui.theme.LiveRed
import com.example.eplmatchcenter.ui.theme.WarningAmber
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class DashboardViewModel(application: Application) : RefreshableViewModel(application) {

    private val _today = MutableStateFlow(FixturesSnapshot(emptyList(), null, false))
    val today = _today.asStateFlow()

    private val _favorite = MutableStateFlow<FavoriteClubSnapshot?>(null)
    val favorite = _favorite.asStateFlow()

    override suspend fun loadData() {
        _today.value = useCases.today()
        _favorite.value = useCases.favorite()
    }

    init {
        // Reload when the favorite club (or its league) changes in My Club.
        viewModelScope.launch {
            ServiceLocator.settingsRepository.favoriteTeamId.drop(1).collect {
                loadData()
            }
        }
    }
}

@Composable
fun DashboardScreen(
    onSeeAllFixtures: () -> Unit,
    onOpenStatus: () -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: DashboardViewModel = viewModel(),
) {
    val today by viewModel.today.collectAsState()
    val favorite by viewModel.favorite.collectAsState()
    val refreshing by viewModel.refreshing.collectAsState()
    val lastUpdated by viewModel.lastUpdatedMillis.collectAsState()
    val lastOutcome by viewModel.lastOutcome.collectAsState()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Image(
                        painter = painterResource(R.drawable.nextlaga_logotype),
                        contentDescription = "NextLaga",
                        modifier = Modifier.height(24.dp),
                    )
                    Text(
                        text = if (lastUpdated > 0) "Updated ${WibClock.formatLastUpdated(lastUpdated)}" else "All times in WIB (UTC+7)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (refreshing) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = { viewModel.refresh(force = true) }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh now")
                    }
                }
            }
        }

        item {
            ConnectionBanner(
                outcome = lastOutcome,
                onOpenStatus = onOpenStatus,
                onOpenSettings = onOpenSettings,
            )
        }

        val favoriteSnapshot = favorite
        if (favoriteSnapshot != null) {
            item { NextMatchCard(favoriteSnapshot) }
        }

        item {
            Column {
                SectionHeader("Live now")
                Spacer(Modifier.height(8.dp))
                val liveMatches = today.matches.filter { it.isLive }
                if (liveMatches.isEmpty()) {
                    EmptyState("No matches in play right now.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        liveMatches.forEach { match ->
                            MatchRow(match = match, favoriteTeamId = favoriteSnapshot?.teamId)
                        }
                    }
                }
            }
        }

        item {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionHeader("Today's fixtures", Modifier.weight(1f))
                    TextButton(onClick = onSeeAllFixtures) { Text("See all") }
                }
                Spacer(Modifier.height(8.dp))
                if (today.isEmpty) {
                    EmptyState("No fixtures scheduled today (WIB).")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        today.matches.take(4).forEach { match ->
                            MatchRow(match = match, favoriteTeamId = favoriteSnapshot?.teamId)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectionBanner(
    outcome: RefreshOutcome?,
    onOpenStatus: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    when {
        outcome?.success == false -> {
            BannerCard(
                text = "Last refresh failed — showing the last cached data. Tap for details.",
                container = WarningAmber.copy(alpha = 0.12f),
                content = WarningAmber,
                onClick = onOpenStatus,
            )
        }
        outcome != null && outcome.endpoints.any { !it.ok } -> {
            BannerCard(
                text = "Some data sources failed on the last refresh. Tap for details.",
                container = WarningAmber.copy(alpha = 0.12f),
                content = WarningAmber,
                onClick = onOpenStatus,
            )
        }
    }
}

@Composable
private fun BannerCard(
    text: String,
    container: androidx.compose.ui.graphics.Color,
    content: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = container,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = content,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
        )
    }
}

/**
 * Favorite club's next match: a flat, quiet hero card — crests, WIB kickoff
 * and a single countdown pill. No gradients, no borders.
 */
@Composable
private fun NextMatchCard(snapshot: FavoriteClubSnapshot) {
    val match = snapshot.nextMatch ?: return
    val homeIsFav = match.homeTeam.id == snapshot.teamId

    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = AppSurfaceHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "NEXT MATCH — ${snapshot.teamName.uppercase()}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                if (match.isLive) {
                    Text(
                        text = statusLabel(match),
                        style = MaterialTheme.typography.labelMedium,
                        color = LiveRed,
                    )
                }
            }
            snapshot.matchdayLabel?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TeamHero(
                    team = match.homeTeam,
                    isFavorite = homeIsFav,
                    venueMark = if (homeIsFav) "HOME" else null,
                    modifier = Modifier.weight(1f),
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    when {
                        match.isLive && match.hasScore -> Text(
                            text = "${match.homeScore} – ${match.awayScore}",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        else -> Text(
                            text = "vs",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                TeamHero(
                    team = match.awayTeam,
                    isFavorite = !homeIsFav,
                    venueMark = if (!homeIsFav) "AWAY" else null,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(16.dp))

            when {
                match.status == MatchStatus.POSTPONED -> {
                    Text(
                        text = "Postponed — new kick-off to be confirmed.",
                        color = WarningAmber,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    match.originalDate?.let {
                        Text(
                            text = "Originally scheduled for $it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                match.status == MatchStatus.CANCELLED -> {
                    Text(
                        text = "Cancelled.",
                        color = WarningAmber,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                match.isLive -> {
                    if (match.hasScore) {
                        Text(
                            text = "${match.homeScore} – ${match.awayScore} · ${statusLabel(match)}",
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.titleMedium,
                        )
                    } else {
                        Text(
                            text = "In play.",
                            color = LiveRed,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                match.kickoffUtc != null -> {
                    Text(
                        text = WibClock.formatKickoff(match.kickoffUtc!!),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    val countdown = WibClock.countdownTo(match.kickoffUtc!!, WibClock.now())
                    if (countdown != null && match.status == MatchStatus.SCHEDULED) {
                        Spacer(Modifier.height(12.dp))
                        CountdownChips(countdown)
                    }
                }
            }
            match.venueName?.let {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Venue: $it${match.venueCity?.let { c -> ", $c" } ?: ""}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Crest + team name for one side of the next-match hero card. */
@Composable
private fun TeamHero(
    team: Team,
    isFavorite: Boolean,
    venueMark: String?,
    modifier: Modifier = Modifier,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        ClubBadge(team = team, size = 52.dp)
        Spacer(Modifier.height(8.dp))
        Text(
            text = team.name,
            style = MaterialTheme.typography.titleSmall,
            color = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
        venueMark?.let {
            Spacer(Modifier.height(2.dp))
            Text(
                text = it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
