package id.nextlaga.app.ui.screens

import android.app.Application
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import id.nextlaga.app.data.repository.MatchCenterRepository
import id.nextlaga.app.di.ServiceLocator
import id.nextlaga.app.domain.model.FixturesSnapshot
import id.nextlaga.app.domain.model.FullSeasonSnapshot
import id.nextlaga.app.domain.model.Leagues
import id.nextlaga.app.domain.model.Match
import id.nextlaga.app.domain.model.MatchStatus
import id.nextlaga.app.domain.model.RivalTag
import id.nextlaga.app.domain.model.RoundGroup
import id.nextlaga.app.domain.model.toDomain
import id.nextlaga.app.domain.usecase.SpoilerPolicy
import id.nextlaga.app.domain.time.WibClock
import id.nextlaga.app.ui.common.RefreshableViewModel
import id.nextlaga.app.ui.components.EmptyState
import id.nextlaga.app.ui.components.LeagueSwitcherBar
import id.nextlaga.app.ui.components.MatchDetailSheet
import id.nextlaga.app.ui.components.MatchRow
import id.nextlaga.app.ui.components.SectionHeader
import id.nextlaga.app.ui.components.WibNote
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private enum class FixturesTab(val label: String) {
    TODAY("Today (WIB)"),
    UPCOMING("Upcoming (7d)"),
    FULL_SEASON("Full Season"),
}

/** "Sat 27 Dec" — multi-day list labels (LocalDate, strict WIB dates). */
private val dayLabelFormatter =
    java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.ENGLISH)

class FixturesViewModel(application: Application) : RefreshableViewModel(application) {

    private val _snapshot = MutableStateFlow(FixturesSnapshot(emptyList(), null, false))
    val snapshot = _snapshot.asStateFlow()

    private val _upcoming = MutableStateFlow(FixturesSnapshot(emptyList(), null, false))
    val upcoming = _upcoming.asStateFlow()

    private val _fullSeason = MutableStateFlow<FullSeasonSnapshot?>(null)
    val fullSeason = _fullSeason.asStateFlow()

    private val _currentRoundIndex = MutableStateFlow(0)
    val currentRoundIndex = _currentRoundIndex.asStateFlow()

    private val _selectedLeagueId = MutableStateFlow<String?>(null)
    val selectedLeagueId = _selectedLeagueId.asStateFlow()

    private val _rivalTags = MutableStateFlow<Map<String, RivalTag>>(emptyMap())
    val rivalTags = _rivalTags.asStateFlow()

    private val _spoilerFree = MutableStateFlow(false)
    val spoilerFree = _spoilerFree.asStateFlow()

    private val _revealed = MutableStateFlow<Set<String>>(emptySet())
    val revealed = _revealed.asStateFlow()

    private val _leagueShortById = MutableStateFlow<Map<String, String>>(emptyMap())

    override suspend fun loadData() {
        _snapshot.value = useCases.today()
        _upcoming.value = useCases.upcoming()
        val leagueId = _selectedLeagueId.value ?: ServiceLocator.settingsRepository.favoriteTeamLeagueId.first()
        loadFullSeason(leagueId)
        refreshFanState()
    }

    /** Full-season fetch for the selected league (on demand, 12 h cached). */
    fun loadFullSeason(leagueId: String?) {
        viewModelScope.launch {
            val target = leagueId ?: ServiceLocator.settingsRepository.favoriteTeamLeagueId.first()
            val (snap, current) = useCases.fullSeason(target)
            _fullSeason.value = snap
            _currentRoundIndex.value = current
        }
    }

    fun selectLeague(leagueId: String?) {
        _selectedLeagueId.value = leagueId
        viewModelScope.launch {
            val target = leagueId ?: ServiceLocator.settingsRepository.favoriteTeamLeagueId.first()
            // Filter the combined feeds to the chosen league; null = all followed.
            val todayAll = useCases.today()
            _snapshot.value = if (leagueId == null) todayAll else todayAll.copy(
                matches = todayAll.matches.filter { it.leagueSlug == leagueId || it.leagueSlug == null },
            )
            val upcomingAll = useCases.upcoming()
            _upcoming.value = if (leagueId == null) upcomingAll else upcomingAll.copy(
                matches = upcomingAll.matches.filter { it.leagueSlug == leagueId || it.leagueSlug == null },
            )
            val (snap, current) = useCases.fullSeason(target)
            _fullSeason.value = snap
            _currentRoundIndex.value = current
            refreshFanState()
        }
    }

