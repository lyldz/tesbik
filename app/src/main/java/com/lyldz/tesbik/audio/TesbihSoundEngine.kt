package com.lyldz.tesbik.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.lyldz.tesbik.data.BeadMaterial
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tanh

/**
 * In-memory, low-latency collision sound engine.
 *
 * Waveforms are synthesized once at startup by [TesbihSoundSynth] for each of
 * the five bead materials (five micro-variants each plus a milestone/durak
 * event), then mixed on a dedicated background thread into a single streaming
 * AudioTrack. No audio files or network access are used.
 *
 * Playback adds natural variation: consecutive hits never reuse the same
 * variant, each hit gets +/-4% pitch and +/-3% level, and impact speed drives
 * both gain and a cascaded one-pole low-pass brightness (slow pull = warmer
 * and softer, fast pull = brighter and sharper). Up to 16 voices overlap so
 * rapid pulls never cut each other off, and a soft-knee limiter on the mix bus
 * keeps overlapping hits from ever hard-clipping.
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
    private val levelRandom = Random(0x51F3A7)
    private val variantLock = Any()
    private val lastVariantIndex = IntArray(BeadMaterial.values().size) { -1 }

    private val normalWaves: Map<BeadMaterial, Array<ShortArray>>
    private val milestoneWaves: Map<BeadMaterial, ShortArray>

    init {
        val bank = TesbihSoundSynth.synthesizeBank()
        normalWaves = BeadMaterial.values().associateWith { material ->
            bank.normal.getValue(material).toTypedArray()
        }
        milestoneWaves = bank.milestone
        renderer = try {
            MixRenderer()
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Plays one collision. Milestone / round-complete hits play the fuller,
     * double-contact durak event instead of a normal bead click.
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
            val gain = (0.84f + 0.16f * impact).coerceIn(0.84f, 1f)
            val milestonePitch = 0.985f + pitchRandom.nextFloat() * 0.03f
            val milestoneCutoff = cutoffForImpact(impact)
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
        val impactGain = 0.55f + 0.45f * impact
        val levelVariation = 0.97f + 0.06f * levelRandom.nextFloat() // +/-3%
        val gain = (impactGain * levelVariation).coerceIn(0f, 1.05f)
        val pitchVariation = 0.96f + pitchRandom.nextFloat() * 0.08f // +/-4%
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
     * AudioTrack. Each collision voice runs through a cascaded one-pole
     * low-pass whose cutoff is picked from the impact speed, and the mix bus
     * goes through a soft-knee limiter before quantization.
     */
    private class MixRenderer {
        private val sampleRate = TesbihSoundSynth.SAMPLE_RATE
        private val chunkFrames = 128
        private val maxVoices = 16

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
                    val lowLatency = buildTrack(attributes, format, bufferBytes, lowLatency = true)
                    if (lowLatency != null) {
                        lowLatency
                    } else {
                        buildTrack(attributes, format, bufferBytes, lowLatency = false)
                    }
                }
            } catch (_: Throwable) {
                null
            }
        }

        private fun buildTrack(
            attributes: AudioAttributes,
            format: AudioFormat,
            bufferBytes: Int,
            lowLatency: Boolean
        ): AudioTrack? {
            var created: AudioTrack? = null
            try {
                val builder = AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(bufferBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                if (lowLatency) {
                    builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                }
                created = builder.build()
                if (created.state == AudioTrack.STATE_INITIALIZED) {
                    return created
                }
            } catch (_: Throwable) {
                // Fall through to cleanup/retry without low-latency mode.
            }
            if (created != null) {
                try {
                    created.release()
                } catch (_: Throwable) {
                }
            }
            return null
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
            val mix = FloatArray(chunkFrames)
            try {
                while (running) {
                    var hasAudio = false
                    synchronized(voiceLock) {
                        if (voices.isNotEmpty()) {
                            hasAudio = true
                            mixVoices(buffer, mix)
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

        private fun mixVoices(buffer: ShortArray, mix: FloatArray) {
            mix.fill(0f)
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
                    mix[frame] += lp2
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
            for (i in 0 until buffer.size) {
                buffer[i] = softLimitSample(mix[i])
            }
        }
    }

    internal companion object {
        const val MIN_BRIGHTNESS_CUTOFF_HZ = 4_200f
        const val MAX_BRIGHTNESS_CUTOFF_HZ = 19_000f

        /** Soft-knee ceiling below full scale so the mix bus never hard-clips. */
        const val LIMITER_THRESHOLD_FRACTION = 0.925f
        const val LIMITER_CEILING_FRACTION = 0.975f

        fun cutoffForImpact(impact: Float): Float {
            val clamped = if (impact.isFinite()) impact.coerceIn(0f, 1f) else 0.5f
            val ratio = MAX_BRIGHTNESS_CUTOFF_HZ / MIN_BRIGHTNESS_CUTOFF_HZ
            return (MIN_BRIGHTNESS_CUTOFF_HZ * ratio.pow(clamped))
                .coerceIn(MIN_BRIGHTNESS_CUTOFF_HZ, MAX_BRIGHTNESS_CUTOFF_HZ)
        }

        /**
         * Transparent (linear) below the threshold; compresses smoothly with
         * tanh above it so overlapping voices stay below 0.975 full scale.
         */
        fun softLimitSample(value: Float): Short {
            if (!value.isFinite()) return 0
            val fullScale = Short.MAX_VALUE.toFloat()
            val threshold = fullScale * LIMITER_THRESHOLD_FRACTION
            val ceiling = fullScale * LIMITER_CEILING_FRACTION
            val magnitude = abs(value)
            val limited = if (magnitude <= threshold) {
                magnitude
            } else {
                val room = (ceiling - threshold).coerceAtLeast(1f)
                threshold + room * tanh(((magnitude - threshold) / room).toDouble()).toFloat()
            }
            val signed = if (value < 0f) -limited else limited
            return signed.roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt() + 1, Short.MAX_VALUE.toInt() - 1)
                .toShort()
        }
    }
}
