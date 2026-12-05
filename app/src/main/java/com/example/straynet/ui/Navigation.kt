package com.example.straynet.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.straynet.data.StrayRepository
import com.example.straynet.model.FamilyMember
import com.example.straynet.model.StatusCode
import com.example.straynet.ui.screens.*

sealed class Screen(val route: String, val title: String, val icon: ImageVector) {
    object Dashboard : Screen("dashboard", "Pulpit", Icons.Default.Dashboard)
    object Pairing : Screen("pairing", "Parowanie", Icons.Default.QrCodeScanner)
    object Alerts : Screen("alerts", "Komunikaty", Icons.Default.Notifications)
    object WalkieTalkie : Screen("walkie_talkie", "Krótkofalówka", Icons.Default.Radio)
    object SettingsDemo : Screen("settings", "Ustawienia", Icons.Default.Settings)
    object SarRadar : Screen("radar", "Radar SAR", Icons.Default.Radar)
}

@Composable
fun MainNavigationScreen(
    repository: StrayRepository,
    onSendStatus: (StatusCode, Boolean) -> Unit,
    onSendTextMessage: (String) -> Unit,
    onSendPairHello: (String, Int) -> Unit
) {
    var currentScreen by remember { mutableStateOf<Screen>(Screen.Dashboard) }
    var selectedRadarMember by remember { mutableStateOf<FamilyMember?>(null) }

    val navItems = listOf(
        Screen.Dashboard,
        Screen.Pairing,
        Screen.Alerts,
        Screen.WalkieTalkie,
        Screen.SettingsDemo
    )

    Scaffold(
        bottomBar = {
            NavigationBar {
                navItems.forEach { screen ->
                    NavigationBarItem(
                        selected = currentScreen.route == screen.route,
                        onClick = { currentScreen = screen },
                        icon = { Icon(imageVector = screen.icon, contentDescription = screen.title) },
                        label = { Text(screen.title) }
                    )
                }
            }
        }
    ) { innerPadding ->
        Surface(modifier = Modifier.padding(innerPadding)) {
            when (currentScreen) {
                Screen.Dashboard -> {
                    DashboardScreen(
                        repository = repository,
                        onNavigateToRadar = { member ->
                            selectedRadarMember = member
                            currentScreen = Screen.SarRadar
                        },
                        onSendStatus = onSendStatus,
                        onSendTextMessage = onSendTextMessage
                    )
                }
                Screen.Pairing -> {
                    PairingScreen(
                        repository = repository,
                        onSendPairHello = onSendPairHello
                    )
                }
                Screen.Alerts -> {
                    AlertsAndPointsScreen(repository = repository)
                }
                Screen.WalkieTalkie -> {
                    WalkieTalkieBridgeScreen(repository = repository)
                }
                Screen.SettingsDemo -> {
                    SettingsAndDemoScreen(repository = repository)
                }
                Screen.SarRadar -> {
                    SarRadarScreen(
                        member = selectedRadarMember,
                        onBack = { currentScreen = Screen.Dashboard }
                    )
                }
            }
        }
    }
}
