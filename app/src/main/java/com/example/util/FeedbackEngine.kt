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
import kotlin.math.tanh

enum class ChimeLevel(val label: String, val gain: Float) {
    NORMAL("Balanced", 0.65f),
    LOUD("Loud", 0.92f),
    BOOST("Counter Max", 1.20f);

    companion object {
        fun fromName(name: String?): ChimeLevel {
            return entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: LOUD
        }
    }
}

/**
 * Behavioral-psychology-informed sensory feedback engine.
 * Combines a 44.1 kHz multi-harmonic crystal bell synthesizer (Paytm/PhonePe-style
 * chime routed via Media Audio for clear shop-counter audibility) with calibrated
 * tactile vibration waveforms.
 */
object FeedbackEngine {
    private const val TAG = "FeedbackEngine"
    private const val PREFS_NAME = "pharmacyos_feedback_prefs"
    private const val KEY_SOUND_ENABLED = "sound_enabled"
    private const val KEY_HAPTICS_ENABLED = "haptics_enabled"
    private const val KEY_CHIME_LEVEL = "chime_level"
    private const val SAMPLE_RATE = 44100

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _soundEnabled = MutableStateFlow(true)
    val soundEnabled: StateFlow<Boolean> = _soundEnabled.asStateFlow()

    private val _hapticsEnabled = MutableStateFlow(true)
    val hapticsEnabled: StateFlow<Boolean> = _hapticsEnabled.asStateFlow()

    private val _chimeLevel = MutableStateFlow(ChimeLevel.LOUD)
    val chimeLevel: StateFlow<ChimeLevel> = _chimeLevel.asStateFlow()

    @Volatile
    private var lastMajorSoundMs: Long = 0L

    @Volatile
    private var lastMinorSoundMs: Long = 0L

    // Soft tactile UI tap & chip tick
    private val tapWave: ShortArray by lazy {
        synthesizeCrystalSequence(
            listOf(BellNote(freqHz = 880.0, startMs = 0, durationMs = 24, amplitude = 0.22, decayRate = 85.0))
        )
    }

    private val tickWave: ShortArray by lazy {
        synthesizeCrystalSequence(
            listOf(BellNote(freqHz = 1180.0, startMs = 0, durationMs = 18, amplitude = 0.17, decayRate = 110.0))
        )
    }

    // Audible two-note crystal pluck for adding items or quick form saves
    private val itemAddedWave: ShortArray by lazy {
        synthesizeCrystalSequence(
            listOf(
                BellNote(freqHz = 659.25, startMs = 0, durationMs = 95, amplitude = 0.48, decayRate = 24.0, crystalBell = true),
                BellNote(freqHz = 880.0, startMs = 45, durationMs = 150, amplitude = 0.56, decayRate = 16.0, crystalBell = true)
            )
        )
    }

    // Crisp dual-bell chime for stock, purchases, and invoice PDF actions
    private val actionCompleteWave: ShortArray by lazy {
        synthesizeCrystalSequence(
            listOf(
                BellNote(freqHz = 783.99, startMs = 0, durationMs = 210, amplitude = 0.68, decayRate = 12.0, crystalBell = true),
                BellNote(freqHz = 1174.66, startMs = 68, durationMs = 380, amplitude = 0.78, decayRate = 6.8, crystalBell = true)
            )
        )
    }

    // Signature Paytm-style overlapping "Tung-Ting!" crystal bell chime for bills & payments
    private val paymentSuccessWave: ShortArray by lazy {
        synthesizeCrystalSequence(
            listOf(
                BellNote(freqHz = 1174.66, startMs = 0, durationMs = 260, amplitude = 0.78, decayRate = 10.5, crystalBell = true),
                BellNote(freqHz = 1760.00, startMs = 82, durationMs = 520, amplitude = 0.90, decayRate = 5.4, crystalBell = true),
                BellNote(freqHz = 1174.66, startMs = 82, durationMs = 360, amplitude = 0.22, decayRate = 7.5, crystalBell = false)
            )
        )
    }

    // Distinct two-tone crystal amber alert chime
    private val warningAlertWave: ShortArray by lazy {
        synthesizeCrystalSequence(
            listOf(
                BellNote(freqHz = 880.00, startMs = 0, durationMs = 180, amplitude = 0.68, decayRate = 11.0, crystalBell = true),
                BellNote(freqHz = 698.46, startMs = 105, durationMs = 260, amplitude = 0.66, decayRate = 9.0, crystalBell = true)
            )
        )
    }

