package com.lyldz.tesbik.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.lyldz.tesbik.data.BeadMaterial
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/**
 * In-memory, low-latency collision sound engine.
 *
 * All waveform data is synthesized once at startup for each of the five bead
 * materials, then mixed on a dedicated background thread into a single
 * streaming AudioTrack. No audio files or network access are used.
 *
 * The acoustic model is a dry, physical tesbih click ("tik-tak") instead of a
 * musical tone:
 *  1. a 0.4-1.5 ms band-passed contact crack,
 *  2. fast decaying, inharmonic material body modes (3.5-15 ms),
 *  3. a subtle second contact / chain rattle 7-13 ms later at 16-26% level.
 *
 * Each material owns four micro-variants (different noise seed, slight
 * frequency drift and rattle delay); consecutive hits never reuse the same
 * variant and every hit gets +/-5% playback pitch plus a low-pass brightness
 * controlled by the impact speed. Milestone / round-complete hits are a dry
 * low "tak", a short 14-22 ms metallic durak "tin" and a soft settling "tik"
 * 48 ms later, decaying within ~115 ms - never a long chime.
 *
 * Every public entry point is crash-protected: if the device refuses to create
 * an audio track the engine silently becomes a no-op.
 */
class TesbihSoundEngine {

    private val lock = Any()
    private var released = false
    private var renderer: MixRenderer? = null

    private val selectionRandom = Random(0x7E5B1C)
    private val pitchRandom = Random(0x3A2D91)
    private val variantLock = Any()
    private val lastVariantIndex = IntArray(BeadMaterial.values().size) { -1 }

    private val normalWaves: Map<BeadMaterial, Array<ShortArray>>
    private val milestoneWaves: Map<BeadMaterial, ShortArray>

