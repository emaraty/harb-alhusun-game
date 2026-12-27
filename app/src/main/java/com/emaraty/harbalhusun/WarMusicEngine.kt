package com.emaraty.harbalhusun

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Real-time procedural Arabian Epic War Music Synthesizer.
 * Generates 50 unique energetic war soundtracks (1 per campaign level 1..50) plus a Royal Menu March (track 0),
 * combining deep war drums, darbuka grooves, brass horn power-fifths, and Arabian Maqam (Hijaz/Nahawand/Kurd/Hijaz Kar/Nawa Athar) oud/string war melodies.
 */
class WarMusicEngine(private val storage: GameStorage) {

    private val sampleRate = 22050
    private val chunkSamples = 2048

    @Volatile private var running = false
    @Volatile private var paused = false
    @Volatile private var currentTrackId = 0 // 0 = menu march, 1..50 = level war themes
    @Volatile private var isBossTrack = false
    @Volatile private var trackDirty = true

    private var workerThread: Thread? = null

    // 5 authentic Arabian war scales (semitone offsets)
    private val maqams = arrayOf(
        intArrayOf(0, 1, 4, 5, 7, 8, 10, 12), // Hijaz (classic desert war)
        intArrayOf(0, 1, 4, 5, 7, 8, 11, 12), // Hijaz Kar (fierce royal)
        intArrayOf(0, 2, 3, 5, 7, 8, 11, 12), // Nahawand (epic heroic minor)
        intArrayOf(0, 1, 3, 5, 7, 8, 10, 12), // Kurd (siege intensity)
        intArrayOf(0, 2, 3, 6, 7, 8, 11, 12)  // Nawa Athar (boss drama)
    )

    // Root base frequencies (Hz) for rich low brass/bass (C2..A2 range)
    private val rootFreqs = doubleArrayOf(
        65.41, // C2
        73.42, // D2
        77.78, // Eb2
        82.41, // E2
        87.31, // F2
        98.00, // G2
        110.00 // A2
    )

    // 5 energetic 16-step war percussion grooves:
    // 1 = heavy war boom (dum), 2 = crisp darbuka tak, 3 = double war accent, 0 = rest
    private val drumGrooves = arrayOf(
        intArrayOf(3, 0, 2, 1, 1, 0, 2, 0, 3, 0, 2, 2, 1, 0, 2, 2), // Maqsum War March
        intArrayOf(3, 0, 1, 0, 2, 0, 1, 1, 3, 0, 2, 0, 1, 2, 1, 2), // Saidi Cavalry
        intArrayOf(3, 2, 0, 1, 3, 2, 1, 2, 3, 2, 0, 1, 3, 1, 2, 2), // Ayyub Siege Charge
        intArrayOf(3, 0, 2, 2, 1, 2, 3, 0, 1, 0, 2, 2, 3, 2, 1, 2), // Royal Sultan Battle
        intArrayOf(3, 2, 1, 2, 3, 0, 2, 1, 3, 2, 1, 2, 3, 3, 2, 2)  // Boss Thunder Assault
    )

    private class TrackSpec(
        val bpm: Double,
        val rootHz: Double,
        val scale: IntArray,
        val groove: IntArray,
        val melodySteps: IntArray, // 32 steps, -1 = rest, 0..7 = scale degree
        val chordRoots: IntArray,  // 4 bars (scale degree shift: 0, 3, 4, 5, etc.)
        val octaveMul: Double
    )

