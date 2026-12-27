package id.nextlaga.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import id.nextlaga.app.di.ServiceLocator
import id.nextlaga.app.domain.model.Leagues
import id.nextlaga.app.domain.model.Match
import id.nextlaga.app.domain.model.toDomain
import id.nextlaga.app.ui.components.MatchdayPosterSheet
import id.nextlaga.app.ui.screens.DashboardScreen
import id.nextlaga.app.ui.screens.FavoriteClubScreen
import id.nextlaga.app.ui.screens.FixturesScreen
import id.nextlaga.app.ui.screens.SettingsScreen
import id.nextlaga.app.ui.screens.StandingsScreen
import id.nextlaga.app.ui.screens.ConnectionStatusScreen

object Routes {
    const val DASHBOARD = "dashboard"
    const val FIXTURES = "fixtures"
    const val STANDINGS = "standings"
    const val FAVORITE = "favorite"
    const val SETTINGS = "settings"
    const val STATUS = "status"
}

private data class BottomDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
)

private val bottomDestinations = listOf(
    BottomDestination(Routes.DASHBOARD, "Home", Icons.Outlined.Home, Icons.Filled.Home),
    BottomDestination(Routes.FIXTURES, "Fixtures", Icons.Outlined.CalendarMonth, Icons.Filled.CalendarMonth),
    BottomDestination(Routes.STANDINGS, "Table", Icons.Outlined.EmojiEvents, Icons.Filled.EmojiEvents),
    BottomDestination(Routes.FAVORITE, "My Club", Icons.Outlined.Star, Icons.Filled.Star),
    BottomDestination(Routes.SETTINGS, "Settings", Icons.Outlined.Settings, Icons.Filled.Settings),
)

@Composable
fun NextLagaApp(openPosterEventId: String? = null, standingsLeagueId: String? = null) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    // Widget deep link: open the MatchdayPosterSheet for the shared event.
    var posterMatch by remember { mutableStateOf<Match?>(null) }
    LaunchedEffect(openPosterEventId) {
        if (openPosterEventId != null) posterMatch = findPosterMatch(openPosterEventId)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (currentRoute != Routes.STATUS) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    bottomDestinations.forEach { destination ->
                        val selected = currentRoute == destination.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                // Home is the start destination — always show the
                                // fresh Match Center. Tapping the active tab is a
                                // no-op, and saved tab state is only restored for
                                // the other tabs (restoring on Home could land on
                                // a previously saved tab's screen instead).
                                if (selected) return@NavigationBarItem
                                navController.navigate(destination.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = destination.route != Routes.DASHBOARD
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selected) destination.selectedIcon else destination.icon,
                                    contentDescription = destination.label,
                                )
                            },
                            label = { Text(destination.label) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = if (standingsLeagueId != null) Routes.STANDINGS else Routes.DASHBOARD,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(Routes.DASHBOARD) {
                DashboardScreen(
                    onSeeAllFixtures = { navController.navigate(Routes.FIXTURES) },
                    onOpenStatus = { navController.navigate(Routes.STATUS) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                )
            }
            composable(Routes.FIXTURES) {
                FixturesScreen()
            }
            composable(Routes.STANDINGS) {
                StandingsScreen(initialLeagueId = standingsLeagueId)
            }
            composable(Routes.FAVORITE) {
                FavoriteClubScreen()
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(onOpenStatus = { navController.navigate(Routes.STATUS) })
            }
            composable(Routes.STATUS) {
                ConnectionStatusScreen(onBack = { navController.popBackStack() })
            }
        }
    }

    posterMatch?.let { match ->
        MatchdayPosterSheet(match = match, onDismiss = { posterMatch = null })
    }
}

/**
 * Locates the poster event in the local caches (favorite feed, combined
 * multi-league feed, then every league's today/full-schedule caches) so the
 * widget's share deep link can open the sheet without a network round-trip.
 */
private suspend fun findPosterMatch(eventId: String): Match? {
    val gameId = "espn-$eventId"
    val repository = ServiceLocator.repository

    val quick = listOf(
        repository.cachedFavoriteMatches()?.matches.orEmpty(),
        repository.cachedMultiToday()?.matches.orEmpty(),
    )
    quick.firstNotNullOfOrNull { cache -> cache.firstOrNull { it.toDomain()?.gameId == gameId }?.toDomain() }
        ?.let { return it }

    for (league in Leagues.ALL) {
        repository.cachedTodayWindow(league.id)?.matches.orEmpty()
            .firstOrNull { it.toDomain()?.gameId == gameId }?.toDomain()?.let { return it }
        repository.cachedFullSchedule(league.id)?.envelope?.matches.orEmpty()
            .firstOrNull { it.toDomain()?.gameId == gameId }?.toDomain()?.let { return it }
    }
    return null
}
