package com.example.util

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Behavioral-psychology-informed sensory feedback engine.
 * Combines crisp, non-fatiguing synthesized acoustic chimes with calibrated
 * tactile vibration waveforms so financial actions feel grounded and trustworthy.
 */
object FeedbackEngine {
    private const val TAG = "FeedbackEngine"
    private const val PREFS_NAME = "pharmacyos_feedback_prefs"
    private const val KEY_SOUND_ENABLED = "sound_enabled"
    private const val KEY_HAPTICS_ENABLED = "haptics_enabled"
    private const val SAMPLE_RATE = 22050

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _soundEnabled = MutableStateFlow(true)
    val soundEnabled: StateFlow<Boolean> = _soundEnabled.asStateFlow()

    private val _hapticsEnabled = MutableStateFlow(true)
    val hapticsEnabled: StateFlow<Boolean> = _hapticsEnabled.asStateFlow()

    @Volatile
    private var lastSoundPlayMs: Long = 0L

    // Pre-synthesized warm PCM waveforms (cached once in memory, zero GC churn)
    private val tapWave: ShortArray by lazy {
        synthesizeToneSequence(
            listOf(ToneNote(freqHz = 920.0, durationMs = 22, amplitude = 0.22, decayRate = 110.0))
        )
    }

    private val tickWave: ShortArray by lazy {
        synthesizeToneSequence(
            listOf(ToneNote(freqHz = 1180.0, durationMs = 16, amplitude = 0.16, decayRate = 140.0))
        )
    }

    private val itemAddedWave: ShortArray by lazy {
        synthesizeToneSequence(
            listOf(
                ToneNote(freqHz = 659.25, durationMs = 45, amplitude = 0.28, decayRate = 45.0),
                ToneNote(freqHz = 880.0, durationMs = 70, amplitude = 0.30, decayRate = 32.0, gapBeforeMs = 8)
            )
        )
    }

    private val paymentSuccessWave: ShortArray by lazy {
        // Warm ascending C6 -> E6 -> G6 marimba-like triad for financial closure
        synthesizeToneSequence(
            listOf(
                ToneNote(freqHz = 523.25, durationMs = 65, amplitude = 0.30, decayRate = 26.0),
                ToneNote(freqHz = 659.25, durationMs = 65, amplitude = 0.32, decayRate = 26.0, gapBeforeMs = 10),
                ToneNote(freqHz = 783.99, durationMs = 145, amplitude = 0.36, decayRate = 14.0, gapBeforeMs = 10)
            )
        )
    }

    private val warningAlertWave: ShortArray by lazy {
        // Gentle attention two-note amber chime
        synthesizeToneSequence(
            listOf(
                ToneNote(freqHz = 698.46, durationMs = 80, amplitude = 0.30, decayRate = 22.0),
                ToneNote(freqHz = 587.33, durationMs = 120, amplitude = 0.28, decayRate = 18.0, gapBeforeMs = 24)
            )
        )
    }

    private val removeWave: ShortArray by lazy {
        // Soft descending pluck
        synthesizeToneSequence(
            listOf(
                ToneNote(freqHz = 587.33, durationMs = 45, amplitude = 0.24, decayRate = 40.0),
                ToneNote(freqHz = 440.0, durationMs = 70, amplitude = 0.22, decayRate = 30.0, gapBeforeMs = 8)
            )
        )
    }

    private val errorWave: ShortArray by lazy {
        // Muted low double-thud
        synthesizeToneSequence(
            listOf(
                ToneNote(freqHz = 260.0, durationMs = 60, amplitude = 0.30, decayRate = 32.0),
                ToneNote(freqHz = 210.0, durationMs = 90, amplitude = 0.28, decayRate = 26.0, gapBeforeMs = 28)
            )
        )
    }

    fun init(context: Context) {
        val ctx = context.applicationContext
        if (appContext == null) {
            appContext = ctx
            val sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = sp
            _soundEnabled.value = sp.getBoolean(KEY_SOUND_ENABLED, true)
            _hapticsEnabled.value = sp.getBoolean(KEY_HAPTICS_ENABLED, true)
            // Warm lazy PCM buffers off main thread
            scope.launch {
                tapWave
                tickWave
                itemAddedWave
                paymentSuccessWave
            }
        }
    }

