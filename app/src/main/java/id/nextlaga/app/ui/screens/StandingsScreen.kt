package id.nextlaga.app.ui.screens

import android.app.Application
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import id.nextlaga.app.data.repository.MatchCenterRepository
import id.nextlaga.app.di.ServiceLocator
import id.nextlaga.app.domain.model.Leagues
import id.nextlaga.app.domain.model.Match
import id.nextlaga.app.domain.model.StandingsEntry
import id.nextlaga.app.domain.model.StandingsSnapshot
import id.nextlaga.app.domain.model.Team
import id.nextlaga.app.domain.model.toDomain
import id.nextlaga.app.domain.time.WibClock
import id.nextlaga.app.ui.common.RefreshableViewModel
import id.nextlaga.app.ui.components.ClubBadge
import id.nextlaga.app.ui.components.EmptyState
import id.nextlaga.app.ui.components.FormDots
import id.nextlaga.app.ui.components.MatchRow
import id.nextlaga.app.ui.components.MomentumBadge
import id.nextlaga.app.ui.components.SectionHeader
import id.nextlaga.app.ui.components.WibNote
import id.nextlaga.app.ui.theme.AppSurfaceHigh
import id.nextlaga.app.ui.theme.BrandAccent
import id.nextlaga.app.ui.theme.LiveRed
import id.nextlaga.app.ui.theme.WarningAmber
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class StandingsViewModel(application: Application) : RefreshableViewModel(application) {

    private val _snapshot = MutableStateFlow<StandingsSnapshot?>(null)
    val snapshot = _snapshot.asStateFlow()

    private val _favoriteTeamId = MutableStateFlow<String?>(null)
    val favoriteTeamId = _favoriteTeamId.asStateFlow()

    /** League switcher: null = the favorite club's league. */
    private val _league = MutableStateFlow(Leagues.byId(null))
    val league = _league.asStateFlow()

    /** Pinned favorite-club league (the default tab when returning). */
    private val _homeLeagueId = MutableStateFlow(Leagues.DEFAULT_ID)

    private val _selectedGroup = MutableStateFlow(0)
    val selectedGroup = _selectedGroup.asStateFlow()

    private val _teamSheet = MutableStateFlow<Team?>(null)
    val teamSheet = _teamSheet.asStateFlow()

    private val _teamMatches = MutableStateFlow<List<Match>>(emptyList())
    val teamMatches = _teamMatches.asStateFlow()

    override suspend fun loadData() {
        _favoriteTeamId.value = ServiceLocator.settingsRepository.favoriteTeamId.first()
        _homeLeagueId.value = ServiceLocator.settingsRepository.favoriteTeamLeagueId.first()
        _league.value = Leagues.byId(_homeLeagueId.value)
        _snapshot.value = useCases.standings(_homeLeagueId.value)
        _selectedGroup.value = 0
    }

    /** Switch leagues (fetches on demand, 30 min cached). */
    fun selectLeague(leagueId: String?) {
        viewModelScope.launch {
            val target = Leagues.byId(leagueId ?: _homeLeagueId.value)
            _league.value = target
            _selectedGroup.value = 0
            // On-demand standings fetch for the switched league.
            runCatching { ServiceLocator.repository.standings(target.id) }
            _snapshot.value = useCases.standings(target.id)
        }
    }

    /** Group tab selection for multi-group competitions. */
    fun selectGroup(index: Int) {
        _selectedGroup.value = index
    }

    /** Tap-to-inspect: open a club's cross-competition schedule sheet. */
    fun openTeamSheet(team: Team) {
        viewModelScope.launch {
            _teamSheet.value = team
            val result = runCatching {
                ServiceLocator.repository.teamFullSchedule(team.id, _league.value.id)
            }.getOrNull()
            _teamMatches.value = result?.first?.matches.orEmpty()
                .mapNotNull { it.toDomain() }
                .sortedWith(compareBy({ it.kickoffUtc != null }, { it.kickoffUtc }))
        }
    }

    fun closeTeamSheet() {
        _teamSheet.value = null
        _teamMatches.value = emptyList()
    }

    init {
        // Reload when the favorite club (or its league) changes in My Club.
        viewModelScope.launch {
            ServiceLocator.settingsRepository.favoriteTeamId.drop(1).collect {
                _league.value = Leagues.byId(null)
                loadData()
            }
        }
    }
}

