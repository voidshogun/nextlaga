package com.example.eplmatchcenter.ui.status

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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.eplmatchcenter.data.api.ApiClient
import com.example.eplmatchcenter.data.repository.RefreshOutcome
import com.example.eplmatchcenter.di.ServiceLocator
import com.example.eplmatchcenter.domain.time.WibClock
import com.example.eplmatchcenter.ui.common.RefreshableViewModel
import com.example.eplmatchcenter.ui.components.SectionHeader
import com.example.eplmatchcenter.ui.components.WibNote
import com.example.eplmatchcenter.ui.theme.LiveRed
import com.example.eplmatchcenter.ui.theme.WarningAmber

class ConnectionStatusViewModel(application: android.app.Application) : RefreshableViewModel(application) {
    override suspend fun loadData() { /* flows provide all data */ }
}

@Composable
fun ConnectionStatusScreen(
    onBack: () -> Unit,
    viewModel: ConnectionStatusViewModel = viewModel(),
) {
    val outcome by viewModel.lastOutcome.collectAsState()
    val lastUpdated by viewModel.lastUpdatedMillis.collectAsState()
    val refreshing by viewModel.refreshing.collectAsState()
    val online = remember { ServiceLocator.repository.isOnline() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Text("API Status", style = MaterialTheme.typography.headlineSmall)
            }
        }

        item {
            StatusRowCard(
                icon = {
                    Icon(
                        Icons.Filled.Storage,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                },
                title = "Data source",
                body = "Caching proxy at ${ApiClient.BASE_URL} — ESPN public API, no key needed.",
            )
            Spacer(Modifier.height(8.dp))
            StatusRowCard(
                icon = {
                    Icon(
                        if (online) Icons.Filled.Wifi else Icons.Filled.WifiOff,
                        contentDescription = null,
                        tint = if (online) MaterialTheme.colorScheme.primary else WarningAmber,
                    )
                },
                title = "Network",
                body = if (online) "Connected." else "Offline — the app is showing cached data.",
            )
            Spacer(Modifier.height(8.dp))
            StatusRowCard(
                icon = {
                    Icon(Icons.Filled.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                },
                title = "Last successful update",
                body = if (lastUpdated > 0) WibClock.formatLastUpdated(lastUpdated) else "Never — refresh to fetch data.",
            )
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionHeader("Last refresh detail", Modifier.weight(1f))
                if (refreshing) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = { viewModel.refresh(force = true) }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh now")
                    }
                }
            }
        }

        item {
            OutcomeDetail(outcome)
        }

        item {
            WibNote(
                "Live scores are provided in real time via the ESPN caching proxy — in-play scores " +
                    "and match clocks update automatically. When the proxy or network is unreachable, " +
                    "the app shows the last cached data with its true WIB timestamp.",
            )
        }
    }
}

@Composable
private fun StatusRowCard(icon: @Composable () -> Unit, title: String, body: String) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            icon()
            Spacer(Modifier.width(12.dp))
            Column {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun OutcomeDetail(outcome: RefreshOutcome?) {
    if (outcome == null) {
        WibNote("No refresh has been attempted yet.")
        return
    }
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            if (outcome.apiKeyMissing) {
                Text("Refresh skipped: no API key configured.", color = LiveRed)
                return@Column
            }
            outcome.endpoints.forEach { endpoint ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (endpoint.ok) Icons.Filled.CheckCircle else Icons.Filled.Error,
                        contentDescription = null,
                        tint = if (endpoint.ok) MaterialTheme.colorScheme.primary else LiveRed,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = endpoint.endpoint,
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = FontFamily.Monospace,
                        )
                        val detail = buildString {
                            endpoint.httpCode?.let { append("HTTP $it") }
                            endpoint.message?.let {
                                if (isNotEmpty()) append(if (isNotEmpty()) " · " else "")
                                append(it)
                            }
                            if (isEmpty()) append("OK")
                        }
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            WibNote("Attempted at ${WibClock.formatLastUpdated(outcome.fetchedAtMillis)}.")
        }
    }
}
