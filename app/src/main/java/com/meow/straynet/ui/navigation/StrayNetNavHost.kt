package com.meow.straynet.ui.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.size
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.meow.straynet.ui.alerts.AlertsAndPointsScreen
import com.meow.straynet.ui.dashboard.DashboardScreen
import com.meow.straynet.ui.messages.MessagesScreen
import com.meow.straynet.ui.pairing.PairingScreen
import com.meow.straynet.ui.radar.SarRadarScreen
import com.meow.straynet.ui.settings.SettingsAndDemoScreen
import com.meow.straynet.ui.walkietalkie.WalkieTalkieBridgeScreen

@Composable
fun StrayNetNavHost(navController: NavHostController = rememberNavController()) {
    Scaffold(bottomBar = { StrayNetBottomBar(navController) }) { padding ->
        NavHost(
            navController = navController,
            startDestination = Screen.Dashboard.route,
            modifier = Modifier.padding(padding),
        ) {
            composable(Screen.Dashboard.route) {
                DashboardScreen(onOpenRadar = { signer1 -> navController.navigate(SarRadarRoute.routeFor(signer1)) })
            }
            composable(Screen.Pairing.route) { PairingScreen() }
            composable(Screen.Messages.route) { MessagesScreen() }
            composable(Screen.Alerts.route) { AlertsAndPointsScreen() }
            composable(Screen.WalkieTalkie.route) { WalkieTalkieBridgeScreen() }
            composable(Screen.Settings.route) { SettingsAndDemoScreen() }
            composable(SarRadarRoute.ROUTE_TEMPLATE) { backStackEntry ->
                val signer1 = backStackEntry.arguments?.getString("signer1")?.toIntOrNull() ?: 0
                SarRadarScreen(signer1 = signer1)
            }
        }
    }
}

// BUGFIX ("ikony na dole za duże, tekst się brzydko zawijał"): the default Material3
// NavigationBarItem sizes everything for 3-5 tabs. With 6 tabs and Polish labels as long as
// "Krótkofalówka"/"Wiadomości", each item only gets ~60-70dp of width on a normal phone — the
// stock 24dp icon plus an always-visible label under every single tab left no room and wrapped
// onto two cramped, ugly lines. Two changes fix this together:
//  1. A smaller, fixed icon size instead of the default 24dp.
//  2. Only the *selected* tab shows its label (alwaysShowLabel = false) — a standard, compact
//     Material pattern for bars with many destinations — with a one-line/ellipsis label as a
//     safety net for the rare case a label still doesn't fit even alone.
private val BottomBarIconSize = 22.dp

@Composable
private fun StrayNetBottomBar(navController: NavHostController) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    NavigationBar(tonalElevation = 3.dp) {
        Screen.bottomBarScreens.forEach { screen ->
            val selected = currentDestination?.hierarchy?.any { it.route == screen.route } == true
            NavigationBarItem(
                selected = selected,
                onClick = {
                    navController.navigate(screen.route) {
                        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                icon = {
                    Icon(
                        screen.icon,
                        contentDescription = screen.label,
                        modifier = Modifier.size(BottomBarIconSize),
                    )
                },
                label = {
                    Text(
                        screen.label,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                },
                alwaysShowLabel = false,
            )
        }
    }
}
