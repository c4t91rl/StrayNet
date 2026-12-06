package com.meow.straynet.ui.walkietalkie

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.meow.straynet.ui.rememberApp

@Composable
fun WalkieTalkieBridgeScreen() {
    val app = rememberApp()
    val viewModel: WalkieTalkieViewModel = viewModel(factory = WalkieTalkieViewModel.factory(app))
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lastResult by viewModel.lastResult.collectAsStateWithLifecycle()
    val continuousRelayActive by viewModel.continuousRelayActive.collectAsStateWithLifecycle()
    val continuousRelayCount by viewModel.continuousRelayCount.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Most Krótkofalówkowy (FSK)", style = MaterialTheme.typography.headlineSmall)
        Text("Przyłóż głośnik telefonu do mikrofonu krótkofalówki PMR446.")

        Button(
            onClick = viewModel::playLastPacket,
            enabled = state == BridgeState.IDLE,
            modifier = Modifier.padding(top = 24.dp),
        ) { Text("Nadaj ostatni pakiet dźwiękiem (FSK)") }

        Button(
            onClick = viewModel::startListening,
            enabled = state == BridgeState.IDLE,
            modifier = Modifier.padding(top = 12.dp),
        ) { Text("Nasłuchuj z krótkofalówki") }

        // Item 13: dla stacjonarnego telefonu pełniącego rolę przekaźnika dalekiego zasięgu —
        // nasłuchuje w pętli i wstrzykuje każdą poprawną ramkę do mesh, bez ręcznego powtarzania.
        Button(
            onClick = viewModel::toggleContinuousRelay,
            enabled = state == BridgeState.IDLE || state == BridgeState.RELAYING,
            modifier = Modifier.padding(top = 12.dp),
        ) { Text(if (continuousRelayActive) "Zatrzymaj tryb ciągłego przekaźnika" else "Uruchom tryb ciągłego przekaźnika") }

        when (state) {
            BridgeState.PLAYING -> Text("Nadawanie…", modifier = Modifier.padding(top = 16.dp))
            BridgeState.LISTENING -> Text("Nasłuchiwanie…", modifier = Modifier.padding(top = 16.dp))
            BridgeState.RELAYING -> Text(
                "🔁 Tryb ciągłego przekaźnika aktywny — odebrano i przekazano: $continuousRelayCount",
                modifier = Modifier.padding(top = 16.dp),
            )
            BridgeState.IDLE -> Unit
        }
        lastResult?.let { Text(it, modifier = Modifier.padding(top = 16.dp)) }
    }
}
