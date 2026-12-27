package com.emaraty.harbalhusun

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Lightweight zero-asset procedural PCM sound synthesizer + haptic feedback engine.
 */
class SoundEngine(context: Context, private val storage: GameStorage) {
    private val sampleRate = 22050
    private val executor = Executors.newFixedThreadPool(3)
    private val vibrator: Vibrator? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    } catch (_: Exception) {
        null
    }

    fun vibrate(ms: Long, amp: Int = 140) {
        if (!storage.vibrationEnabled) return
        try {
            vibrator?.let { v ->
                if (v.hasVibrator()) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        v.vibrate(VibrationEffect.createOneShot(ms, amp.coerceIn(1, 255)))
                    } else {
                        @Suppress("DEPRECATION")
                        v.vibrate(ms)
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    fun playClick() = playAsync(0.055f) { t, _ ->
        sin(2.0 * PI * (820.0 + t * 2400.0) * t) * exp(-t * 52.0) * 0.35
    }

    fun playLaunch(hero: HeroType) {
        when (hero) {
            HeroType.SNIPER -> playAsync(0.16f) { t, _ ->
                sin(2.0 * PI * (640.0 - t * 1800.0).coerceAtLeast(180.0) * t) * exp(-t * 18.0) * 0.45
            }
            HeroType.HEALER -> playAsync(0.28f) { t, _ ->
                (sin(2.0 * PI * (520.0 + t * 900.0) * t) + 0.5 * sin(2.0 * PI * (780.0 + t * 900.0) * t)) *
                    exp(-t * 8.0) * 0.35
            }
            else -> playAsync(0.22f) { t, r ->
                val boom = sin(2.0 * PI * (150.0 * exp(-t * 8.0) + 45.0) * t) * exp(-t * 11.0)
                val noise = (r.nextDouble() * 2.0 - 1.0) * exp(-t * 20.0) * 0.55
                (boom * 0.75 + noise) * 0.6
            }
        }
        vibrate(25, 110)
    }

    fun playSplit() {
        playAsync(0.18f) { t, _ ->
            (sin(2.0 * PI * (720.0 + t * 1800.0) * t) + 0.4 * sin(2.0 * PI * 1440.0 * t)) * exp(-t * 16.0) * 0.45
        }
        vibrate(22, 130)
    }

    fun playExplosion(heavy: Boolean = false) {
        val dur = if (heavy) 0.38f else 0.26f
        playAsync(dur) { t, r ->
            val sub = sin(2.0 * PI * (95.0 * exp(-t * 5.0) + 32.0) * t) * exp(-t * 6.5)
            val crunch = (r.nextDouble() * 2.0 - 1.0) * exp(-t * 10.0)
            (sub * 0.65 + crunch * 0.55) * (if (heavy) 0.78 else 0.58)
        }
        vibrate(if (heavy) 65 else 40, if (heavy) 220 else 155)
    }

    fun playHeal() {
        playAsync(0.36f) { t, _ ->
            val f = when {
                t < 0.12 -> 523.25
                t < 0.24 -> 659.25
                else -> 783.99
            }
            sin(2.0 * PI * f * t) * exp(-((t % 0.12) * 14.0)) * 0.4
        }
        vibrate(20, 90)
    }

    fun playVictory() {
        playAsync(0.68f) { t, _ ->
            val notes = doubleArrayOf(523.25, 659.25, 783.99, 1046.50)
            val idx = ((t / 0.15).toInt()).coerceIn(0, notes.lastIndex)
            val localT = t - idx * 0.15
            val env = exp(-localT * 6.0)
            (sin(2.0 * PI * notes[idx] * t) + 0.35 * sin(4.0 * PI * notes[idx] * t)) * env * 0.42
        }
        vibrate(85, 180)
    }

    fun playDefeat() {
        playAsync(0.62f) { t, _ ->
            val notes = doubleArrayOf(392.0, 349.23, 311.13, 261.63)
            val idx = ((t / 0.15).toInt()).coerceIn(0, notes.lastIndex)
            val localT = t - idx * 0.15
            sin(2.0 * PI * notes[idx] * t) * exp(-localT * 5.0) * 0.42
        }
        vibrate(110, 170)
    }

    private fun playAsync(durationSec: Float, generator: (Double, Random) -> Double) {
        if (!storage.soundEnabled) return
        executor.execute {
            try {
                val numSamples = (sampleRate * durationSec).toInt().coerceAtLeast(256)
                val pcm = ShortArray(numSamples)
                val rng = Random(System.nanoTime())
                for (i in 0 until numSamples) {
                    val t = i.toDouble() / sampleRate
                    val sample = generator(t, rng).coerceIn(-1.0, 1.0)
                    pcm[i] = (sample * Short.MAX_VALUE).toInt().toShort()
                }

                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(maxOf(minBuf, numSamples * 2))
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(pcm, 0, numSamples)
                track.play()
                Thread.sleep((durationSec * 1000f).toLong() + 40L)
                track.stop()
                track.release()
            } catch (_: Exception) {
            }
        }
    }
}
