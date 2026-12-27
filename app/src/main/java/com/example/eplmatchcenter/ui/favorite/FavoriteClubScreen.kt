package com.example.eplmatchcenter.ui.favorite

import android.app.Application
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.eplmatchcenter.data.preferences.DEFAULT_FAVORITE_TEAM_ID
import com.example.eplmatchcenter.di.ServiceLocator
import com.example.eplmatchcenter.domain.model.FavoriteClubSnapshot
import com.example.eplmatchcenter.domain.model.Leagues
import com.example.eplmatchcenter.domain.model.Team
import com.example.eplmatchcenter.domain.time.WibClock
import com.example.eplmatchcenter.ui.common.RefreshableViewModel
import com.example.eplmatchcenter.ui.components.ClubBadge
import com.example.eplmatchcenter.ui.components.statusLabel
import com.example.eplmatchcenter.ui.components.statusLabel
import com.example.eplmatchcenter.ui.components.EmptyState
import com.example.eplmatchcenter.ui.components.MatchRow
import com.example.eplmatchcenter.ui.components.SectionHeader
import com.example.eplmatchcenter.ui.components.WibNote
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class FavoriteClubViewModel(application: Application) : RefreshableViewModel(application) {

    private val _clubs = MutableStateFlow<List<Team>>(emptyList())
    val clubs = _clubs.asStateFlow()

    private val _loadingClubs = MutableStateFlow(false)
    val loadingClubs = _loadingClubs.asStateFlow()

    private val _selectedTeamId = MutableStateFlow<String>(DEFAULT_FAVORITE_TEAM_ID)
    val selectedTeamId = _selectedTeamId.asStateFlow()

    private val _selectedLeagueId = MutableStateFlow<String>(Leagues.DEFAULT_ID)
    val selectedLeagueId = _selectedLeagueId.asStateFlow()

    private val _favorite = MutableStateFlow<FavoriteClubSnapshot?>(null)
    val favorite = _favorite.asStateFlow()

    override suspend fun loadData() {
        _selectedTeamId.value = useCases.clubs.favoriteTeamId()
        _selectedLeagueId.value = Leagues.byId(ServiceLocator.settingsRepository.favoriteTeamLeagueId.first()).id
        _favorite.value = useCases.favorite()
        loadClubs()
    }

    private suspend fun loadClubs() {
        val leagueId = _selectedLeagueId.value
        _loadingClubs.value = true
        try {
            var list = useCases.clubs(leagueId) // cached standings rows, offline-safe
            if (list.isEmpty()) {
                // First browse of this league: fetch its table live.
                list = ServiceLocator.repository.clubsForLeague(leagueId)
            }
            if (leagueId == _selectedLeagueId.value) _clubs.value = list
        } finally {
            _loadingClubs.value = false
        }
    }

    /** Shows the clubs of a different league without changing the favorite. */
    fun selectLeague(leagueId: String) {
        if (leagueId == _selectedLeagueId.value) return
        _selectedLeagueId.value = leagueId
        viewModelScope.launch { loadClubs() }
    }

    fun selectClub(team: Team) {
        if (team.id == _selectedTeamId.value) return
        viewModelScope.launch {
            ServiceLocator.settingsRepository.setFavoriteTeam(team.id, team.name, _selectedLeagueId.value)
            _selectedTeamId.value = team.id
            // Pull fresh data for the new favorite and update widgets.
            refresh(force = true)
        }
    }
}

@Composable
fun FavoriteClubScreen(viewModel: FavoriteClubViewModel = viewModel()) {
    val clubs by viewModel.clubs.collectAsState()
    val loadingClubs by viewModel.loadingClubs.collectAsState()
    val selectedTeamId by viewModel.selectedTeamId.collectAsState()
    val selectedLeagueId by viewModel.selectedLeagueId.collectAsState()
    val favorite by viewModel.favorite.collectAsState()
    val refreshing by viewModel.refreshing.collectAsState()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("My Club", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        text = "Fixtures, countdown and table focus follow your club.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (refreshing || loadingClubs) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = { viewModel.refresh(force = true) }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh now")
                    }
                }
            }
        }

        val favoriteSnapshot = favorite
        if (favoriteSnapshot != null) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ClubBadge(
                                team = Team(
                                    id = favoriteSnapshot.teamId,
                                    name = favoriteSnapshot.teamName,
                                    abbreviation = favoriteSnapshot.teamName.take(3).uppercase(),
                                ),
                                size = 30.dp,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = favoriteSnapshot.teamName,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "YOUR CLUB",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        val next = favoriteSnapshot.nextMatch
                        if (next != null) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = when {
                                    next.isLive && next.hasScore ->
                                        "Live now: ${next.homeTeam.abbreviation} " +
                                            "${next.homeScore}–${next.awayScore} ${next.awayTeam.abbreviation}" +
                                            " · ${statusLabel(next)}"
                                    next.isLive ->
                                        "Live now: ${next.homeTeam.abbreviation} vs ${next.awayTeam.abbreviation}" +
                                            " · ${statusLabel(next)}"
                                    else ->
                                        "Next: ${next.homeTeam.abbreviation} vs ${next.awayTeam.abbreviation} · " +
                                            (next.kickoffUtc?.let { WibClock.formatKickoff(it) } ?: "kick-off TBC")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (next.isLive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            favoriteSnapshot.matchdayLabel?.let {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = it,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            item {
                Column {
                    SectionHeader("Upcoming fixtures")
                    Spacer(Modifier.height(8.dp))
                    // Next match first, then the rest of the season fetch.
                    val upcomingRows = listOfNotNull(favoriteSnapshot.nextMatch) + favoriteSnapshot.upcoming
                    if (upcomingRows.isEmpty()) {
                        EmptyState("Upcoming fixtures appear after the first refresh. Tap refresh.")
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            upcomingRows.forEach { match ->
                                MatchRow(
                                    match = match,
                                    favoriteTeamId = favoriteSnapshot.teamId,
                                    dateLabel = match.kickoffUtc?.let { WibClock.formatWibDate(it) },
                                )
                            }
                        }
                    }
                }
            }

            item {
                Column {
                    SectionHeader("Recent results")
                    Spacer(Modifier.height(8.dp))
                    if (favoriteSnapshot.recent.isEmpty()) {
                        EmptyState("Recent results appear once matches finish.")
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            favoriteSnapshot.recent.forEach { match ->
                                MatchRow(
                                    match = match,
                                    favoriteTeamId = favoriteSnapshot.teamId,
                                    dateLabel = match.kickoffUtc?.let { WibClock.formatWibDate(it) },
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            SectionHeader("League")
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Leagues.ALL.size) { index ->
                    val league = Leagues.ALL[index]
                    val selected = league.id == selectedLeagueId
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                        onClick = { viewModel.selectLeague(league.id) },
                    ) {
                        Text(
                            text = league.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }

        item {
            SectionHeader("${Leagues.byId(selectedLeagueId).label} clubs")
            Spacer(Modifier.height(4.dp))
        }

        if (clubs.isEmpty()) {
            item {
                EmptyState(
                    if (loadingClubs) "Loading clubs…" else
                        "Club list loads after the first successful refresh (uses the league table). Tap refresh.",
                )
            }
        } else {
            items(clubs.size) { index ->
                val club = clubs[index]
                val selected = club.id == selectedTeamId
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                    else MaterialTheme.colorScheme.surface,
                    onClick = { viewModel.selectClub(club) },
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ClubBadge(team = club, size = 30.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = club.name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        if (selected) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = "Selected",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }

        item {
            WibNote("Changing your club refreshes fixtures, countdown and standings highlights for that team.")
        }
    }
}
