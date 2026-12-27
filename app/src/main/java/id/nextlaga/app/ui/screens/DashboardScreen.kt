package id.nextlaga.app.ui.screens

import android.app.Application
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import id.nextlaga.app.R
import id.nextlaga.app.data.repository.RefreshOutcome
import id.nextlaga.app.di.ServiceLocator
import id.nextlaga.app.domain.model.FavoriteClubSnapshot
import id.nextlaga.app.domain.model.FixturesSnapshot
import id.nextlaga.app.domain.model.Match
import id.nextlaga.app.domain.model.MatchStatus
import id.nextlaga.app.domain.model.RivalTag
import id.nextlaga.app.domain.model.Team
import id.nextlaga.app.domain.time.WibClock
import id.nextlaga.app.ui.common.RefreshableViewModel
import id.nextlaga.app.ui.components.ClubBadge
import id.nextlaga.app.ui.components.CountdownChips
import id.nextlaga.app.ui.components.EmptyState
import id.nextlaga.app.ui.components.FormDots
import id.nextlaga.app.ui.components.MatchDetailSheet
import id.nextlaga.app.ui.components.MatchRow
import id.nextlaga.app.ui.components.MatchdayPosterSheet
import id.nextlaga.app.ui.components.MomentumBadge
import id.nextlaga.app.ui.components.ProjectedRankPill
import id.nextlaga.app.ui.components.SectionHeader
import id.nextlaga.app.ui.components.maskedScore
import id.nextlaga.app.ui.components.statusLabel
import id.nextlaga.app.ui.theme.AppSurfaceHigh
import id.nextlaga.app.ui.theme.LiveRed
import id.nextlaga.app.ui.theme.WarningAmber
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class DashboardViewModel(application: Application) : RefreshableViewModel(application) {

    private val _today = MutableStateFlow(FixturesSnapshot(emptyList(), null, false))
    val today = _today.asStateFlow()

    private val _favorite = MutableStateFlow<FavoriteClubSnapshot?>(null)
    val favorite = _favorite.asStateFlow()

    private val _rivalTags = MutableStateFlow<Map<String, RivalTag>>(emptyMap())
    val rivalTags = _rivalTags.asStateFlow()

    private val _spoilerFree = MutableStateFlow(false)
    val spoilerFree = _spoilerFree.asStateFlow()

    private val _revealed = MutableStateFlow<Set<String>>(emptySet())
    val revealed = _revealed.asStateFlow()

    /** Clubs followed beyond the primary favorite (multi-club favorites). */
    private val _followedClubs = MutableStateFlow<List<Team>>(emptyList())
    val followedClubs = _followedClubs.asStateFlow()

    override suspend fun loadData() {
        _today.value = useCases.today()
        _favorite.value = useCases.favorite()
        refreshFanState()
    }

    fun refreshFanState() {
        viewModelScope.launch {
            val settings = ServiceLocator.settingsRepository
            _rivalTags.value = runCatching { useCases.rivalRadar(_today.value.matches) }.getOrDefault(emptyMap())
            _spoilerFree.value = settings.spoilerFreeMode.first()
            _revealed.value = settings.revealedEventIds.first()
            _followedClubs.value = settings.followedClubs.first().map { Team(it.id, it.name, "") }
        }
    }

    fun toggleSpoilerFree() {
        viewModelScope.launch {
            val settings = ServiceLocator.settingsRepository
            settings.setSpoilerFreeMode(!_spoilerFree.value)
            _spoilerFree.value = settings.spoilerFreeMode.first()
            _revealed.value = settings.revealedEventIds.first()
        }
    }

    /** Reveal-score tap (anti-spoiler mode). */
    fun reveal(eventId: String) {
        viewModelScope.launch {
            ServiceLocator.settingsRepository.revealEvent(eventId)
            _revealed.value = ServiceLocator.settingsRepository.revealedEventIds.first()
        }
    }

    /** Anti-spoiler decision for one match (00:00–06:30 WIB window). */
    fun isMasked(match: Match): Boolean {
        if (!_spoilerFree.value || match.gameId in _revealed.value) return false
        val kickoff = match.kickoffUtc ?: return false
        val wibTime = java.time.LocalTime.ofInstant(kickoff, WibClock.ZONE)
        if (wibTime < java.time.LocalTime.MIDNIGHT || wibTime > id.nextlaga.app.domain.usecase.SpoilerPolicy.LATE_NIGHT_END) return false
        return when {
            match.isLive -> true
            match.isFinished -> {
                val hoursSince = java.time.Duration.between(kickoff, WibClock.now()).toHours()
                hoursSince in 0..12
            }
            else -> false
        }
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
    val rivalTags by viewModel.rivalTags.collectAsState()
    val refreshing by viewModel.refreshing.collectAsState()
    val lastUpdated by viewModel.lastUpdatedMillis.collectAsState()
    val lastOutcome by viewModel.lastOutcome.collectAsState()
    val spoilerFree by viewModel.spoilerFree.collectAsState()
    val followedClubs by viewModel.followedClubs.collectAsState()

    var detailMatch by remember { mutableStateOf<Match?>(null) }
    var posterMatch by remember { mutableStateOf<Match?>(null) }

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
                // Anti-spoiler quick toggle (eye icon).
                IconButton(onClick = { viewModel.toggleSpoilerFree() }) {
                    Icon(
                        imageVector = if (spoilerFree) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (spoilerFree) "Spoiler mode on" else "Spoiler mode off",
                        tint = if (spoilerFree) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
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
            item { NextMatchCard(favoriteSnapshot, onShare = { favoriteSnapshot.nextMatch?.let { posterMatch = it } }) }
        }

        // Followed clubs (multi-club favorites) playing today.
        val followedToday = today.matches.filter { match ->
            followedClubs.any { match.involves(it.id) }
        }
        if (followedToday.isNotEmpty()) {
            item {
                Column {
                    SectionHeader("Your clubs today")
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        followedToday.forEach { match ->
                            FanMatchRow(viewModel, match, favoriteSnapshot?.teamId, { detailMatch = it }, rivalTags[match.gameId])
                        }
                    }
                }
            }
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
                            FanMatchRow(viewModel, match, favoriteSnapshot?.teamId, { detailMatch = it }, rivalTags[match.gameId])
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
                            FanMatchRow(viewModel, match, favoriteSnapshot?.teamId, { detailMatch = it }, rivalTags[match.gameId])
                        }
                    }
                }
            }
        }
    }

    detailMatch?.let { match ->
        MatchDetailSheet(match = match, masked = viewModel.isMasked(match), onDismiss = { detailMatch = null })
    }
    posterMatch?.let { match ->
        MatchdayPosterSheet(match = match, onDismiss = { posterMatch = null })
    }
}

/** Shared row rendering with rival + spoiler hooks; tap reveals when masked. */
@Composable
private fun FanMatchRow(
    viewModel: DashboardViewModel,
    match: Match,
    favoriteTeamId: String?,
    onOpen: (Match) -> Unit,
    rivalTag: RivalTag?,
) {
    val masked = viewModel.isMasked(match)
    MatchRow(
        match = match,
        favoriteTeamId = favoriteTeamId,
        onClick = {
            if (masked) viewModel.reveal(match.gameId) else onOpen(match)
        },
        rivalTag = rivalTag,
        masked = masked,
    )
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
 * and a single countdown pill, plus Form & Momentum badges and the
 * "Share Matchday Card" action. No gradients, no borders.
 */
@Composable
private fun NextMatchCard(snapshot: FavoriteClubSnapshot, onShare: () -> Unit) {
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
                TextButton(onClick = onShare, enabled = match.status != MatchStatus.CANCELLED) {
                    Text("Share card", style = MaterialTheme.typography.labelMedium)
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
