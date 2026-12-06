package com.meow.straynet.mesh.acoustic

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import com.meow.straynet.protocol.Crc8
import kotlin.math.sin

/**
 * Walkie-Talkie Acoustic Bridge (spec section 2.3): encodes/decodes a 22-byte StrayNet frame as
 * an AFSK audio burst — 1200 Hz for bit 0, 2200 Hz for bit 1 — meant to be played out of the
 * phone speaker directly into a PMR446 handheld's microphone, and vice-versa.
 *
 * This is a "works in good conditions" first pass: fixed-rate bit clock plus an alternating
 * preamble for coarse sync. A production build would want AGC and finer clock recovery.
 */
object FskModem {
    const val SAMPLE_RATE_HZ = 44_100
    private const val FREQ_ZERO_HZ = 1200.0
    private const val FREQ_ONE_HZ = 2200.0
    private const val BIT_DURATION_MS = 7.0
    private const val PREAMBLE_BITS = 24 // alternating 0/1 sync pattern, ~168 ms
    private val PREAMBLE = (0 until PREAMBLE_BITS).map { it % 2 }
    private const val FRAME_BYTES = 22
    private const val FRAME_BITS = FRAME_BYTES * 8

    private fun bitsForFrame(frame: ByteArray): List<Int> {
        require(frame.size == FRAME_BYTES)
        val bits = ArrayList<Int>(FRAME_BITS)
        for (b in frame) {
            for (bitIndex in 7 downTo 0) {
                bits.add((b.toInt() ushr bitIndex) and 0x1)
            }
        }
        return bits
    }

    private fun bitsToFrame(bits: List<Int>): ByteArray {
        require(bits.size == FRAME_BITS)
        val out = ByteArray(FRAME_BYTES)
        for (byteIndex in 0 until FRAME_BYTES) {
            var value = 0
            for (bitIndex in 0 until 8) {
                value = (value shl 1) or bits[byteIndex * 8 + bitIndex]
            }
            out[byteIndex] = value.toByte()
        }
        return out
    }

    private fun synthesizeTone(frequencyHz: Double, durationMs: Double, startPhase: Double): Pair<ShortArray, Double> {
        val sampleCount = ((durationMs / 1000.0) * SAMPLE_RATE_HZ).toInt()
        val samples = ShortArray(sampleCount)
        var phase = startPhase
        val phaseIncrement = 2.0 * Math.PI * frequencyHz / SAMPLE_RATE_HZ
        for (i in 0 until sampleCount) {
            samples[i] = (sin(phase) * Short.MAX_VALUE * 0.9).toInt().toShort()
            phase += phaseIncrement
        }
        return samples to (phase % (2.0 * Math.PI))
    }

    /** Builds the full ~1.5s PCM16 mono buffer: preamble + frame bits. */
    fun encodeToPcm(frame: ByteArray): ShortArray {
        val allBits = PREAMBLE + bitsForFrame(frame)
        val chunks = ArrayList<ShortArray>(allBits.size)
        var phase = 0.0
        for (bit in allBits) {
            val freq = if (bit == 1) FREQ_ONE_HZ else FREQ_ZERO_HZ
            val (samples, nextPhase) = synthesizeTone(freq, BIT_DURATION_MS, phase)
            chunks.add(samples)
            phase = nextPhase
        }
        val total = chunks.sumOf { it.size }
        val out = ShortArray(total)
        var offset = 0
        for (chunk in chunks) {
            System.arraycopy(chunk, 0, out, offset, chunk.size)
            offset += chunk.size
        }
        return out
    }