    private fun buildTrackSpec(trackId: Int, boss: Boolean): TrackSpec {
        if (trackId == 0) {
            // Royal Menu War March (D Hijaz, 114 BPM)
            return TrackSpec(
                bpm = 114.0,
                rootHz = 73.42,
                scale = maqams[0],
                groove = drumGrooves[0],
                melodySteps = intArrayOf(
                    0, -1, 2, 3, 4, -1, 3, 2,  1, 2, 3, -1, 2, 1, 0, -1,
                    4, -1, 5, 4, 3, 2, 1, 2,   3, -1, 2, 1, 0, -1, 0, -1
                ),
                chordRoots = intArrayOf(0, 0, 1, 0),
                octaveMul = 4.0
            )
        }

        val rng = Random(trackId * 7919 + 1337)
        val scale = maqams[(trackId - 1) % maqams.size]
        val rootHz = rootFreqs[(trackId * 3) % rootFreqs.size]
        val groove = if (boss) drumGrooves[4] else drumGrooves[(trackId - 1) % 4]
        val baseBpm = 118.0 + ((trackId * 7) % 24) + (if (boss) 10.0 else 0.0)

        // Generate a catchy, structured 32-step Arabian war melody (A-B-A-C call & response)
        val mel = IntArray(32) { -1 }
        val motifA = intArrayOf(
            0,
            if (rng.nextBoolean()) 1 else 2,
            rng.nextInt(2, 5),
            rng.nextInt(3, 6),
            4,
            rng.nextInt(2, 5),
            if (rng.nextBoolean()) 1 else 2,
            0
        )
        for (i in 0 until 8) {
            mel[i] = if (i % 2 == 0 || rng.nextFloat() < 0.72f) motifA[i] else -1
            // Phrase 2 answers upward
            mel[8 + i] = if (i % 2 == 0 || rng.nextFloat() < 0.68f) (motifA[i] + rng.nextInt(0, 3)).coerceIn(0, 7) else -1
            // Phrase 3 recalls motif A with energetic syncopation
            mel[16 + i] = if (i % 2 == 0 || rng.nextFloat() < 0.78f) motifA[i] else -1
            // Phrase 4 resolves dramatically back to tonic
            mel[24 + i] = when (i) {
                0 -> 4
                2 -> 3
                4 -> 2
                5 -> 1
                6 -> 0
                else -> if (rng.nextFloat() < 0.45f) rng.nextInt(0, 4) else -1
            }
        }

        val chordRoots = when (trackId % 4) {
            0 -> intArrayOf(0, 0, 1, 0)
            1 -> intArrayOf(0, 3, 1, 0)
            2 -> intArrayOf(0, 5, 4, 0)
            else -> intArrayOf(0, 1, 4, 0)
        }

        return TrackSpec(
            bpm = baseBpm,
            rootHz = rootHz,
            scale = scale,
            groove = groove,
            melodySteps = mel,
            chordRoots = chordRoots,
            octaveMul = if (trackId % 3 == 0) 4.0 else 4.0
        )
    }

    fun start(trackId: Int = 0, boss: Boolean = false) {
        currentTrackId = trackId.coerceIn(0, 50)
        isBossTrack = boss
        trackDirty = true
        paused = false
        if (!storage.musicEnabled) return
        ensureThreadRunning()
    }

    fun setTrack(trackId: Int, boss: Boolean = false) {
        val clamped = trackId.coerceIn(0, 50)
        if (currentTrackId != clamped || isBossTrack != boss) {
            currentTrackId = clamped
            isBossTrack = boss
            trackDirty = true
        }
        if (storage.musicEnabled && !paused) {
            ensureThreadRunning()
        }
    }

    fun onMusicSettingChanged() {
        if (storage.musicEnabled && !paused) {
            trackDirty = true
            ensureThreadRunning()
        } else {
            stop()
        }
    }

    fun pause() {
        paused = true
        stop()
    }

    fun resume() {
        paused = false
        if (storage.musicEnabled) {
            ensureThreadRunning()
        }
    }

    fun stop() {
        running = false
        workerThread?.interrupt()
        workerThread = null
    }

    private fun ensureThreadRunning() {
        if (running && workerThread?.isAlive == true) return
        running = true
        val t = Thread { runAudioLoop() }.apply {
            name = "WarMusicThread"
            isDaemon = true
            priority = Thread.NORM_PRIORITY
        }
        workerThread = t
        t.start()
    }

    private fun semitoneFreq(baseHz: Double, semitones: Int): Double =
        baseHz * 2.0.pow(semitones / 12.0)

