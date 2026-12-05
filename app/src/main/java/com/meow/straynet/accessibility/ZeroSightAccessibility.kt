package com.meow.straynet.accessibility

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import com.meow.straynet.data.db.MessageEntity
import com.meow.straynet.data.repository.FamilyRepository
import com.meow.straynet.data.repository.MessageRepository
import com.meow.straynet.data.repository.SettingsRepository
import com.meow.straynet.mesh.MeshController
import com.meow.straynet.protocol.StatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Zero-Sight / Accessibility-First mode (spec section 7.3): reads incoming verified
 * family/official statuses aloud through Polish TTS, and lets the physical volume-down
 * button send BEZPIECZNY (3 short taps) or CRITICAL_SOS (3s hold) without looking at the screen.
 */
class ZeroSightAccessibility(
    context: Context,
    private val scope: CoroutineScope,
    private val settingsRepository: SettingsRepository,
    private val messageRepository: MessageRepository,
    private val familyRepository: FamilyRepository,
    private val meshController: MeshController,
) {
    private val appContext = context.applicationContext
    private val vibrator = appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    private var tts: TextToSpeech? = null
    private var lastAnnouncedMessageId = -1L

    private val _enabled = MutableStateFlow(false)
    /** Synchronous snapshot MainActivity reads from dispatchKeyEvent to decide whether to
     * intercept the volume keys at all (so normal volume control is untouched when this
     * accessibility mode is off). */
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private var volumeTapCount = 0
    private var lastVolumeTapAtMillis = 0L

    fun start() {
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) tts?.language = Locale("pl", "PL")
        }
        scope.launch { settingsRepository.zeroSightAccessibility.collect { _enabled.value = it } }
        scope.launch {
            combine(settingsRepository.zeroSightAccessibility, messageRepository.observeRecent()) { on, messages -> on to messages }
                .collect { (on, messages) ->
                    if (!on || messages.isEmpty()) return@collect
                    val newest = messages.first() // observeRecent() orders newest-first.
                    if (newest.id <= lastAnnouncedMessageId) return@collect
                    lastAnnouncedMessageId = newest.id
                    if (newest.verified) announce(newest)
                }
        }
    }

    private suspend fun announce(entity: MessageEntity) {
        val who = if (entity.isOfficial) {
            "Komunikat sztabu kryzysowego"
        } else {
            familyRepository.findBySigner1(entity.signer1)?.displayName ?: "Nieznany kontakt"
        }
        val text = if (entity.textContent != null) {
            "Wiadomość od $who: ${entity.textContent}"
        } else {
            val statusName = runCatching { StatusCode.fromNibble(entity.statusCode).polishSpokenName() }
                .getOrDefault("nieznany status")
            "$who: $statusName"
        }
        tts?.speak(text, TextToSpeech.QUEUE_ADD, null, "straynet-${entity.id}")
    }

    /** Call from MainActivity on a volume-down key-up that wasn't already consumed by a long-press. */
    fun onVolumeDownTap() {
        val now = System.currentTimeMillis()
        if (now - lastVolumeTapAtMillis > TAP_WINDOW_MILLIS) volumeTapCount = 0
        volumeTapCount++
        lastVolumeTapAtMillis = now
        if (volumeTapCount >= 3) {
            volumeTapCount = 0
            meshController.sendStatus(StatusCode.BEZPIECZNY, critSos = false, isMoving = false)
            vibrate(CONFIRM_PATTERN)
        }
    }

    /** Call from MainActivity once a volume-down press has been held for >= 3 seconds. */
    fun onVolumeDownLongPress() {
        volumeTapCount = 0
        meshController.sendStatus(StatusCode.SOS_UWIEZIONY, critSos = true, isMoving = false)
        vibrate(SOS_MORSE_PATTERN)
    }

    private fun vibrate(pattern: LongArray) {
        val v = vibrator ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(pattern, -1)
        }
    }

    companion object {
        private const val TAP_WINDOW_MILLIS = 2_000L
        private val CONFIRM_PATTERN = longArrayOf(0, 120, 120, 120)

        // Morse "SOS" (spec 7.3): . . . - - - . . .
        private val SOS_MORSE_PATTERN = longArrayOf(
            0,
            150, 150, 150, 150, 150, 450,
            450, 150, 450, 150, 450, 450,
            150, 150, 150, 150, 150,
        )
    }
}

private fun StatusCode.polishSpokenName(): String = when (this) {
    StatusCode.BEZPIECZNY -> "jestem bezpieczny"
    StatusCode.SOS_UWIEZIONY -> "alarm, jestem uwięziony"
    StatusCode.SOS_RANNY -> "alarm, jestem ranny"
    StatusCode.POTRZEBNA_WODA_JEDZENIE -> "potrzebuję wody lub jedzenia"
    StatusCode.POTRZEBNE_LEKI -> "potrzebuję leków"
    StatusCode.EWAKUACJA_W_TOKU -> "ewakuacja w toku"
    StatusCode.ZAGINIONY_SZUKAM -> "szukam zaginionego członka rodziny"
    StatusCode.ACK_ODEBRANO -> "potwierdzenie odbioru"
    StatusCode.PUNKT_WODA -> "punkt wody"
    StatusCode.PUNKT_PRAD_LADOWANIE -> "punkt prądu i ładowania"
    StatusCode.PUNKT_MEDYCZNY -> "punkt medyczny"
    StatusCode.SCHRON_OTWARTY -> "schron otwarty"
    StatusCode.DROGA_ZABLOKOWANA -> "droga zablokowana"
    StatusCode.STREFA_NIEBEZPIECZNA -> "strefa niebezpieczna"
    StatusCode.OFFICIAL_ALERT -> "alert sztabu kryzysowego"
    StatusCode.PAIR_HELLO -> "nowe parowanie urządzenia"
}