    @SuppressLint("MissingPermission")
    fun play(frame: ByteArray) {
        val pcm = encodeToPcm(frame)
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE_HZ, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        val track = AudioTrack(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
            AudioFormat.Builder()
                .setSampleRate(SAMPLE_RATE_HZ)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build(),
            maxOf(minBuf, pcm.size * 2),
            AudioTrack.MODE_STATIC,
            AudioManagerSessionId,
        )
        try {
            track.write(pcm, 0, pcm.size)
            track.play()
            // BUGFIX: play() used to call track.play() and return immediately (fire-and-forget).
            // The caller (WalkieTalkieViewModel) already runs this on Dispatchers.Default inside
            // withContext, so blocking here for the real playback duration is safe and is the
            // only way the walkie-talkie button's "Nadano sygnał FSK" confirmation actually means
            // the full ~1.5s tone finished playing instead of being cut off/GC'd mid-burst.
            val durationMs = (pcm.size.toDouble() / SAMPLE_RATE_HZ) * 1000.0
            Thread.sleep(durationMs.toLong() + 250L)
        } finally {
            track.stop()
            track.release()
        }
    }

    private const val AudioManagerSessionId = android.media.AudioManager.AUDIO_SESSION_ID_GENERATE

    /**
     * Listens on the microphone, detects the alternating preamble to lock bit timing, then
     * demodulates [FRAME_BITS] data bits and verifies CRC8. Returns the 22-byte frame, or null
     * if no valid frame was captured within [timeoutMillis].
     */
    @SuppressLint("MissingPermission")
    fun listenForFrame(timeoutMillis: Long = 8_000): ByteArray? {
        val bitSamples = (SAMPLE_RATE_HZ * BIT_DURATION_MS / 1000.0).toInt()
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC, SAMPLE_RATE_HZ, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, bitSamples * 32),
        )
        val zeroDetector = GoertzelDetector(FREQ_ZERO_HZ, SAMPLE_RATE_HZ)
        val oneDetector = GoertzelDetector(FREQ_ONE_HZ, SAMPLE_RATE_HZ)

        val ringBuffer = ShortArray(bitSamples)
        val collectedBits = ArrayList<Int>()
        var syncLocked = false
        var preambleWindow = ArrayDeque<Int>()

        recorder.startRecording()
        val deadline = System.currentTimeMillis() + timeoutMillis
        try {
            while (System.currentTimeMillis() < deadline) {
                // BUGFIX: AudioRecord.read() routinely returns fewer samples than requested,
                // especially on the very first calls after startRecording() — treating a
                // partial read as "one full bit slot" permanently shifted every later bit
                // boundary by the shortfall, so demodulation failed from the first bit onward.
                // Accumulate reads until the full bit-length window is filled (or we time out).
                var filled = 0
                while (filled < bitSamples && System.currentTimeMillis() < deadline) {
                    val n = recorder.read(ringBuffer, filled, bitSamples - filled)
                    if (n > 0) {
                        filled += n
                    } else if (n < 0) {
                        break
                    }
                }
                if (filled < bitSamples) break // timed out mid-bit; give up cleanly
                val magZero = zeroDetector.magnitude(ringBuffer, 0, bitSamples)
                val magOne = oneDetector.magnitude(ringBuffer, 0, bitSamples)
                val bit = if (magOne > magZero) 1 else 0

                if (!syncLocked) {
                    preambleWindow.addLast(bit)
                    if (preambleWindow.size > PREAMBLE_BITS) preambleWindow.removeFirst()
                    if (preambleWindow.size == PREAMBLE_BITS && preambleWindow.toList() == PREAMBLE) {
                        syncLocked = true
                        collectedBits.clear()
                    }
                } else {
                    collectedBits.add(bit)
                    if (collectedBits.size == FRAME_BITS) {
                        val frame = bitsToFrame(collectedBits)
                        val crcOk = Crc8.compute(frame, 0, 21) == (frame[21].toInt() and 0xFF)
                        if (crcOk) return frame
                        // CRC mismatch: reset and keep listening for the next burst.
                        syncLocked = false
                        preambleWindow = ArrayDeque()
                        collectedBits.clear()
                    }
                }
            }
        } finally {
            recorder.stop()
            recorder.release()
        }
        return null
    }
}