    private fun runAudioLoop() {
        var track: AudioTrack? = null
        try {
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(chunkSamples * 2)

            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            track.play()

            val buffer = ShortArray(chunkSamples)
            var spec = buildTrackSpec(currentTrackId, isBossTrack)
            trackDirty = false

            var sampleIndex: Long = 0
            val noiseRng = Random(42)

            // Active voice states
            var stepSamples = ((sampleRate * 60.0) / (spec.bpm * 4.0)).toInt().coerceAtLeast(1200)
            var currentStep = -1
            var melFreq = spec.rootHz * 4.0
            var melAge = 10.0
            var drumType = 0
            var drumAge = 10.0
            var bassFreq = spec.rootHz
            var bassAge = 10.0
            var brassFreq = spec.rootHz * 2.0
            var melPhase = 0.0
            var bassPhase = 0.0
            var brassPhase = 0.0
            var fifthPhase = 0.0

            val invSr = 1.0 / sampleRate

            while (running && !paused && storage.musicEnabled) {
                if (trackDirty) {
                    spec = buildTrackSpec(currentTrackId, isBossTrack)
                    stepSamples = ((sampleRate * 60.0) / (spec.bpm * 4.0)).toInt().coerceAtLeast(1200)
                    currentStep = -1
                    trackDirty = false
                }

                for (i in 0 until chunkSamples) {
                    val stepIdx = ((sampleIndex / stepSamples) % 32L).toInt()
                    if (stepIdx != currentStep) {
                        currentStep = stepIdx
                        val grooveHit = spec.groove[stepIdx % 16]
                        if (grooveHit > 0) {
                            drumType = grooveHit
                            drumAge = 0.0
                        }

                        val barIdx = stepIdx / 8
                        val chordDeg = spec.chordRoots[barIdx % spec.chordRoots.size]
                        val chordSemi = spec.scale[chordDeg % spec.scale.size]
                        brassFreq = semitoneFreq(spec.rootHz * 2.0, chordSemi)

                        // Galloping bass ostinato on driving beats
                        if (stepIdx % 2 == 0) {
                            bassFreq = semitoneFreq(spec.rootHz, chordSemi + if (stepIdx % 4 == 2) 7 else 0)
                            bassAge = 0.0
                        }

                        // Arabian Oud/String War Melody note
                        val deg = spec.melodySteps[stepIdx]
                        if (deg >= 0) {
                            val semi = spec.scale[deg % spec.scale.size]
                            melFreq = semitoneFreq(spec.rootHz * spec.octaveMul, semi)
                            melAge = 0.0
                        }
                    }

                    // 1. War Drums + Darbuka Percussion
                    var drumSample = 0.0
                    if (drumAge < 0.24) {
                        when (drumType) {
                            3 -> { // Heavy booming war drum (Taiko + Dum)
                                val f = 44.0 + 78.0 * exp(-drumAge * 26.0)
                                val body = sin(2.0 * PI * f * drumAge) * exp(-drumAge * 10.5)
                                val snap = (noiseRng.nextDouble() * 2.0 - 1.0) * exp(-drumAge * 58.0) * 0.35
                                drumSample = (body + snap) * 0.56
                            }
                            1 -> { // Medium war drum / dum
                                val f = 58.0 + 62.0 * exp(-drumAge * 24.0)
                                drumSample = sin(2.0 * PI * f * drumAge) * exp(-drumAge * 13.0) * 0.42
                            }
                            2 -> { // Crisp Darbuka Tak
                                val rim = sin(2.0 * PI * 480.0 * drumAge) * exp(-drumAge * 42.0) * 0.45
                                val slap = (noiseRng.nextDouble() * 2.0 - 1.0) * exp(-drumAge * 54.0) * 0.55
                                drumSample = (rim + slap) * 0.28
                            }
                        }
                    }

                    // 2. Driving Bass Ostinato
                    bassPhase += 2.0 * PI * bassFreq * invSr
                    if (bassPhase > 2.0 * PI) bassPhase -= 2.0 * PI
                    val bassEnv = exp(-bassAge * 9.5)
                    val bassSample = (sin(bassPhase) + 0.35 * sin(bassPhase * 2.0)) * bassEnv * 0.22

                    // 3. Epic War Brass Horn Power-Fifth Pad
                    brassPhase += 2.0 * PI * brassFreq * invSr
                    fifthPhase += 2.0 * PI * (brassFreq * 1.4983) * invSr
                    if (brassPhase > 2.0 * PI) brassPhase -= 2.0 * PI
                    if (fifthPhase > 2.0 * PI) fifthPhase -= 2.0 * PI
                    val brassWave = 0.55 * sin(brassPhase) + 0.25 * sin(brassPhase * 2.0) + 0.14 * sin(brassPhase * 3.0)
                    val fifthWave = 0.45 * sin(fifthPhase) + 0.20 * sin(fifthPhase * 2.0)
                    val brassSample = (brassWave + fifthWave * 0.72) * 0.13

                    // 4. Arabian Oud / War Strings Lead (with gentle vibrato)
                    val vib = 1.0 + 0.008 * sin(2.0 * PI * 5.8 * melAge)
                    melPhase += 2.0 * PI * melFreq * vib * invSr
                    if (melPhase > 2.0 * PI) melPhase -= 2.0 * PI
                    val melEnv = (1.0 - exp(-melAge * 95.0)) * exp(-melAge * 5.2)
                    val melWave = 0.62 * sin(melPhase) + 0.26 * sin(melPhase * 2.0) + 0.12 * sin(melPhase * 3.0)
                    val melSample = melWave * melEnv * 0.26

                    // Warm soft-clipped master mix (kept balanced beneath SFX!)
                    val mixed = tanh((drumSample + bassSample + brassSample + melSample) * 1.15) * 0.34
                    buffer[i] = (mixed * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()

                    sampleIndex++
                    drumAge += invSr
                    bassAge += invSr
                    melAge += invSr
                }

                track.write(buffer, 0, chunkSamples)
            }
        } catch (_: Throwable) {
        } finally {
            try {
                track?.stop()
                track?.release()
            } catch (_: Throwable) {
            }
        }
    }
}
