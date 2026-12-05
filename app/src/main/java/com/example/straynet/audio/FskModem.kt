package com.example.straynet.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import com.example.straynet.crypto.CRC8
import com.example.straynet.model.Frame22B
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

object FskModem {

    private const val SAMPLE_RATE = 44100
    private const val FREQ_MARK_1 = 2200 // Bit 1
    private const val FREQ_SPACE_0 = 1200 // Bit 0
    private const val FREQ_PREAMBLE = 1800 // Preamble
    private const val BIT_DURATION_MS = 6.0 // ~6ms per bit -> 176 bits = ~1.05s total
    private const val SAMPLES_PER_BIT = (SAMPLE_RATE * (BIT_DURATION_MS / 1000.0)).toInt()

    /**
     * Encodes 22-byte binary frame into 16-bit PCM audio samples (~1.5 seconds)
     */
    fun encodeFrameToAudio(frameBytes: ByteArray): ShortArray {
        if (frameBytes.size < 22) return shortArrayOf()

        val sampleList = mutableListOf<Short>()
        var phase = 0.0

        fun addTone(freq: Int, durationMs: Double) {
            val numSamples = (SAMPLE_RATE * (durationMs / 1000.0)).toInt()
            val phaseInc = 2.0 * PI * freq / SAMPLE_RATE
            for (i in 0 until numSamples) {
                val sample = (sin(phase) * 28000).toInt().toShort()
                sampleList.add(sample)
                phase += phaseInc
                if (phase > 2.0 * PI) phase -= 2.0 * PI
            }
        }

        // 1. Preamble sync (300 ms of 1800 Hz)
        addTone(FREQ_PREAMBLE, 300.0)

        // 2. Encode 22 bytes = 176 bits
        for (b in frameBytes) {
            for (bitIdx in 7 downTo 0) {
                val bit = (b.toInt() ushr bitIdx) and 0x01
                val freq = if (bit == 1) FREQ_MARK_1 else FREQ_SPACE_0
                addTone(freq, BIT_DURATION_MS)
            }
        }

        // 3. Postamble (100 ms of 1800 Hz)
        addTone(FREQ_PREAMBLE, 100.0)

        return sampleList.toShortArray()
    }

    /**
     * Plays FSK encoded audio frame through phone speaker
     */
    fun playFrameAudio(frameBytes: ByteArray) {
        val pcmSamples = encodeFrameToAudio(frameBytes)
        if (pcmSamples.isEmpty()) return

        val bufferSize = pcmSamples.size * 2
        val audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

        audioTrack.write(pcmSamples, 0, pcmSamples.size)
        audioTrack.play()
    }

    /**
     * Goertzel algorithm helper to detect magnitude of target frequency in a block of samples
     */
    fun goertzelMagnitude(samples: ShortArray, offset: Int, length: Int, targetFreq: Double): Double {
        val k = (0.5 + (length * targetFreq / SAMPLE_RATE)).toInt()
        val omega = (2.0 * PI * k) / length
        val cosine = cos(omega)
        val coeff = 2.0 * cosine

        var q0 = 0.0
        var q1 = 0.0
        var q2 = 0.0

        for (i in offset until (offset + length)) {
            val sample = samples[i].toDouble()
            q0 = coeff * q1 - q2 + sample
            q2 = q1
            q1 = q0
        }

        return (q1 * q1 + q2 * q2 - q1 * q2 * coeff)
    }

    /**
     * Simple audio listener worker that records microphone PCM and decodes 22B frames
     */
    class AudioDecoderWorker(
        private val onFrameDecoded: (Frame22B) -> Unit
    ) {
        @Volatile
        private var isListening = false
        private var audioRecord: AudioRecord? = null
        private var listenerThread: Thread? = null

        @SuppressLint("MissingPermission")
        fun startListening() {
            if (isListening) return
            isListening = true

            val minBufSize = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )

            audioRecord = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBufSize, SAMPLE_RATE * 2)
            )

            audioRecord?.startRecording()

            listenerThread = Thread {
                val buffer = ShortArray(SAMPLES_PER_BIT * 10)
                val bitBuffer = mutableListOf<Int>()

                while (isListening) {
                    val read = audioRecord?.read(buffer, 0, buffer.size) ?: 0
                    if (read >= SAMPLES_PER_BIT) {
                        val mag0 = goertzelMagnitude(buffer, 0, SAMPLES_PER_BIT, FREQ_SPACE_0.toDouble())
                        val mag1 = goertzelMagnitude(buffer, 0, SAMPLES_PER_BIT, FREQ_MARK_1.toDouble())

                        if (mag0 > 1e7 || mag1 > 1e7) {
                            val bit = if (mag1 > mag0) 1 else 0
                            bitBuffer.add(bit)

                            if (bitBuffer.size >= 176) {
                                val bytes = ByteArray(22)
                                for (i in 0 until 22) {
                                    var b = 0
                                    for (j in 0 until 8) {
                                        val idx = i * 8 + j
                                        if (idx < bitBuffer.size) {
                                            b = (b shl 1) or bitBuffer[idx]
                                        }
                                    }
                                    bytes[i] = b.toByte()
                                }

                                if (CRC8.calc(bytes, 0, 21) == (bytes[21].toInt() and 0xFF)) {
                                    val frame = Frame22B.parse(bytes)
                                    if (frame != null) {
                                        onFrameDecoded(frame)
                                        bitBuffer.clear()
                                    }
                                }

                                if (bitBuffer.size > 300) {
                                    bitBuffer.clear()
                                }
                            }
                        }
                    }
                }
            }.apply { start() }
        }

        fun stopListening() {
            isListening = false
            try {
                audioRecord?.stop()
                audioRecord?.release()
            } catch (e: Exception) {
                // Ignore exception on stop
            }
            audioRecord = null
            listenerThread = null
        }
    }
}
