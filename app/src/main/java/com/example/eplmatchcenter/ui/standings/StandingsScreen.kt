package com.example.eplmatchcenter.ui.standings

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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.eplmatchcenter.di.ServiceLocator
import com.example.eplmatchcenter.domain.model.Leagues
import com.example.eplmatchcenter.domain.model.StandingsEntry
import com.example.eplmatchcenter.domain.model.StandingsSnapshot
import com.example.eplmatchcenter.domain.model.Team
import com.example.eplmatchcenter.domain.time.WibClock
import com.example.eplmatchcenter.ui.common.RefreshableViewModel
import com.example.eplmatchcenter.ui.components.ClubBadge
import com.example.eplmatchcenter.ui.components.EmptyState
import com.example.eplmatchcenter.ui.components.SectionHeader
import com.example.eplmatchcenter.ui.components.WibNote
import com.example.eplmatchcenter.ui.theme.BrandAccent
import com.example.eplmatchcenter.ui.theme.LiveRed
import com.example.eplmatchcenter.ui.theme.WarningAmber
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

    private val _league = MutableStateFlow(Leagues.byId(null))
    val league = _league.asStateFlow()

    override suspend fun loadData() {
        _snapshot.value = useCases.standings()
        _favoriteTeamId.value = ServiceLocator.settingsRepository.favoriteTeamId.first()
        _league.value = Leagues.byId(ServiceLocator.settingsRepository.favoriteTeamLeagueId.first())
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
fun StandingsScreen(viewModel: StandingsViewModel = viewModel()) {
    val snapshot by viewModel.snapshot.collectAsState()
    val favoriteTeamId by viewModel.favoriteTeamId.collectAsState()
    val league by viewModel.league.collectAsState()
    val refreshing by viewModel.refreshing.collectAsState()
    val lastUpdated by viewModel.lastUpdatedMillis.collectAsState()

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
                    IconButton(onClick = { viewModel.refresh(force = true) }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh now")
                    }
                }
            }
        }

        val snap = snapshot
        if (snap == null || snap.fullTable.isEmpty()) {
            item {
                EmptyState("No standings available yet. Refresh to download the league table.")
            }
        } else {
            snap.favoriteEntry?.let { entry ->
                item { FavoriteStrip(entry, snap.fullTable.size) }
            }

            item {
                SectionHeader("Full table")
                Spacer(Modifier.height(8.dp))
                TableHeader()
            }

            items(snap.fullTable.size) { index ->
                val entry = snap.fullTable[index]
                TableRow(
                    entry = entry,
                    highlighted = entry.team.id == favoriteTeamId,
                )
            }
        }

        item {
            WibNote(
                text = if (lastUpdated > 0) "Last updated ${WibClock.formatLastUpdated(lastUpdated)}." else "Positions update shortly after each match ends.",
            )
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
        HeaderCell("#", 26.dp)
        HeaderCell("Club", null, Modifier.weight(1f))
        HeaderCell("P", 26.dp)
        HeaderCell("W", 26.dp)
        HeaderCell("D", 26.dp)
        HeaderCell("L", 26.dp)
        HeaderCell("GD", 34.dp)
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

/** Qualification/relegation color for the row's left edge bar. */
private fun qualificationColor(qualification: String?) = when {
    qualification == null -> androidx.compose.ui.graphics.Color.Transparent
    qualification.contains("Champions League", ignoreCase = true) -> BrandAccent
    qualification.contains("Europa", ignoreCase = true) -> WarningAmber
    qualification.contains("Relegation", ignoreCase = true) -> LiveRed
    else -> BrandAccent
}

@Composable
private fun TableRow(
    entry: StandingsEntry,
    highlighted: Boolean,
) {
    Surface(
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
                        .background(
                            qualificationColor(entry.qualification),
                            RoundedCornerShape(2.dp),
                        ),
                )
                Spacer(Modifier.width(5.dp))
                CellText(entry.rank.toString(), 26.dp, FontWeight.SemiBold)
                Spacer(Modifier.width(4.dp))
                ClubBadge(team = entry.team, size = 18.dp)
                Spacer(Modifier.width(7.dp))
                Text(
                    text = entry.team.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                CellText(entry.played.toString(), 26.dp)
                CellText(entry.won.toString(), 26.dp)
                CellText(entry.drawn.toString(), 26.dp)
                CellText(entry.lost.toString(), 26.dp)
                CellText(if (entry.goalDifference > 0) "+${entry.goalDifference}" else entry.goalDifference.toString(), 34.dp)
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