    init {
        normalWaves = BeadMaterial.values().associateWith { material ->
            Array(VARIANT_COUNT) { variantIndex -> synthesizeHit(material, variantIndex) }
        }
        milestoneWaves = BeadMaterial.values().associateWith { material ->
            synthesizeMilestone(material)
        }
        renderer = try {
            MixRenderer()
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Plays one collision. [impactSpeedNormalized] drives both the gain and the
     * low-pass brightness (slow pull = warmer and softer, fast pull = brighter
     * and sharper). Each material cycles through four synthesized variants and
     * adds a deterministic +/-5% pitch variation. Milestone / round-complete
     * hits play the full durak "tak + tin + settling tik" event instead.
     */
    fun playCollision(
        material: BeadMaterial,
        impactSpeedNormalized: Float,
        isMilestone: Boolean = false,
        isRoundComplete: Boolean = false
    ) {
        if (released) return
        val impact = if (impactSpeedNormalized.isFinite()) {
            impactSpeedNormalized.coerceIn(0f, 1f)
        } else {
            0.5f
        }
        val activeRenderer = renderer ?: return

        if (isMilestone || isRoundComplete) {
            val milestone = milestoneWaves[material] ?: return
            val gain = (0.80f + 0.20f * impact).coerceIn(0.80f, 1f)
            val milestonePitch = 0.985f + pitchRandom.nextFloat() * 0.03f
            val milestoneCutoff = 8_000f + 11_000f * impact
            activeRenderer.enqueue(milestone, gain, milestonePitch, milestoneCutoff)
            return
        }

        val variants = normalWaves[material] ?: return
        val variantIndex = synchronized(variantLock) {
            val previous = lastVariantIndex[material.ordinal]
            var next = selectionRandom.nextInt(variants.size)
            if (variants.size > 1 && next == previous) {
                next = (next + 1 + selectionRandom.nextInt(variants.size - 1)) % variants.size
            }
            lastVariantIndex[material.ordinal] = next
            next
        }
        val wave = variants[variantIndex]
        val gain = 0.48f + 0.52f * impact
        val pitchVariation = 0.95f + pitchRandom.nextFloat() * 0.10f // +/-5%
        val cutoff = cutoffForImpact(impact)
        activeRenderer.enqueue(wave, gain, pitchVariation, cutoff)
    }

    /** Stops the audio thread and releases the native AudioTrack. Safe to call twice. */
    fun release() {
        synchronized(lock) {
            if (released) return
            released = true
            val activeRenderer = renderer
            renderer = null
            try {
                activeRenderer?.release()
            } catch (_: Throwable) {
                // Ignore shutdown errors.
            }
        }
    }

    private class Voice(
        val pcm: ShortArray,
        val gain: Float,
        val step: Float,
        val lowPassAlpha: Float
    ) {
        var position: Float = 0f
        var lowPass1: Float = 0f
        var lowPass2: Float = 0f
    }

    /**
     * Software mixer writing 16-bit mono PCM at 44.1 kHz to a streaming
     * AudioTrack with a small buffer (~several milliseconds of frames).
     * Each collision voice runs through a cascaded one-pole low-pass whose
     * cutoff is picked by the caller from the impact speed.
     */
    private class MixRenderer {
        private val sampleRate = 44_100
        private val chunkFrames = 256
        private val maxVoices = 12

        private val voiceLock = Any()
        private val voices = ArrayDeque<Voice>()
        @Volatile
        private var running = true

        private val track: AudioTrack?
        private val thread: Thread?

        init {
            val created = createTrack()
            if (created != null && startTrack(created)) {
                track = created
                thread = Thread({ renderLoop(created) }, "tesbih-audio").apply {
                    isDaemon = true
                    try {
                        priority = Thread.NORM_PRIORITY + 2
                    } catch (_: Throwable) {
                        // Keep default priority.
                    }
                    start()
                }
            } else {
                track = null
                thread = null
                if (created != null) {
                    try {
                        created.release()
                    } catch (_: Throwable) {
                        // Ignore.
                    }
                }
            }
        }

        fun enqueue(pcm: ShortArray, gain: Float, pitch: Float, cutoffHz: Float) {
            if (!running || pcm.isEmpty()) return
            val safeGain = if (gain.isFinite()) gain.coerceIn(0f, 1.5f) else 0.7f
            val safePitch = if (pitch.isFinite()) pitch.coerceIn(0.5f, 2f) else 1f
            val safeCutoff = if (cutoffHz.isFinite()) {
                cutoffHz.coerceIn(400f, sampleRate * 0.45f)
            } else {
                sampleRate * 0.45f
            }
            val alpha = (1.0 - exp(-2.0 * PI * safeCutoff / sampleRate)).toFloat()
                .coerceIn(0.02f, 0.99f)
            synchronized(voiceLock) {
                if (voices.size >= maxVoices) {
                    voices.removeFirst()
                }
                voices.addLast(Voice(pcm, safeGain, safePitch, alpha))
            }
        }

        fun release() {
            running = false
            val activeTrack = track
            if (activeTrack != null) {
                try {
                    activeTrack.pause()
                } catch (_: Throwable) {
                }
                try {
                    activeTrack.flush()
                } catch (_: Throwable) {
                }
                try {
                    activeTrack.stop()
                } catch (_: Throwable) {
                }
            }
            thread?.interrupt()
            try {
                thread?.join(150)
            } catch (_: Throwable) {
                // Ignore.
            }
            synchronized(voiceLock) {
                voices.clear()
            }
            if (activeTrack != null) {
                try {
                    activeTrack.release()
                } catch (_: Throwable) {
                }
            }
        }

        private fun createTrack(): AudioTrack? {
            return try {
                val minBuffer = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                if (minBuffer <= 0) {
                    null
                } else {
                    val bufferBytes = maxOf(minBuffer, chunkFrames * 2 * 4)
                    val attributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                    val format = AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                    val created = AudioTrack.Builder()
                        .setAudioAttributes(attributes)
                        .setAudioFormat(format)
                        .setBufferSizeInBytes(bufferBytes)
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build()
                    if (created.state == AudioTrack.STATE_INITIALIZED) {
                        created
                    } else {
                        try {
                            created.release()
                        } catch (_: Throwable) {
                        }
                        null
                    }
                }
            } catch (_: Throwable) {
                null
            }
        }

        private fun startTrack(created: AudioTrack): Boolean {
            return try {
                created.play()
                true
            } catch (_: Throwable) {
                false
            }
        }

        private fun renderLoop(activeTrack: AudioTrack) {
            val buffer = ShortArray(chunkFrames)
            try {
                while (running) {
                    var hasAudio = false
                    synchronized(voiceLock) {
                        if (voices.isNotEmpty()) {
                            hasAudio = true
                            mixVoices(buffer)
                        }
                    }
                    if (!hasAudio) {
                        buffer.fill(0)
                    }
                    val written = activeTrack.write(buffer, 0, buffer.size)
                    if (written < 0) {
                        break
                    }
                }
            } catch (_: Throwable) {
                // Audio failures must never crash the app.
            }
        }

        private fun mixVoices(buffer: ShortArray) {
            buffer.fill(0)
            var voiceIndex = 0
            while (voiceIndex < voices.size) {
                val voice = voices[voiceIndex]
                val pcm = voice.pcm
                val lastIndex = pcm.size - 1
                var position = voice.position
                var frame = 0
                var finished = false
                while (frame < buffer.size) {
                    if (position >= lastIndex) {
                        finished = true
                        break
                    }
                    val index = position.toInt()
                    val fraction = position - index
                    val sample0 = pcm[index].toFloat()
                    val sample1 = pcm[index + 1].toFloat()
                    val interpolated = (sample0 + (sample1 - sample0) * fraction) * voice.gain
                    // Cascaded one-pole low-pass for impact-driven brightness.
                    val lp1 = voice.lowPass1 + voice.lowPassAlpha * (interpolated - voice.lowPass1)
                    val lp2 = voice.lowPass2 + voice.lowPassAlpha * (lp1 - voice.lowPass2)
                    voice.lowPass1 = lp1
                    voice.lowPass2 = lp2
                    val mixed = buffer[frame] + lp2.toInt()
                    buffer[frame] = mixed.coerceIn(
                        Short.MIN_VALUE.toInt(),
                        Short.MAX_VALUE.toInt()
                    ).toShort()
                    position += voice.step
                    frame++
                }
                if (finished) {
                    voices.removeAt(voiceIndex)
                } else {
                    voice.position = position
                    voiceIndex++
                }
            }
        }
    }

    private data class Mode(
        val freqHz: Float,
        val amplitude: Float,
        val decaySec: Float
    )

    private data class MaterialProfile(
        val crackCenterHz: Float,
        val crackQ: Float,
        val crackDecaySec: Float,
        val crackAmp: Float,
        val modes: List<Mode>,
        val rattleDelaySec: Float,
        val rattleGain: Float,
        val rattlePitch: Float,
        val rattleDecayScale: Float,
        val durationSec: Float,
        val drive: Float,
        val seed: Long
    )

    private data class MilestoneProfile(
        val lowBodyHz: Float,
        val lowBodyAmp: Float,
        val lowBodyDecaySec: Float,
        val ringHz: Float,
        val ringDecaySec: Float
    )

    private fun hitProfile(material: BeadMaterial): MaterialProfile = when (material) {
        // Sıkma Kehribar: warm, dry resin "tok-tik"; soft rattle tick.
        BeadMaterial.KEHRIBAR -> MaterialProfile(
            crackCenterHz = 2_150f,
            crackQ = 1.15f,
            crackDecaySec = 0.0010f,
            crackAmp = 2.20f,
            modes = listOf(
                Mode(760f, 0.85f, 0.0105f),
                Mode(1_040f, 0.62f, 0.0090f),
                Mode(1_610f, 0.48f, 0.0072f),
                Mode(2_380f, 0.32f, 0.0055f)
            ),
            rattleDelaySec = 0.0100f,
            rattleGain = 0.20f,
            rattlePitch = 1.10f,
            rattleDecayScale = 0.62f,
            durationSec = 0.034f,
            drive = 1.15f,
            seed = 101L
        )
        // Doğal İnci: hard, bright porcelain "tik"; thin crisp secondary.
        BeadMaterial.INCI -> MaterialProfile(
            crackCenterHz = 3_850f,
            crackQ = 1.60f,
            crackDecaySec = 0.00055f,
            crackAmp = 2.60f,
            modes = listOf(
                Mode(1_850f, 0.26f, 0.0065f),
                Mode(2_950f, 0.78f, 0.0062f),
                Mode(4_120f, 0.60f, 0.0052f),
                Mode(5_050f, 0.42f, 0.0042f)
            ),
            rattleDelaySec = 0.0075f,
            rattleGain = 0.17f,
            rattlePitch = 1.16f,
            rattleDecayScale = 0.55f,
            durationSec = 0.024f,
            drive = 1.00f,
            seed = 202L
        )
        // Oltu Taşı: dry, matte mineral "tik-tak"; distinct lower second tak.
        BeadMaterial.OLTU -> MaterialProfile(
            crackCenterHz = 2_750f,
            crackQ = 1.00f,
            crackDecaySec = 0.0008f,
            crackAmp = 2.40f,
            modes = listOf(
                Mode(820f, 0.85f, 0.0078f),
                Mode(1_980f, 0.66f, 0.0068f),
                Mode(2_790f, 0.54f, 0.0058f),
                Mode(3_880f, 0.42f, 0.0048f)
            ),
            rattleDelaySec = 0.0090f,
            rattleGain = 0.24f,
            rattlePitch = 0.92f,
            rattleDecayScale = 0.65f,
            durationSec = 0.030f,
            drive = 1.10f,
            seed = 303L
        )
        // Kuka Ağacı: full, dry coconut wood "tak"; full low second tak.
        BeadMaterial.KUKA -> MaterialProfile(
            crackCenterHz = 1_650f,
            crackQ = 0.80f,
            crackDecaySec = 0.0013f,
            crackAmp = 1.80f,
            modes = listOf(
                Mode(540f, 0.95f, 0.0115f),
                Mode(790f, 0.72f, 0.0100f),
                Mode(1_130f, 0.55f, 0.0088f),
                Mode(1_390f, 0.40f, 0.0078f),
                Mode(2_340f, 0.20f, 0.0055f)
            ),
            rattleDelaySec = 0.0115f,
            rattleGain = 0.26f,
            rattlePitch = 0.86f,
            rattleDecayScale = 0.70f,
            durationSec = 0.042f,
            drive = 1.20f,
            seed = 404L
        )
        // Zümrüt Yeşim: dense, cold stone "tink-tik"; clear short stone modes, no bell.
        BeadMaterial.YESIM -> MaterialProfile(
            crackCenterHz = 3_150f,
            crackQ = 1.80f,
            crackDecaySec = 0.0007f,
            crackAmp = 2.40f,
            modes = listOf(
                Mode(1_320f, 0.28f, 0.0145f),
                Mode(2_180f, 0.80f, 0.0135f),
                Mode(2_940f, 0.62f, 0.0115f),
                Mode(3_810f, 0.50f, 0.0095f),
                Mode(4_460f, 0.38f, 0.0078f)
            ),
            rattleDelaySec = 0.0105f,
            rattleGain = 0.19f,
            rattlePitch = 0.93f,
            rattleDecayScale = 0.55f,
            durationSec = 0.038f,
            drive = 1.00f,
            seed = 505L
        )
    }

    private fun milestoneProfile(material: BeadMaterial): MilestoneProfile = when (material) {
        BeadMaterial.KEHRIBAR -> MilestoneProfile(230f, 0.80f, 0.019f, 2_760f, 0.018f)
        BeadMaterial.INCI -> MilestoneProfile(310f, 0.62f, 0.015f, 3_920f, 0.016f)
        BeadMaterial.OLTU -> MilestoneProfile(215f, 0.85f, 0.017f, 2_680f, 0.017f)
        BeadMaterial.KUKA -> MilestoneProfile(185f, 0.95f, 0.022f, 2_320f, 0.021f)
        BeadMaterial.YESIM -> MilestoneProfile(280f, 0.65f, 0.018f, 3_180f, 0.019f)
    }

    private fun synthesizeHit(material: BeadMaterial, variantIndex: Int): ShortArray {
        val profile = hitProfile(material)
        val random = Random(profile.seed + variantIndex * 7_919L + 17L)
        val pitchDrift = 1f + (random.nextFloat() - 0.5f) * 0.05f // +/-2.5%
        val sampleCount = (profile.durationSec * SAMPLE_RATE).toInt().coerceAtLeast(64)

        // Layers 1 + 2: dry contact crack + tight inharmonic body modes.
        val main = renderDryHit(
            lengthSamples = sampleCount,
            crackCenterHz = profile.crackCenterHz * pitchDrift,
            crackQ = profile.crackQ * (0.92f + 0.16f * random.nextFloat()),
            crackDecaySec = profile.crackDecaySec * (0.88f + 0.24f * random.nextFloat()),
            crackAmp = profile.crackAmp,
            modes = profile.modes,
            pitchScale = pitchDrift,
            modeDecayScale = 1f,
            random = random,
            noiseSeed = profile.seed * 31L + variantIndex * 1_013L
        )

        // Layer 3: subtle micro second contact / chain rattle 7-13 ms later,
        // scaled to an exact 16-26% of the main hit peak.
        val rattleDelaySec = (profile.rattleDelaySec + (random.nextFloat() - 0.5f) * 0.0018f)
            .coerceIn(MIN_RATTLE_DELAY_SEC, MAX_RATTLE_DELAY_SEC)
        val rattleDelaySamples = (rattleDelaySec * SAMPLE_RATE).toInt()
            .coerceIn(1, (sampleCount - 32).coerceAtLeast(1))
        val rattleGain = (profile.rattleGain * (0.92f + 0.16f * random.nextFloat()))
            .coerceIn(MIN_RATTLE_GAIN, MAX_RATTLE_GAIN)
        val rattlePitch = profile.rattlePitch * (0.97f + 0.06f * random.nextFloat())
        val rattleLength = (sampleCount - rattleDelaySamples).coerceAtLeast(32)
        val rattle = renderDryHit(
            lengthSamples = rattleLength,
            crackCenterHz = profile.crackCenterHz * pitchDrift * rattlePitch,
            crackQ = profile.crackQ * 1.05f,
            crackDecaySec = profile.crackDecaySec * 0.85f,
            crackAmp = profile.crackAmp * 0.9f,
            modes = profile.modes,
            pitchScale = pitchDrift * rattlePitch,
            modeDecayScale = profile.rattleDecayScale,
            random = random,
            noiseSeed = profile.seed * 53L + variantIndex * 2_027L
        )

        val mainPeak = maxAbs(main)
        val rattlePeak = maxAbs(rattle)
        if (mainPeak > 0.0001f && rattlePeak > 0.0001f) {
            val rattleScale = (mainPeak * rattleGain) / rattlePeak
            for (i in rattle.indices) {
                main[rattleDelaySamples + i] += rattle[i] * rattleScale
            }
        }

        return finishWave(
            buffer = main,
            drive = profile.drive,
            sampleRate = SAMPLE_RATE,
            peakTarget = 0.86f,
            attackSec = 0f,
            fadeSec = 0.0025f
        )
    }

    /**
     * Durak / round completion: full low "tak" + short (14-22 ms) metallic
     * durak "tin" + soft settling "tik" 48 ms later. Everything decays within
     * ~115 ms, with no long chime or fifth.
     */
    private fun synthesizeMilestone(material: BeadMaterial): ShortArray {
        val profile = hitProfile(material)
        val milestone = milestoneProfile(material)
        val sampleCount = (MILESTONE_DURATION_SEC * SAMPLE_RATE).toInt().coerceAtLeast(1_024)
        val random = Random(profile.seed * 97L + 0x51ED)

        // 1) Fuller, lower "tak" where the bead meets the durak ring.
        val takModes = ArrayList<Mode>(profile.modes.size + 1)
        takModes.add(Mode(milestone.lowBodyHz, milestone.lowBodyAmp, milestone.lowBodyDecaySec))
        takModes.addAll(profile.modes)
        val tak = renderDryHit(
            lengthSamples = sampleCount,
            crackCenterHz = profile.crackCenterHz * 0.72f,
            crackQ = profile.crackQ * 0.85f,
            crackDecaySec = profile.crackDecaySec * 1.25f,
            crackAmp = profile.crackAmp * 0.95f,
            modes = takModes,
            pitchScale = 0.86f,
            modeDecayScale = 1.45f,
            random = random,
            noiseSeed = profile.seed * 131L + 7L
        )
        val takPeak = maxAbs(tak)
        val buffer = FloatArray(sampleCount)
        if (takPeak > 0.0001f) {
            for (i in buffer.indices) {
                buffer[i] += tak[i]
            }
        }

        // 2) Fine metallic / warm durak "tin" resonance, 14-22 ms decay.
        val ring = renderMilestoneRing(sampleCount, milestone.ringHz, milestone.ringDecaySec, random)
        mixNormalizedLayer(buffer, ring, offset = 0, targetPeak = takPeak * MILESTONE_TIN_LEVEL)

        // 3) Soft settling "tik" 48 ms later as the bead drops onto the stack.
        val settleOffset = (MILESTONE_SETTLE_DELAY_SEC * SAMPLE_RATE).toInt()
            .coerceIn(0, sampleCount - 64)
        val settleModes = ArrayList<Mode>(profile.modes.size + 1)
        settleModes.add(
            Mode(
                freqHz = milestone.lowBodyHz * 0.92f,
                amplitude = milestone.lowBodyAmp * 0.85f,
                decaySec = milestone.lowBodyDecaySec * 0.85f
            )
        )
        settleModes.addAll(profile.modes)
        val settle = renderDryHit(
            lengthSamples = sampleCount - settleOffset,
            crackCenterHz = profile.crackCenterHz * 0.68f,
            crackQ = profile.crackQ * 0.90f,
            crackDecaySec = profile.crackDecaySec * 0.95f,
            crackAmp = profile.crackAmp * 0.80f,
            modes = settleModes,
            pitchScale = 0.82f,
            modeDecayScale = 0.85f,
            random = random,
            noiseSeed = profile.seed * 173L + 11L
        )
        mixNormalizedLayer(
            buffer,
            settle,
            offset = settleOffset,
            targetPeak = takPeak * MILESTONE_SETTLE_LEVEL
        )

        return finishWave(
            buffer = buffer,
            drive = 1.05f,
            sampleRate = SAMPLE_RATE,
            peakTarget = 0.90f,
            attackSec = 0f,
            fadeSec = 0.006f
        )
    }

    private fun renderDryHit(
        lengthSamples: Int,
        crackCenterHz: Float,
        crackQ: Float,
        crackDecaySec: Float,
        crackAmp: Float,
        modes: List<Mode>,
        pitchScale: Float,
        modeDecayScale: Float,
        random: Random,
        noiseSeed: Long
    ): FloatArray {
        val buffer = FloatArray(lengthSamples.coerceAtLeast(1))
        addCrack(buffer, crackCenterHz, crackQ, crackDecaySec, crackAmp, noiseSeed)
        addBodyModes(buffer, modes, pitchScale, modeDecayScale, random)
        applyAttackRamp(buffer)
        return buffer
    }

    /**
     * Layer 1: band-passed noise burst with a 0.4-1.5 ms exponential decay.
     * The burst is peak-normalized to [amplitude] so the crack stays crisp
     * against the body modes.
     */
    private fun addCrack(
        buffer: FloatArray,
        centerHz: Float,
        q: Float,
        decaySec: Float,
        amplitude: Float,
        noiseSeed: Long
    ) {
        val clampedCenter = centerHz.coerceIn(200f, SAMPLE_RATE * 0.42f)
        val w0 = 2.0 * PI * clampedCenter / SAMPLE_RATE
        val alpha = sin(w0) / (2.0 * q.coerceAtLeast(0.4f))
        val cosW0 = cos(w0)
        val a0 = 1.0 + alpha
        val b0 = (alpha / a0).toFloat()
        val b2 = (-alpha / a0).toFloat()
        val a1 = (-2.0 * cosW0 / a0).toFloat()
        val a2 = ((1.0 - alpha) / a0).toFloat()

        val length = min(buffer.size, (decaySec * 8f * SAMPLE_RATE).toInt().coerceAtLeast(64))
        val burst = FloatArray(length)
        val noise = Random(noiseSeed)
        var x1 = 0f
        var x2 = 0f
        var y1 = 0f
        var y2 = 0f
        var peak = 0f
        for (i in 0 until length) {
            val white = noise.nextFloat() * 2f - 1f
            val filtered = b0 * white + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1
            x1 = white
            y2 = y1
            y1 = filtered
            val t = i.toFloat() / SAMPLE_RATE
            val envelope = exp(-t / decaySec)
            val fadeTail = 1f - i.toFloat() / length
            val sample = filtered * envelope * fadeTail
            burst[i] = sample
            val magnitude = abs(sample)
            if (magnitude > peak) peak = magnitude
        }
        if (peak <= 0.0001f) return
        val scale = amplitude / peak
        for (i in 0 until length) {
            buffer[i] += burst[i] * scale
        }
    }

    /**
     * Layer 2: 3-5 tight inharmonic resonances, all with 3.5-15 ms decays.
     * Random per-variant phases and small amplitude jitter keep the body dry
     * and non-melodic.
     */
    private fun addBodyModes(
        buffer: FloatArray,
        modes: List<Mode>,
        pitchScale: Float,
        decayScale: Float,
        random: Random
    ) {
        val twoPi = 2.0 * PI
        for (mode in modes) {
            val frequency = (mode.freqHz * pitchScale).toDouble()
            if (frequency < 20.0 || frequency >= SAMPLE_RATE / 2.2) continue
            val omega = twoPi * frequency
            val decay = (mode.decaySec * decayScale).coerceAtLeast(0.0015f)
            val amplitude = mode.amplitude * (0.90f + 0.20f * random.nextFloat())
            val phase = (random.nextFloat() - 0.5f) * 0.4f
            val end = min(buffer.size, (decay * 6.5f * SAMPLE_RATE).toInt().coerceAtLeast(96))
            for (i in 0 until end) {
                val t = i.toFloat() / SAMPLE_RATE
                val envelope = exp(-t / decay)
                buffer[i] += sin(omega * t + phase).toFloat() * amplitude * envelope
            }
        }
    }

    /** Layer 2 for milestones: a short inharmonic metallic durak "tin". */
    private fun renderMilestoneRing(
        sampleCount: Int,
        ringHz: Float,
        ringDecaySec: Float,
        random: Random
    ): FloatArray {
        val buffer = FloatArray(sampleCount)
        val twoPi = 2.0 * PI
        val partials = listOf(
            Triple(ringHz, 1.00f, 1.00f),
            Triple(ringHz * 1.006f, 0.45f, 0.95f),
            Triple(ringHz * 1.37f, 0.40f, 0.92f),
            Triple(ringHz * 1.91f, 0.20f, 0.90f)
        )
        for ((frequency, amplitude, decayScale) in partials) {
            if (frequency >= SAMPLE_RATE / 2.2f) continue
            val omega = twoPi * frequency.toDouble()
            val decay = (ringDecaySec * decayScale).coerceAtLeast(0.010f)
            val phase = random.nextFloat() * 1.2f
            val end = min(buffer.size, (decay * 6.5f * SAMPLE_RATE).toInt().coerceAtLeast(128))
            for (i in 0 until end) {
                val t = i.toFloat() / SAMPLE_RATE
                val envelope = exp(-t / decay)
                buffer[i] += sin(omega * t + phase).toFloat() * amplitude * envelope
            }
        }
        applyAttackRamp(buffer)
        return buffer
    }

    private fun applyAttackRamp(buffer: FloatArray) {
        val rampSamples = (ATTACK_RAMP_SEC * SAMPLE_RATE).toInt().coerceAtLeast(2)
        val limit = min(rampSamples, buffer.size)
        if (limit <= 1) return
        for (i in 0 until limit) {
            buffer[i] *= i.toFloat() / limit
        }
    }

    private fun mixNormalizedLayer(
        destination: FloatArray,
        layer: FloatArray,
        offset: Int,
        targetPeak: Float
    ) {
        if (targetPeak <= 0f) return
        val peak = maxAbs(layer)
        if (peak <= 0.0001f) return
        val scale = targetPeak / peak
        val safeOffset = offset.coerceIn(0, destination.size)
        val count = min(layer.size, destination.size - safeOffset)
        for (i in 0 until count) {
            destination[safeOffset + i] += layer[i] * scale
        }
    }

    private fun maxAbs(buffer: FloatArray): Float {
        var peak = 0f
        for (value in buffer) {
            val magnitude = abs(value)
            if (magnitude > peak) peak = magnitude
        }
        return peak
    }

    private fun finishWave(
        buffer: FloatArray,
        drive: Float,
        sampleRate: Int,
        peakTarget: Float,
        attackSec: Float,
        fadeSec: Float
    ): ShortArray {
        var peak = 0f
        for (value in buffer) {
            val magnitude = abs(value)
            if (magnitude > peak) peak = magnitude
        }
        val normalization = if (peak > 0.0001f) peakTarget / peak else 1f

        // Fade the tail so playback never ends with a click.
        val fadeSamples = (fadeSec * sampleRate).toInt().coerceAtMost(buffer.size / 3)
        val attackSamples = (attackSec * sampleRate).toInt()
        val result = ShortArray(buffer.size)
        for (i in buffer.indices) {
            var sample = buffer[i] * normalization
            if (attackSamples > 1 && i < attackSamples) {
                sample *= i.toFloat() / attackSamples
            }
            val remaining = buffer.size - 1 - i
            if (remaining < fadeSamples && fadeSamples > 0) {
                sample *= remaining.toFloat() / fadeSamples
            }
            val shaped = tanh((sample * drive).toDouble()).toFloat()
            result[i] = (shaped * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return result
    }

    private companion object {
        const val VARIANT_COUNT = 4
        const val SAMPLE_RATE = 44_100

        const val MIN_BRIGHTNESS_CUTOFF_HZ = 2_200f
        const val MAX_BRIGHTNESS_CUTOFF_HZ = 19_500f

        const val MIN_RATTLE_DELAY_SEC = 0.007f
        const val MAX_RATTLE_DELAY_SEC = 0.013f
        const val MIN_RATTLE_GAIN = 0.16f
        const val MAX_RATTLE_GAIN = 0.26f

        const val ATTACK_RAMP_SEC = 0.0001f

        const val MILESTONE_DURATION_SEC = 0.115f
        const val MILESTONE_SETTLE_DELAY_SEC = 0.048f
        const val MILESTONE_TIN_LEVEL = 0.40f
        const val MILESTONE_SETTLE_LEVEL = 0.42f

        fun cutoffForImpact(impact: Float): Float {
            val ratio = MAX_BRIGHTNESS_CUTOFF_HZ / MIN_BRIGHTNESS_CUTOFF_HZ
            return (MIN_BRIGHTNESS_CUTOFF_HZ * ratio.pow(impact.coerceIn(0f, 1f)))
                .coerceIn(MIN_BRIGHTNESS_CUTOFF_HZ, MAX_BRIGHTNESS_CUTOFF_HZ)
        }
    }
}
