package com.meow.straynet.ui.alerts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.meow.straynet.protocol.StatusCode
import com.meow.straynet.ui.CatLanguage
import com.meow.straynet.ui.rememberApp
import com.meow.straynet.ui.theme.SafeGreen

@Composable
fun AlertsAndPointsScreen() {
    val app = rememberApp()
    val viewModel: AlertsViewModel = viewModel(factory = AlertsViewModel.factory(app))

    val officialAlerts by viewModel.officialAlerts.collectAsStateWithLifecycle()
    val points by viewModel.points.collectAsStateWithLifecycle()
    val catModeOn by viewModel.meowProtocolUnlocked.collectAsStateWithLifecycle()

    LazyColumn(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Dodaj punkt jednym kliknięciem", style = MaterialTheme.typography.titleMedium) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(onClick = { viewModel.reportPoint(StatusCode.PUNKT_WODA) }, label = { Text("Woda") })
                AssistChip(onClick = { viewModel.reportPoint(StatusCode.SCHRON_OTWARTY) }, label = { Text("Schron") })
                AssistChip(onClick = { viewModel.reportPoint(StatusCode.DROGA_ZABLOKOWANA) }, label = { Text("Blokada") })
            }
        }

        item { Text("Komunikaty sztabu kryzysowego", style = MaterialTheme.typography.titleMedium) }
        items(officialAlerts) { alert ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Row {
                        Icon(Icons.Filled.Verified, contentDescription = null, tint = SafeGreen)
                        Text(" ZWERYFIKOWANO: SZTAB KRYZYSOWY")
                    }
                    Text(
                        "Status: " + runCatching {
                            CatLanguage.label(StatusCode.fromNibble(alert.statusCode), catModeOn)
                        }.getOrDefault("?")
                    )
                }
            }
        }

        item { Text("Punkty i zagrożenia", style = MaterialTheme.typography.titleMedium) }
        items(points) { point ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        runCatching { CatLanguage.label(StatusCode.valueOf(point.label), catModeOn) }.getOrDefault(point.label)
                    )
                    Text("Zgłoszone przez: %04x".format(point.reporterSigner1))
                }
            }
        }
    }
}
