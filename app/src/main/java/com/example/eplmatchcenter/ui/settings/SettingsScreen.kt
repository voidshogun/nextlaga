package com.example.eplmatchcenter.ui.settings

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.eplmatchcenter.BuildConfig
import com.example.eplmatchcenter.ui.common.RefreshableViewModel
import com.example.eplmatchcenter.ui.components.SectionHeader
import com.example.eplmatchcenter.ui.components.WibNote

class SettingsViewModel(application: Application) : RefreshableViewModel(application) {
    override suspend fun loadData() { /* settings read directly from DataStore flows */ }
}

@Composable
fun SettingsScreen(
    onOpenStatus: () -> Unit,
    viewModel: SettingsViewModel = viewModel(),
) {
    val refreshing by viewModel.refreshing.collectAsState()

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
                SectionHeader("Data & sync")
                Spacer(Modifier.height(8.dp))
                SettingRow(
                    icon = { Icon(Icons.Filled.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    title = "Refresh now",
                    subtitle = "Fetch fixtures, favorite club matches and standings.",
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