@Composable
fun StandingsScreen(viewModel: StandingsViewModel = viewModel(), initialLeagueId: String? = null) {
    val snapshot by viewModel.snapshot.collectAsState()
    val favoriteTeamId by viewModel.favoriteTeamId.collectAsState()
    val league by viewModel.league.collectAsState()
    val selectedGroup by viewModel.selectedGroup.collectAsState()
    val teamSheet by viewModel.teamSheet.collectAsState()
    val teamMatches by viewModel.teamMatches.collectAsState()
    val refreshing by viewModel.refreshing.collectAsState()
    val lastUpdated by viewModel.lastUpdatedMillis.collectAsState()

    val snap = snapshot
    val hasGroups = snap?.hasMultipleGroups == true

    // Widget deep link: pre-select the league the standings widget points at.
    LaunchedEffect(initialLeagueId) {
        initialLeagueId?.let { viewModel.selectLeague(it) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${league.label} Table", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        text = "Season 2026-27",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (refreshing) {
                    CircularProgressIndicator(modifier = Modifier.width(22.dp).height(22.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = {
                        viewModel.refresh(force = true)
                        viewModel.selectLeague(league.id)
                    }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh now")
                    }
                }
            }
        }

        item {
            id.nextlaga.app.ui.components.LeagueSwitcherBar(
                selectedLeagueId = league.id,
                onSelect = { viewModel.selectLeague(it) },
            )
        }

        if (snap == null || (snap.fullTable.isEmpty() && snap.groups.isEmpty())) {
            item {
                EmptyState("No standings available yet. Refresh to download the league table.")
            }
        } else {
            // Group tabs for multi-group competitions (UCL phases, WC groups).
            if (hasGroups) {
                item {
                    TabRow(selectedTabIndex = selectedGroup.coerceIn(0, snap.groups.size - 1)) {
                        snap.groups.forEachIndexed { index, group ->
                            Tab(
                                selected = selectedGroup == index,
                                onClick = { viewModel.selectGroup(index) },
                                text = {
                                    Text(
                                        group.name,
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                            )
                        }
                    }
                }
            }

            val table = if (hasGroups) {
                snap.groups.getOrNull(selectedGroup.coerceIn(0, snap.groups.size - 1))?.entries.orEmpty()
            } else {
                snap.fullTable
            }

            item {
                SectionHeader("Full table")
                Spacer(Modifier.height(8.dp))
                TableHeader()
            }

            items(table.size) { index ->
                val entry = table[index]
                TableRow(
                    entry = entry,
                    highlighted = entry.team.id == favoriteTeamId,
                    onClick = { viewModel.openTeamSheet(entry.team) },
                )
            }
        }

        item {
            WibNote(
                text = if (lastUpdated > 0) "Last updated ${WibClock.formatLastUpdated(lastUpdated)}. Tap a club for its full schedule."
                else "Positions update shortly after each match ends. Tap a club for its full schedule.",
            )
        }
    }

    teamSheet?.let { team ->
        TeamScheduleSheet(
            team = team,
            matches = teamMatches,
            favoriteTeamId = favoriteTeamId,
            onDismiss = { viewModel.closeTeamSheet() },
        )
    }
}

/** Tap-to-inspect sheet: a club's season across league + cups/continental. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TeamScheduleSheet(
    team: Team,
    matches: List<Match>,
    favoriteTeamId: String?,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ClubBadge(team = team, size = 34.dp)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(team.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Full season — league, cups & Europe",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            if (matches.isEmpty()) {
                item { EmptyState("No matches found for this club yet.") }
            } else {
                val upcoming = matches.filter { !it.isFinished }.take(5)
                val recent = matches.filter { it.isFinished }
                    .sortedByDescending { it.kickoffUtc }
                    .take(5)
                if (upcoming.isNotEmpty()) {
                    item { SectionHeader("Next up") }
                    items(upcoming.size) { i -> MatchRow(upcoming[i], favoriteTeamId) }
                }
                if (recent.isNotEmpty()) {
                    item { SectionHeader("Recent results") }
                    items(recent.size) { i -> MatchRow(recent[i], favoriteTeamId) }
                }
            }
            item { Spacer(Modifier.height(30.dp)) }
        }
    }
}

/** Compact summary of the favorite club: badge, name, rank, points, GD. */
@Composable
private fun FavoriteStrip(entry: StandingsEntry, tableSize: Int) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            ClubBadge(team = entry.team, size = 28.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(entry.team.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "${entry.played} played · W${entry.won} D${entry.drawn} L${entry.lost}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "#${entry.rank}",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(text = "${entry.points} pts", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "GD ${if (entry.goalDifference > 0) "+" else ""}${entry.goalDifference} of $tableSize",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TableHeader() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        HeaderCell("", 8.dp)
        HeaderCell("#", 24.dp)
        HeaderCell("Club", null, Modifier.weight(1f))
        HeaderCell("MP", 26.dp)
        HeaderCell("W", 24.dp)
        HeaderCell("D", 24.dp)
        HeaderCell("L", 24.dp)
        HeaderCell("GD", 32.dp)
        HeaderCell("Pts", 36.dp)
    }
}

@Composable
private fun HeaderCell(text: String, width: androidx.compose.ui.unit.Dp?, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = if (width != null) modifier.width(width) else modifier,
        textAlign = TextAlign.Center,
    )
}

