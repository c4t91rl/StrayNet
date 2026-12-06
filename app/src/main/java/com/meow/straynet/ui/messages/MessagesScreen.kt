package com.meow.straynet.ui.messages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.meow.straynet.ui.rememberApp
import com.meow.straynet.ui.theme.AlertRed
import com.meow.straynet.ui.theme.SafeGreen

/**
 * Dedicated "Wiadomości" tab (spec extension): switches between the shared-family group thread
 * and a private 1-to-1 thread per contact, instead of everything being mixed together on the
 * Dashboard. Each sent bubble shows its real delivery state (📡 wysłano / ✅ odebrane) so
 * "czy wiadomości się potwierdzają" has one obvious place to check.
 */
@Composable
fun MessagesScreen() {
    val app = rememberApp()
    val viewModel: MessagesViewModel = viewModel(factory = MessagesViewModel.factory(app))

    val familyMembers by viewModel.familyMembers.collectAsStateWithLifecycle()
    val dmCapableSigners by viewModel.dmCapableSigners.collectAsStateWithLifecycle()
    val selectedThread by viewModel.selectedThread.collectAsStateWithLifecycle()
    val messages by viewModel.threadMessages.collectAsStateWithLifecycle()

    var text by remember { mutableStateOf("") }
    val byteLength = text.toByteArray(Charsets.UTF_8).size
    val overLimit = byteLength > viewModel.maxMessageBytes
    val canSendToSelected = selectedThread == null || dmCapableSigners.contains(selectedThread)

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("Wiadomości", style = MaterialTheme.typography.titleMedium)

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        ) {
            item {
                FilterChip(
                    selected = selectedThread == null,
                    onClick = { viewModel.selectThread(null) },
                    label = { Text("Grupa") },
                )
            }
            items(familyMembers, key = { it.signer1 }) { member ->
                val canDm = dmCapableSigners.contains(member.signer1)
                FilterChip(
                    selected = selectedThread == member.signer1,
                    onClick = { viewModel.selectThread(member.signer1) },
                    leadingIcon = if (canDm) {
                        { Icon(Icons.Filled.Lock, contentDescription = null) }
                    } else null,
                    label = { Text(member.displayName) },
                )
            }
        }

        if (selectedThread != null && !canSendToSelected) {
            Text(
                "Brak klucza prywatnej wiadomości dla tej osoby — poproś ją o ponowne zeskanowanie " +
                    "kodu QR w zakładce „Parowanie”, dopiero wtedy będzie można pisać prywatnie.",
                color = AlertRed,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (messages.isEmpty()) {
                item {
                    Text(
                        "Brak wiadomości w tym wątku.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(messages, key = { it.id }) { message -> ChatBubble(message) }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.weight(1f),
                label = { Text("Wiadomość") },
                isError = overLimit,
            )
            Button(
                onClick = {
                    viewModel.send(text)
                    text = ""
                },
                enabled = text.isNotBlank() && !overLimit && canSendToSelected,
            ) {
                Text("Wyślij")
            }
        }
        Text(
            "$byteLength/${viewModel.maxMessageBytes} B",
            style = MaterialTheme.typography.bodySmall,
            color = if (overLimit) AlertRed else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ChatBubble(message: ChatMessage) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp)) {
            Text(
                if (message.fromMe) "Ty" else message.senderLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(message.text)
            Text(
                if (message.fromMe) {
                    if (message.delivered) "✅ Odebrane · ${ageMinutes(message.atEpochMillis)} min temu" else "📡 Wysłano · ${ageMinutes(message.atEpochMillis)} min temu"
                } else {
                    "${ageMinutes(message.atEpochMillis)} min temu"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (message.fromMe && message.delivered) SafeGreen else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun ageMinutes(epochMillis: Long): Long =
    ((System.currentTimeMillis() - epochMillis) / 60_000L).coerceAtLeast(0)
