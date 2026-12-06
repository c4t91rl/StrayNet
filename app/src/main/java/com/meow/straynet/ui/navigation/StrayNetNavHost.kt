package com.meow.straynet.ui.navigation

import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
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

@Composable
private fun StrayNetBottomBar(navController: NavHostController) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    NavigationBar {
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
                icon = { Icon(screen.icon, contentDescription = screen.label) },
                label = { Text(screen.label) },
            )
        }
    }
}
