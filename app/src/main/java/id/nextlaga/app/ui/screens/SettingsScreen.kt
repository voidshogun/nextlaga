package id.nextlaga.app.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import id.nextlaga.app.BuildConfig
import id.nextlaga.app.data.preferences.SettingsRepository
import id.nextlaga.app.di.ServiceLocator
import id.nextlaga.app.domain.model.Leagues
import id.nextlaga.app.ui.common.RefreshableViewModel
import id.nextlaga.app.ui.components.SectionHeader
import id.nextlaga.app.ui.components.WibNote
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class SettingsViewModel(application: Application) : RefreshableViewModel(application) {
    override suspend fun loadData() { /* settings read directly from DataStore flows */ }

    fun setSpoilerFree(enabled: Boolean) {
        viewModelScope.launch { ServiceLocator.settingsRepository.setSpoilerFreeMode(enabled) }
    }

    fun toggleFollowedLeague(leagueId: String) {
        viewModelScope.launch {
            val settings = ServiceLocator.settingsRepository
            val current = settings.followedLeagueIds.first().toMutableSet()
            if (leagueId in current) {
                // Never unfollow the last league — the feeds need at least one.
                if (current.size <= 1) return@launch
                current.remove(leagueId)
            } else {
                current.add(leagueId)
            }
            settings.setFollowedLeagues(current)
        }
    }
}

@Composable
fun SettingsScreen(
    onOpenStatus: () -> Unit,
    viewModel: SettingsViewModel = viewModel(),
) {
    val refreshing by viewModel.refreshing.collectAsState()
    val spoilerFree = ServiceLocator.settingsRepository.spoilerFreeMode
        .collectAsState(initial = false).value
    val followedLeagues = ServiceLocator.settingsRepository.followedLeagueIds
        .collectAsState(initial = Leagues.DEFAULT_FOLLOWED).value

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text("Settings", style = MaterialTheme.typography.headlineSmall)
        }

        item {
            Column {
                SectionHeader("Data source")
                Spacer(Modifier.height(8.dp))
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SettingRowInline(
                            icon = { Icon(Icons.Filled.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                            title = "Caching proxy",
                            subtitle = BuildConfig.PROXY_BASE_URL,
                        )
                        SettingRowInline(
                            icon = { Icon(Icons.Filled.Public, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                            title = "Upstream",
                            subtitle = "ESPN public soccer API — real-time live scores and clocks, no API key or plan required.",
                        )
                    }
                }
            }
        }

        item {
            Column {
                SectionHeader("Leagues you follow")
                Spacer(Modifier.height(8.dp))
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        Text(
                            text = "Today & Upcoming aggregate matches across these competitions.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(10.dp))
                        val categories = Leagues.ALL.groupBy { it.category }
                        categories.forEach { (category, leagues) ->
                            Text(
                                text = category.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 6.dp, bottom = 4.dp),
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                leagues.forEach { league ->
                                    val selected = league.id in followedLeagues
                                    Surface(
                                        onClick = { viewModel.toggleFollowedLeague(league.id) },
                                        shape = RoundedCornerShape(50),
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                    ) {
                                        Text(
                                            text = league.shortCode,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Column {
                SectionHeader("Anti-spoiler")
                Spacer(Modifier.height(8.dp))
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.VisibilityOff, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Spoiler-free mode", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = "Hide scores of live and just-finished matches that kick off between 00:00 and 06:30 WIB until you tap to reveal.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(checked = spoilerFree, onCheckedChange = { viewModel.setSpoilerFree(it) })
                    }
                }
            }
        }

        item {
            Column {
                SectionHeader("Data & sync")
                Spacer(Modifier.height(8.dp))
                SettingRow(
                    icon = { Icon(Icons.Filled.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    title = if (refreshing) "Refreshing…" else "Refresh now",
                    subtitle = "Fetch today's multi-league window, favorite club matches and standings.",
                    onClick = { viewModel.refresh(force = true) },
                )
                Spacer(Modifier.height(8.dp))
                SettingRow(
                    icon = { Icon(Icons.Filled.NetworkCheck, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    title = "Connection status",
                    subtitle = "Endpoint results and errors.",
                    onClick = onOpenStatus,
                )
            }
        }

        item {
            Column {
                SectionHeader("About")
                Spacer(Modifier.height(8.dp))
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SettingRowInline(
                            icon = { Icon(Icons.Filled.Public, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                            title = "Timezone",
                            subtitle = "All times are shown in Asia/Jakarta (WIB, UTC+7).",
                        )
                        SettingRowInline(
                            icon = { Icon(Icons.Filled.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                            title = "Background refresh",
                            subtitle = "Data refreshes at least every 15 minutes while scheduled. Android may defer background work to save battery — manual refresh is always available.",
                        )
                        SettingRowInline(
                            icon = { Icon(Icons.Filled.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                            title = "Version",
                            subtitle = "NextLaga ${BuildConfig.VERSION_NAME}",
                        )
                    }
                }
            }
        }

        item {
            WibNote(
                text = "Leagues and data come from the NextLaga caching proxy (ESPN public API).",
            )
        }
    }
}

@Composable
private fun SettingRow(icon: @Composable () -> Unit, title: String, subtitle: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            icon()
            Spacer(Modifier.width(12.dp))
            Column {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SettingRowInline(icon: @Composable () -> Unit, title: String, subtitle: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        icon()
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
