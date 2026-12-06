package com.meow.straynet.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.ui.graphics.vector.ImageVector

sealed class Screen(val route: String, val label: String, val icon: ImageVector) {
    data object Dashboard : Screen("dashboard", "Rodzina", Icons.Filled.Groups)
    data object Pairing : Screen("pairing", "Parowanie", Icons.Filled.QrCodeScanner)
    data object Messages : Screen("messages", "Wiadomości", Icons.Filled.ChatBubble)
    data object Alerts : Screen("alerts", "Alerty", Icons.Filled.Warning)
    data object WalkieTalkie : Screen("walkie_talkie", "Krótkofalówka", Icons.Filled.Wifi)
    data object Settings : Screen("settings", "Ustawienia", Icons.Filled.Settings)

    companion object {
        val bottomBarScreens = listOf(Dashboard, Pairing, Messages, Alerts, WalkieTalkie, Settings)
    }
}

object SarRadarRoute {
    const val ROUTE_TEMPLATE = "sar_radar/{signer1}"
    fun routeFor(signer1: Int) = "sar_radar/$signer1"
}