    /** Rival Radar tags + spoiler settings for the current feeds. */
    fun refreshFanState() {
        viewModelScope.launch {
            val settings = ServiceLocator.settingsRepository
            _rivalTags.value = runCatching { useCases.rivalRadar(_snapshot.value.matches) }.getOrDefault(emptyMap())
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

    /** Anti-spoiler decision for one match (see [SpoilerPolicy]). */
    fun isMasked(match: Match, spoilerFree: Boolean, revealed: Set<String>): Boolean {
        if (!spoilerFree || match.gameId in revealed) return false
        val kickoff = match.kickoffUtc ?: return false
        val wibTime = java.time.LocalTime.ofInstant(kickoff, WibClock.ZONE)
        if (wibTime < java.time.LocalTime.MIDNIGHT || wibTime > SpoilerPolicy.LATE_NIGHT_END) return false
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
        viewModelScope.launch {
            ServiceLocator.settingsRepository.favoriteTeamId.drop(1).collect {
                _selectedLeagueId.value = null
                loadData()
            }
        }
    }
}

@Composable
fun FixturesScreen(viewModel: FixturesViewModel = viewModel()) {
    val snapshot by viewModel.snapshot.collectAsState()
    val upcoming by viewModel.upcoming.collectAsState()
    val fullSeason by viewModel.fullSeason.collectAsState()
    val currentRoundIndex by viewModel.currentRoundIndex.collectAsState()
    val selectedLeagueId by viewModel.selectedLeagueId.collectAsState()
    val rivalTags by viewModel.rivalTags.collectAsState()
    val spoilerFree by viewModel.spoilerFree.collectAsState()
    val revealed by viewModel.revealed.collectAsState()
    val refreshing by viewModel.refreshing.collectAsState()
    val lastUpdated by viewModel.lastUpdatedMillis.collectAsState()

    var tab by remember { mutableIntStateOf(0) }
    var detailMatch by remember { mutableStateOf<Match?>(null) }
    val today = remember { WibClock.wibToday() }

    // Auto-scroll the full-season list to the current matchweek on first load.
    val listState = rememberLazyListState()
    LaunchedEffect(fullSeason?.leagueId, fullSeason?.rounds?.size, tab) {
        if (tab == 2) {
            val fs = fullSeason ?: return@LaunchedEffect
            val index = fs.rounds.take(currentRoundIndex.coerceAtLeast(0) + 1)
                .sumOf { it.matches.size + 1 }
            if (index > 0) listState.animateScrollToItem((index - 1).coerceAtLeast(0))
        }
    }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Fixtures", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            text = listOfNotNull(
                                WibClock.formatDayHeading(today),
                                snapshot.matchdayLabel,
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (refreshing) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    } else {
                        IconButton(onClick = {
                            viewModel.refresh(force = true)
                            viewModel.loadFullSeason(selectedLeagueId)
                        }) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Refresh now")
                        }
                    }
                }
            }

            item {
                LeagueSwitcherBar(
                    selectedLeagueId = selectedLeagueId,
                    onSelect = { viewModel.selectLeague(it) },
                )
            }

            item {
                TabRow(selectedTabIndex = tab) {
                    FixturesTab.entries.forEach { t ->
                        Tab(
                            selected = tab == t.ordinal,
                            onClick = { tab = t.ordinal },
                            text = { Text(t.label, style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }
            }

            when (tab) {
                // ----- Today (WIB) -----
                0 -> {
                    if (snapshot.isEmpty) {
                        item { EmptyState("No fixtures are scheduled for today (WIB).") }
                    } else {
                        val live = snapshot.matches.filter { it.isLive }
                        if (live.isNotEmpty()) {
                            item {
                                Column {
                                    SectionHeader("In play")
                                    Spacer(Modifier.height(8.dp))
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        live.forEach { match ->
                                            MatchRow(
                                                match = match,
                                                favoriteTeamId = null,
                                                onClick = { detailMatch = match },
                                                rivalTag = rivalTags[match.gameId],
                                                masked = viewModel.isMasked(match, spoilerFree, revealed),
                                                leagueShort = leagueShort(match),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        item {
                            SectionHeader("All fixtures today")
                            Spacer(Modifier.height(8.dp))
                        }
                        items(snapshot.matches.size) { index ->
                            val match = snapshot.matches[index]
                            MatchRow(
                                match = match,
                                favoriteTeamId = null,
                                onClick = { detailMatch = match },
                                rivalTag = rivalTags[match.gameId],
                                masked = viewModel.isMasked(match, spoilerFree, revealed),
                                leagueShort = leagueShort(match),
                            )
                        }
                    }
                }

                // ----- Upcoming (7 days) -----
                1 -> {
                    if (upcoming.isEmpty) {
                        item { EmptyState("No fixtures in the next 7 days for your leagues.") }
                    } else {
                        var lastDay: String? = null
                        val dayGroups = upcoming.matches.groupBy { it.kickoffUtc?.let { k -> WibClock.wibDate(k) } }
                        dayGroups.forEach { (date, matches) ->
                            item {
                                SectionHeader(date?.let { WibClock.formatDayHeading(it) } ?: "TBD")
                                Spacer(Modifier.height(8.dp))
                            }
                            items(matches.size) { index ->
                                val match = matches[index]
                                MatchRow(
                                    match = match,
                                    favoriteTeamId = null,
                                    dateLabel = date?.format(dayLabelFormatter),
                                    onClick = { detailMatch = match },
                                    rivalTag = rivalTags[match.gameId],
                                    masked = viewModel.isMasked(match, spoilerFree, revealed),
                                    leagueShort = leagueShort(match),
                                )
                            }
                        }
                    }
                }

                // ----- Full Season (by Matchweek/Round) -----
                2 -> {
                    val fs = fullSeason
                    if (fs == null || fs.rounds.isEmpty()) {
                        item {
                            EmptyState(
                                if (fs?.isStale == true) "Full season unavailable offline."
                                else "Full season is loading — pull to refresh.",
                            )
                        }
                    } else {
                        item {
                            MatchweekStepper(
                                rounds = fs.rounds,
                                currentIndex = currentRoundIndex,
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                        fs.rounds.forEachIndexed { roundIndex, round ->
                            item(key = round.label) {
                                val isCurrent = roundIndex == currentRoundIndex
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    SectionHeader(round.label)
                                    if (isCurrent) {
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "CURRENT",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                            items(round.matches.size) { index ->
                                val match = round.matches[index]
                                MatchRow(
                                    match = match,
                                    favoriteTeamId = null,
                                    onClick = { detailMatch = match },
                                    rivalTag = rivalTags[match.gameId],
                                    masked = viewModel.isMasked(match, spoilerFree, revealed),
                                )
                            }
                        }
                    }
                }
            }

            item {
                WibNote(
                    text = if (lastUpdated > 0) "Last updated ${WibClock.formatLastUpdated(lastUpdated)}. Kick-off times in WIB."
                    else "Kick-off times in WIB.",
                )
            }
        }
    }

    detailMatch?.let { match ->
        MatchDetailSheet(
            match = match,
            masked = viewModel.isMasked(match, spoilerFree, revealed),
            onDismiss = { detailMatch = null },
        )
    }
}

/** Short league code for a match row's league tag (null on single-league view). */
@Composable
private fun leagueShort(match: Match): String? =
    match.leagueSlug?.let { Leagues.byId(it).shortCode }

/** Matchweek dropdown that jumps to any round of the season. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MatchweekStepper(rounds: List<RoundGroup>, currentIndex: Int) {
    var expanded by remember { mutableStateOf(false) }
    val currentLabel = rounds.getOrNull(currentIndex)?.label ?: rounds.firstOrNull()?.label ?: "Round"
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
    ) {
        Text(
            text = "Jump to round: $currentLabel",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .menuAnchor()
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.small)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            rounds.forEach { round ->
                DropdownMenuItem(
                    text = { Text(round.label, style = MaterialTheme.typography.bodyMedium) },
                    onClick = { expanded = false },
                )
            }
        }
    }
}
