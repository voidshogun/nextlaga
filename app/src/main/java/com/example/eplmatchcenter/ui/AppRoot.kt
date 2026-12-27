package com.example.eplmatchcenter.ui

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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.eplmatchcenter.ui.dashboard.DashboardScreen
import com.example.eplmatchcenter.ui.favorite.FavoriteClubScreen
import com.example.eplmatchcenter.ui.fixtures.FixturesScreen
import com.example.eplmatchcenter.ui.settings.SettingsScreen
import com.example.eplmatchcenter.ui.standings.StandingsScreen
import com.example.eplmatchcenter.ui.status.ConnectionStatusScreen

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
fun EplMatchCenterApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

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
            startDestination = Routes.DASHBOARD,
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
                StandingsScreen()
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
}
