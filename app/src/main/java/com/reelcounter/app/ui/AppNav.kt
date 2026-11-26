package com.reelcounter.app.ui

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.reelcounter.app.R
import com.reelcounter.app.data.Days
import com.reelcounter.app.ui.diagnostics.DiagnosticsScreen
import com.reelcounter.app.ui.history.DayDetailScreen
import com.reelcounter.app.ui.history.HistoryScreen
import com.reelcounter.app.ui.reports.ReportsScreen
import com.reelcounter.app.ui.settings.SettingsScreen
import com.reelcounter.app.ui.today.TodayScreen

object Routes {
    const val TODAY = "today"
    const val REPORTS = "reports"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val DAY = "day/{day}"
    const val DIAGNOSTICS = "diagnostics"
    fun day(day: String) = "day/$day"
}

private data class Tab(val route: String, @StringRes val label: Int, val icon: ImageVector)

private val TABS = listOf(
    Tab(Routes.TODAY, R.string.ui_nav_today, Icons.Rounded.Today),
    Tab(Routes.REPORTS, R.string.ui_nav_reports, Icons.Rounded.BarChart),
    Tab(Routes.HISTORY, R.string.ui_nav_history, Icons.Rounded.History),
    Tab(Routes.SETTINGS, R.string.ui_nav_settings, Icons.Rounded.Settings),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppNav() {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val destination = backStack?.destination
    val route = destination?.route
    val showBar = route == null || TABS.any { it.route == route }
    val openDay: (String) -> Unit = remember(nav) {
        { day: String -> nav.navigate(Routes.day(day)) { launchSingleTop = true } }
    }

    Scaffold(
        bottomBar = {
            AnimatedVisibility(
                visible = showBar,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                NavigationBar {
                    TABS.forEach { tab ->
                        val selected = destination?.hierarchy?.any { it.route == tab.route } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = { nav.navigateToTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(stringResource(tab.label)) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = Routes.TODAY,
            modifier = Modifier
                .padding(padding)
                .consumeWindowInsets(padding),
        ) {
            composable(Routes.TODAY) { TodayScreen(onOpenDay = openDay) }
            composable(Routes.REPORTS) { ReportsScreen(onOpenDay = openDay) }
            composable(Routes.HISTORY) { HistoryScreen(onOpenDay = openDay) }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onOpenDiagnostics = { nav.navigate(Routes.DIAGNOSTICS) { launchSingleTop = true } },
                )
            }
            composable(Routes.DIAGNOSTICS) { DiagnosticsScreen(onBack = { nav.popBackStack() }) }
            composable(
                route = Routes.DAY,
                arguments = listOf(navArgument("day") { type = NavType.StringType }),
            ) { entry ->
                DayDetailScreen(
                    day = entry.arguments?.getString("day") ?: Days.today(),
                    onBack = { nav.popBackStack() },
                )
            }
        }
    }
}

private fun NavHostController.navigateToTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
