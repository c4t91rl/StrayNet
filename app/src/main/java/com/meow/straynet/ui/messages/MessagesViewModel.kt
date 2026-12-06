package com.meow.straynet.ui.messages

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.meow.straynet.StrayNetApplication
import com.meow.straynet.data.db.FamilyMemberEntity
import com.meow.straynet.mesh.TextFragmentEncoder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** One normalized chat line, merged from either the "sent" table (our own outgoing texts) or the
 * "received" table (group broadcast or private DM), so the UI can render one flat, time-sorted
 * conversation regardless of which side originated each message. */
data class ChatMessage(
    val id: String,
    val text: String,
    val atEpochMillis: Long,
    val fromMe: Boolean,
    val delivered: Boolean,
    val senderLabel: String,
)

/**
 * Spec extension ("trzeba zrobić osobną zakładkę na dole do wiadomości, żeby można było
 * przełączać między userami"): a dedicated per-contact chat view, separate from the Dashboard's
 * quick broadcast box and the Alerts screen's read-only group history. `null` selected thread
 * means the shared-family-key group chat; any other value is a private "wyślij prywatnie" thread
 * with that one Signer_1 (requires having captured their X25519 key at pairing time).
 */
class MessagesViewModel(private val app: StrayNetApplication) : ViewModel() {

    val familyMembers: StateFlow<List<FamilyMemberEntity>> = app.familyRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Contacts we can actually send a *private* message to (captured their DM key at pairing). */
    val dmCapableSigners: StateFlow<Set<Int>> = familyMembers
        .map { members -> members.filter { it.peerDmPublicKeyHex != null }.map { it.signer1 }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private val _selectedThread = MutableStateFlow<Int?>(null)
    val selectedThread: StateFlow<Int?> = _selectedThread.asStateFlow()

    fun selectThread(signer1: Int?) {
        _selectedThread.value = signer1
    }

    val threadMessages: StateFlow<List<ChatMessage>> = combine(
        _selectedThread,
        app.sentTextMessageRepository.observeRecent(),
        app.messageRepository.observeTextMessages(),
        app.messageRepository.observeDirectMessages(),
        familyMembers,
    ) { selected, sent, group, direct, members ->
        fun nameFor(signer1: Int) = members.find { it.signer1 == signer1 }?.displayName ?: "%04x".format(signer1)
        val mine = sent.filter { it.recipientSigner1 == selected }.map {
            ChatMessage(
                id = "sent-${it.id}",
                text = it.textContent,
                atEpochMillis = it.sentAtEpochMillis,
                fromMe = true,
                delivered = it.deliveredAckEpochMillis != null,
                senderLabel = "Ty",
            )
        }
        val theirs = if (selected == null) {
            group.map {
                ChatMessage(
                    id = "grp-${it.id}",
                    text = it.textContent ?: "",
                    atEpochMillis = it.receivedAtEpochMillis,
                    fromMe = false,
                    delivered = true,
                    senderLabel = nameFor(it.signer1),
                )
            }
        } else {
            direct.filter { it.signer1 == selected }.map {
                ChatMessage(
                    id = "dm-${it.id}",
                    text = it.textContent ?: "",
                    atEpochMillis = it.receivedAtEpochMillis,
                    fromMe = false,
                    delivered = true,
                    senderLabel = nameFor(it.signer1),
                )
            }
        }
        (mine + theirs).sortedBy { it.atEpochMillis }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val maxMessageBytes: Int = TextFragmentEncoder.maxPlaintextBytes(TextFragmentEncoder.MAX_FRAGMENTS)

    fun send(text: String) {
        if (text.isBlank()) return
        val trimmed = text.trim()
        val recipient = _selectedThread.value
        if (recipient == null) {
            app.meshController.sendText(trimmed)
        } else {
            app.meshController.sendDirectText(recipient, trimmed)
        }
    }

    companion object {
        fun factory(app: StrayNetApplication) = viewModelFactory {
            initializer { MessagesViewModel(app) }
        }
    }
}
