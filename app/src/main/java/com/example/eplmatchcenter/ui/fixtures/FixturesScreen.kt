package com.example.eplmatchcenter.ui.fixtures

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.eplmatchcenter.di.ServiceLocator
import com.example.eplmatchcenter.domain.model.FixturesSnapshot
import com.example.eplmatchcenter.domain.time.WibClock
import com.example.eplmatchcenter.ui.common.RefreshableViewModel
import com.example.eplmatchcenter.ui.components.EmptyState
import com.example.eplmatchcenter.ui.components.MatchRow
import com.example.eplmatchcenter.ui.components.SectionHeader
import com.example.eplmatchcenter.ui.components.WibNote
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class FixturesViewModel(application: Application) : RefreshableViewModel(application) {

    private val _snapshot = MutableStateFlow(FixturesSnapshot(emptyList(), null, false))
    val snapshot = _snapshot.asStateFlow()

    private val _favoriteTeamId = MutableStateFlow<String?>(null)
    val favoriteTeamId = _favoriteTeamId.asStateFlow()

    override suspend fun loadData() {
        _snapshot.value = useCases.today()
        _favoriteTeamId.value = ServiceLocator.settingsRepository.favoriteTeamId.first()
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
fun FixturesScreen(viewModel: FixturesViewModel = viewModel()) {
    val snapshot by viewModel.snapshot.collectAsState()
    val favoriteTeamId by viewModel.favoriteTeamId.collectAsState()
    val refreshing by viewModel.refreshing.collectAsState()
    val lastUpdated by viewModel.lastUpdatedMillis.collectAsState()

    val today = remember { WibClock.wibToday() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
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
                    IconButton(onClick = { viewModel.refresh(force = true) }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh now")
                    }
                }
            }
        }

        if (!snapshot.isEmpty) {
            item {
                val live = snapshot.matches.filter { it.isLive }
                if (live.isNotEmpty()) {
                    Column {
                        SectionHeader("In play")
                        Spacer(Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            live.forEach { MatchRow(it, favoriteTeamId) }
                        }
                    }
                }
            }
        }

        item {
            SectionHeader("All fixtures today")
            Spacer(Modifier.height(8.dp))
        }

        if (snapshot.isEmpty) {
            item {
                EmptyState("No fixtures are scheduled for today (WIB).")
            }
        } else {
            items(snapshot.matches.size) { index ->
                MatchRow(snapshot.matches[index], favoriteTeamId)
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