/**
 * Qualification/relegation color for the row's left edge bar: provider hex
 * when present, text-based fallback otherwise (UCL blue, UEL orange, rel. red).
 */
private fun qualificationColor(entry: StandingsEntry): Color {
    entry.qualificationColor?.let { hex ->
        runCatching { android.graphics.Color.parseColor(hex) }.getOrNull()?.let { return Color(it) }
    }
    val q = entry.qualification ?: return Color.Transparent
    return when {
        q.contains("Champions League", ignoreCase = true) || q.contains("UCL", true) -> BrandAccent
        q.contains("Europa", ignoreCase = true) || q.contains("Conference", ignoreCase = true) -> WarningAmber
        q.contains("Relegation", ignoreCase = true) -> LiveRed
        else -> BrandAccent
    }
}

@Composable
private fun TableRow(
    entry: StandingsEntry,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (highlighted) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
        } else {
            androidx.compose.ui.graphics.Color.Transparent
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(vertical = 7.dp)) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Qualification bar — a quiet left-edge mark instead of text noise.
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(18.dp)
                        .background(qualificationColor(entry), RoundedCornerShape(2.dp)),
                )
                Spacer(Modifier.width(5.dp))
                CellText(entry.rank.toString(), 26.dp, FontWeight.SemiBold)
                Spacer(Modifier.width(4.dp))
                ClubBadge(team = entry.team, size = 18.dp)
                Spacer(Modifier.width(7.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = entry.team.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FormDots(entry.form)
                        Spacer(Modifier.width(6.dp))
                        MomentumBadge(entry.momentum, compact = true)
                    }
                }
                CellText(entry.played.toString(), 26.dp)
                CellText(entry.won.toString(), 24.dp)
                CellText(entry.drawn.toString(), 24.dp)
                CellText(entry.lost.toString(), 24.dp)
                CellText(if (entry.goalDifference > 0) "+${entry.goalDifference}" else entry.goalDifference.toString(), 32.dp)
                CellText(entry.points.toString(), 36.dp, FontWeight.SemiBold)
            }
            if (highlighted && entry.qualification != null) {
                Text(
                    text = entry.qualification,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun CellText(text: String, width: androidx.compose.ui.unit.Dp, weight: FontWeight = FontWeight.Normal) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = weight,
        textAlign = TextAlign.Center,
        modifier = Modifier.width(width),
    )
}