    // Soft descending pluck
    private val removeWave: ShortArray by lazy {
        synthesizeCrystalSequence(
            listOf(
                BellNote(freqHz = 587.33, startMs = 0, durationMs = 80, amplitude = 0.30, decayRate = 28.0),
                BellNote(freqHz = 440.00, startMs = 40, durationMs = 115, amplitude = 0.26, decayRate = 22.0)
            )
        )
    }

    // Distinct double low-tone validation/error thud
    private val errorWave: ShortArray by lazy {
        synthesizeCrystalSequence(
            listOf(
                BellNote(freqHz = 290.0, startMs = 0, durationMs = 90, amplitude = 0.54, decayRate = 22.0),
                BellNote(freqHz = 220.0, startMs = 85, durationMs = 140, amplitude = 0.58, decayRate = 18.0)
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
            _chimeLevel.value = ChimeLevel.fromName(sp.getString(KEY_CHIME_LEVEL, ChimeLevel.LOUD.name))
            scope.launch {
                tapWave
                tickWave
                itemAddedWave
                actionCompleteWave
                paymentSuccessWave
            }
        }
    }

    fun setSoundEnabled(enabled: Boolean) {
        _soundEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_SOUND_ENABLED, enabled)?.apply()
        if (enabled) actionComplete()
    }