    fun setSoundEnabled(enabled: Boolean) {
        _soundEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_SOUND_ENABLED, enabled)?.apply()
        if (enabled) tap()
    }

    fun setHapticsEnabled(enabled: Boolean) {
        _hapticsEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_HAPTICS_ENABLED, enabled)?.apply()
        if (enabled) tap()
    }

    /** Subtle navigation/button tap */
    fun tap() {
        vibrateOneShot(12L, 70)
        playWave(tapWave, minIntervalMs = 35L)
    }

    /** Ultra-light stepper/chip tick */
    fun tick() {
        vibrateOneShot(8L, 50)
        playWave(tickWave, minIntervalMs = 25L)
    }

    /** Crisp positive confirmation for adding items, saving records, or updating stock */
    fun itemAdded() {
        vibrateOneShot(22L, 140)
        playWave(itemAddedWave, minIntervalMs = 45L)
    }

    /**
     * Signature double-pulse haptic + ascending triad chime for settled dues,
     * supplier payouts, completed sales, and refunds.
     */
    fun paymentSuccess() {
        vibrateWaveform(
            timings = longArrayOf(0L, 20L, 48L, 38L),
            amplitudes = intArrayOf(0, 180, 0, 255)
        )
        playWave(paymentSuccessWave, minIntervalMs = 80L)
    }

    /** Attention-drawing double nudge for low-stock / expiry / suspension alerts */
    fun warningAlert() {
        vibrateWaveform(
            timings = longArrayOf(0L, 32L, 55L, 42L),
            amplitudes = intArrayOf(0, 170, 0, 210)
        )
        playWave(warningAlertWave, minIntervalMs = 120L)
    }

    /** Soft descending feedback for deletions, clears, or deactivations */
    fun removeItem() {
        vibrateOneShot(16L, 100)
        playWave(removeWave, minIntervalMs = 45L)
    }

    /** Muted triple tap for validation or failure states */
    fun error() {
        vibrateWaveform(
            timings = longArrayOf(0L, 18L, 32L, 18L, 32L, 24L),
            amplitudes = intArrayOf(0, 150, 0, 150, 0, 190)
        )
        playWave(errorWave, minIntervalMs = 80L)
    }

    private fun getVibrator(): Vibrator? {
        val ctx = appContext ?: return null
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun vibrateOneShot(durationMs: Long, amplitude: Int) {
        if (!_hapticsEnabled.value) return
        val vibrator = getVibrator() ?: return
        try {
            if (!vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(durationMs, amplitude.coerceIn(1, 255)))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(durationMs)
            }
        } catch (e: Exception) {
            Log.d(TAG, "Vibration skipped: ${e.message}")
        }
    }

    private fun vibrateWaveform(timings: LongArray, amplitudes: IntArray) {
        if (!_hapticsEnabled.value) return
        val vibrator = getVibrator() ?: return
        try {
            if (!vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (vibrator.hasAmplitudeControl()) {
                    vibrator.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
                } else {
                    vibrator.vibrate(VibrationEffect.createWaveform(timings, -1))
                }
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(timings, -1)
            }
        } catch (e: Exception) {
            Log.d(TAG, "Waveform vibration skipped: ${e.message}")
        }
    }

    private fun playWave(pcm: ShortArray, minIntervalMs: Long) {
        if (!_soundEnabled.value) return
        val ctx = appContext ?: return
        val now = System.currentTimeMillis()
        if (now - lastSoundPlayMs < minIntervalMs) return
        lastSoundPlayMs = now

        // Respect device silent mode
        try {
            val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audioManager?.ringerMode == AudioManager.RINGER_MODE_SILENT) return
        } catch (_: Exception) {
        }

        scope.launch {
            var track: AudioTrack? = null
            try {
                val byteCount = pcm.size * 2
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(byteCount)
                    .build()

                if (track.state != AudioTrack.STATE_INITIALIZED) {
                    track.release()
                    return@launch
                }

                track.write(pcm, 0, pcm.size)
                track.play()

                val durationMs = (pcm.size * 1000L) / SAMPLE_RATE
                delay(durationMs + 45L)
            } catch (e: Exception) {
                Log.d(TAG, "Audio playback skipped: ${e.message}")
            } finally {
                try {
                    track?.stop()
                } catch (_: Exception) {
                }
                try {
                    track?.release()
                } catch (_: Exception) {
                }
            }
        }
    }

    private data class ToneNote(
        val freqHz: Double,
        val durationMs: Int,
        val amplitude: Double,
        val decayRate: Double,
        val gapBeforeMs: Int = 0
    )

    private fun synthesizeToneSequence(notes: List<ToneNote>): ShortArray {
        val totalSamples = notes.sumOf { ((it.gapBeforeMs + it.durationMs) * SAMPLE_RATE) / 1000 }
        val buffer = ShortArray(totalSamples.coerceAtLeast(1))
        var cursor = 0

        for (note in notes) {
            val gapSamples = (note.gapBeforeMs * SAMPLE_RATE) / 1000
            cursor += gapSamples

            val noteSamples = (note.durationMs * SAMPLE_RATE) / 1000
            val attackSamples = (0.004 * SAMPLE_RATE).toInt().coerceAtLeast(1)

            for (i in 0 until noteSamples) {
                if (cursor + i >= buffer.size) break
                val t = i.toDouble() / SAMPLE_RATE
                val attackEnv = if (i < attackSamples) i.toDouble() / attackSamples else 1.0
                val decayEnv = exp(-note.decayRate * t)
                // Fundamental + subtle 2nd harmonic warmth
                val wave = 0.85 * sin(2.0 * PI * note.freqHz * t) +
                    0.15 * sin(2.0 * PI * (note.freqHz * 2.0) * t) * exp(-note.decayRate * 1.5 * t)
                val sample = (wave * attackEnv * decayEnv * note.amplitude * Short.MAX_VALUE)
                    .toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                buffer[cursor + i] = sample.toShort()
            }
            cursor += noteSamples
        }
        return buffer
    }
}