    fun setHapticsEnabled(enabled: Boolean) {
        _hapticsEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_HAPTICS_ENABLED, enabled)?.apply()
        if (enabled) tap()
    }

    fun setChimeLevel(level: ChimeLevel) {
        _chimeLevel.value = level
        prefs?.edit()?.putString(KEY_CHIME_LEVEL, level.name)?.apply()
        if (_soundEnabled.value) {
            paymentSuccess()
        }
    }

    fun getMediaVolumeInfo(context: Context): Pair<Int, Int> {
        return try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 1 to 1
            val current = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            current to max
        } catch (_: Throwable) {
            1 to 1
        }
    }

    /** Subtle navigation/button tap */
    fun tap() {
        vibrateOneShot(12L, 70)
        playWave(tapWave, minIntervalMs = 35L, isMajor = false)
    }

    /** Ultra-light stepper/chip tick */
    fun tick() {
        vibrateOneShot(8L, 50)
        playWave(tickWave, minIntervalMs = 25L, isMajor = false)
    }

    /** Crisp audible two-note confirmation for adding cart items or saving party details */
    fun itemAdded() {
        vibrateOneShot(22L, 140)
        playWave(itemAddedWave, minIntervalMs = 45L, isMajor = false)
    }

    /** Loud dual-bell chime for stock updates, inventory additions, and invoice PDF actions */
    fun actionComplete() {
        vibrateOneShot(28L, 190)
        playWave(actionCompleteWave, minIntervalMs = 70L, isMajor = true)
    }

    /**
     * Signature double-pulse haptic + Paytm-style crystal bell chime for bill generation,
     * customer collections, supplier payouts, inward purchase bills, and returns.
     */
    fun paymentSuccess() {
        vibrateWaveform(
            timings = longArrayOf(0L, 20L, 48L, 38L),
            amplitudes = intArrayOf(0, 180, 0, 255)
        )
        playWave(paymentSuccessWave, minIntervalMs = 80L, isMajor = true)
    }

    /** Attention-drawing double chime for low-stock / expiry / system alerts */
    fun warningAlert() {
        vibrateWaveform(
            timings = longArrayOf(0L, 32L, 55L, 42L),
            amplitudes = intArrayOf(0, 170, 0, 210)
        )
        playWave(warningAlertWave, minIntervalMs = 120L, isMajor = true)
    }

    /** Soft descending feedback for deletions, clears, or deactivations */
    fun removeItem() {
        vibrateOneShot(16L, 100)
        playWave(removeWave, minIntervalMs = 45L, isMajor = false)
    }

    /** Distinct double tap + low buzz for validation or failure states */
    fun error() {
        vibrateWaveform(
            timings = longArrayOf(0L, 18L, 32L, 18L, 32L, 24L),
            amplitudes = intArrayOf(0, 150, 0, 150, 0, 190)
        )
        playWave(errorWave, minIntervalMs = 80L, isMajor = true)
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
        } catch (_: Throwable) {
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
        } catch (e: Throwable) {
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
        } catch (e: Throwable) {
            Log.d(TAG, "Waveform vibration skipped: ${e.message}")
        }
    }

    private fun playWave(basePcm: ShortArray, minIntervalMs: Long, isMajor: Boolean) {
        if (!_soundEnabled.value) return
        val ctx = appContext ?: return
        val now = System.currentTimeMillis()
        if (isMajor) {
            if (now - lastMajorSoundMs < minIntervalMs) return
            lastMajorSoundMs = now
        } else {
            if (now - lastMinorSoundMs < minIntervalMs) return
            lastMinorSoundMs = now
        }

        // Respect full phone silent mode for minor taps; major counter bells still respect Sound Effects toggle
        try {
            val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audioManager?.ringerMode == AudioManager.RINGER_MODE_SILENT) return
        } catch (_: Throwable) {
        }

        val pcm = if (isMajor) scaleWaveform(basePcm, _chimeLevel.value.gain) else basePcm

        scope.launch {
            var track: AudioTrack? = null
            try {
                val byteCount = pcm.size * 2
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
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

                track.setVolume(AudioTrack.getMaxVolume())
                track.write(pcm, 0, pcm.size)
                track.play()

                val durationMs = (pcm.size * 1000L) / SAMPLE_RATE
                delay(durationMs + 70L)
            } catch (e: Throwable) {
                Log.d(TAG, "Audio playback skipped: ${e.message}")
            } finally {
                try {
                    track?.stop()
                } catch (_: Throwable) {
                }
                try {
                    track?.release()
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun scaleWaveform(pcm: ShortArray, gain: Float): ShortArray {
        if (kotlin.math.abs(gain - 1.0f) < 0.01f) return pcm
        val out = ShortArray(pcm.size)
        for (i in pcm.indices) {
            val normalized = (pcm[i].toDouble() / Short.MAX_VALUE) * gain
            // Smooth soft-saturation limiter prevents harsh clipping at Counter Max
            val limited = if (gain > 1.0f) tanh(normalized * 1.15) / tanh(1.15) else normalized
            out[i] = (limited * Short.MAX_VALUE)
                .toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return out
    }

    private data class BellNote(
        val freqHz: Double,
        val startMs: Int,
        val durationMs: Int,
        val amplitude: Double,
        val decayRate: Double,
        val crystalBell: Boolean = false
    )

    private fun synthesizeCrystalSequence(notes: List<BellNote>): ShortArray {
        val totalMs = notes.maxOfOrNull { it.startMs + it.durationMs } ?: 50
        val totalSamples = ((totalMs * SAMPLE_RATE) / 1000).coerceAtLeast(1)
        val mixBuffer = DoubleArray(totalSamples)

        for (note in notes) {
            val startSample = (note.startMs * SAMPLE_RATE) / 1000
            val noteSamples = (note.durationMs * SAMPLE_RATE) / 1000
            val attackSamples = ((if (note.crystalBell) 0.0022 else 0.0035) * SAMPLE_RATE)
                .toInt()
                .coerceAtLeast(1)

            for (i in 0 until noteSamples) {
                val idx = startSample + i
                if (idx >= mixBuffer.size) break
                val t = i.toDouble() / SAMPLE_RATE
                val attackEnv = if (i < attackSamples) i.toDouble() / attackSamples else 1.0
                val tailFadeOut = if (i > noteSamples - 220) {
                    (noteSamples - i).toDouble() / 220.0
                } else 1.0
                val decayEnv = exp(-note.decayRate * t)

                val wave = if (note.crystalBell) {
                    // Harmonic + bell-shimmer partials calibrated for mobile speaker clarity
                    0.58 * sin(2.0 * PI * note.freqHz * t) +
                        0.24 * sin(2.0 * PI * (note.freqHz * 2.0) * t) * exp(-note.decayRate * 1.35 * t) +
                        0.11 * sin(2.0 * PI * (note.freqHz * 3.0) * t) * exp(-note.decayRate * 1.9 * t) +
                        0.07 * sin(2.0 * PI * (note.freqHz * 4.04) * t) * exp(-note.decayRate * 2.8 * t)
                } else {
                    0.85 * sin(2.0 * PI * note.freqHz * t) +
                        0.15 * sin(2.0 * PI * (note.freqHz * 2.0) * t) * exp(-note.decayRate * 1.5 * t)
                }

                mixBuffer[idx] += wave * attackEnv * tailFadeOut * decayEnv * note.amplitude
            }
        }

        val out = ShortArray(totalSamples)
        for (i in 0 until totalSamples) {
            val limited = tanh(mixBuffer[i] * 1.05)
            out[i] = (limited * Short.MAX_VALUE)
                .toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return out
    }
}
