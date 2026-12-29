package com.lyldz.tesbik.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.lyldz.tesbik.data.BeadMaterial
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh

/**
 * In-memory, low-latency collision sound engine.
 *
 * All waveform data is synthesized once at startup for each of the five bead
 * materials, then mixed on a dedicated background thread into a single
 * streaming AudioTrack. No audio files or network access are used.
 *
 * Every public entry point is crash-protected: if the device refuses to create
 * an audio track the engine silently becomes a no-op.
 */
class TesbihSoundEngine {

    private val lock = Any()
    private var released = false
    private var renderer: MixRenderer? = null

    private val pitchRandom = Random(0x7E5B1C)
    private val normalWaves: Map<BeadMaterial, ShortArray>
    private val milestoneWaves: Map<BeadMaterial, ShortArray>

    init {
        normalWaves = BeadMaterial.values().associateWith { material -> synthesizeHit(material) }
        milestoneWaves = BeadMaterial.values().associateWith { material -> synthesizeMilestone(material) }
        renderer = try {
            MixRenderer()
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Plays one collision. [impactSpeedNormalized] drives the gain (0..1),
     * each hit gets a deterministic +/-4% pitch variation, and milestone /
     * round-complete hits layer a warm two-tone chime.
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
        val gain = (0.45f + 0.55f * impact).coerceIn(0.45f, 1f)
        val pitchVariation = 0.96f + pitchRandom.nextFloat() * 0.08f // +/-4%
        val normal = normalWaves[material] ?: return
        val activeRenderer = renderer ?: return
        activeRenderer.enqueue(normal, gain, pitchVariation)

        if (isMilestone || isRoundComplete) {
            val chime = milestoneWaves[material] ?: return
            val chimePitch = 0.985f + pitchRandom.nextFloat() * 0.03f
            activeRenderer.enqueue(chime, 0.78f, chimePitch)
        }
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
        val step: Float
    ) {
        var position: Float = 0f
    }

    /**
     * Software mixer writing 16-bit mono PCM at 44.1 kHz to a streaming
     * AudioTrack with a small buffer (~several milliseconds of frames).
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

        fun enqueue(pcm: ShortArray, gain: Float, pitch: Float) {
            if (!running || pcm.isEmpty()) return
            val safeGain = if (gain.isFinite()) gain.coerceIn(0f, 1.5f) else 0.7f
            val safePitch = if (pitch.isFinite()) pitch.coerceIn(0.5f, 2f) else 1f
            synchronized(voiceLock) {
                if (voices.size >= maxVoices) {
                    voices.removeFirst()
                }
                voices.addLast(Voice(pcm, safeGain, safePitch))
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
                    val mixed = buffer[frame] + interpolated.toInt()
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

    private data class Partial(
        val ratio: Float,
        val amplitude: Float,
        val decaySec: Float
    )

    private data class HitProfile(
        val baseFreq: Float,
        val durationSec: Float,
        val partials: List<Partial>,
        val transientAmp: Float,
        val transientDecay: Float,
        val drive: Float,
        val seed: Long
    )

    private fun hitProfile(material: BeadMaterial): HitProfile = when (material) {
        // Warm, mid-high amber clack.
        BeadMaterial.KEHRIBAR -> HitProfile(
            baseFreq = 720f,
            durationSec = 0.12f,
            partials = listOf(
                Partial(1.00f, 1.00f, 0.045f),
                Partial(2.18f, 0.36f, 0.028f),
                Partial(3.42f, 0.16f, 0.016f),
                Partial(0.50f, 0.30f, 0.055f)
            ),
            transientAmp = 0.15f,
            transientDecay = 0.0020f,
            drive = 1.15f,
            seed = 101L
        )
        // Bright porcelain-like pearl ping.
        BeadMaterial.INCI -> HitProfile(
            baseFreq = 1680f,
            durationSec = 0.085f,
            partials = listOf(
                Partial(1.00f, 1.00f, 0.042f),
                Partial(2.76f, 0.48f, 0.022f),
                Partial(4.90f, 0.26f, 0.012f),
                Partial(1.37f, 0.22f, 0.030f)
            ),
            transientAmp = 0.24f,
            transientDecay = 0.0012f,
            drive = 1.0f,
            seed = 202L
        )
        // Hard glassy stone; strong inharmonic partial and sharp click.
        BeadMaterial.OLTU -> HitProfile(
            baseFreq = 2250f,
            durationSec = 0.085f,
            partials = listOf(
                Partial(1.00f, 0.85f, 0.036f),
                Partial(1.47f, 0.55f, 0.030f),
                Partial(2.92f, 0.40f, 0.020f),
                Partial(4.20f, 0.22f, 0.010f)
            ),
            transientAmp = 0.32f,
            transientDecay = 0.0009f,
            drive = 0.95f,
            seed = 303L
        )
        // Muted warm wood.
        BeadMaterial.KUKA -> HitProfile(
            baseFreq = 340f,
            durationSec = 0.15f,
            partials = listOf(
                Partial(1.00f, 1.00f, 0.062f),
                Partial(2.04f, 0.38f, 0.034f),
                Partial(3.12f, 0.16f, 0.018f),
                Partial(0.50f, 0.42f, 0.075f)
            ),
            transientAmp = 0.11f,
            transientDecay = 0.0030f,
            drive = 1.35f,
            seed = 404L
        )
        // Dense crystalline jade with a shimmering ring.
        BeadMaterial.YESIM -> HitProfile(
            baseFreq = 1120f,
            durationSec = 0.16f,
            partials = listOf(
                Partial(1.00f, 1.00f, 0.070f),
                Partial(2.00f, 0.40f, 0.048f),
                Partial(2.98f, 0.30f, 0.034f),
                Partial(4.11f, 0.16f, 0.018f),
                Partial(0.50f, 0.20f, 0.060f)
            ),
            transientAmp = 0.17f,
            transientDecay = 0.0016f,
            drive = 1.05f,
            seed = 505L
        )
    }

    private fun synthesizeHit(material: BeadMaterial): ShortArray {
        val profile = hitProfile(material)
        val sampleRate = 44_100
        val sampleCount = (profile.durationSec * sampleRate).toInt().coerceAtLeast(64)
        val buffer = FloatArray(sampleCount)
        val twoPi = 2.0 * PI

        for (partial in profile.partials) {
            val frequency = profile.baseFreq * partial.ratio
            if (frequency >= sampleRate / 2.2f) continue
            val omega = twoPi * frequency
            for (i in 0 until sampleCount) {
                val t = i.toFloat() / sampleRate
                val envelope = exp(-t / partial.decaySec)
                buffer[i] += sin(omega * t).toFloat() * partial.amplitude * envelope
            }
        }

        // Crisp deterministic noise transient (short high-passed burst).
        val noise = Random(profile.seed)
        var previousNoise = 0f
        for (i in 0 until sampleCount) {
            val t = i.toFloat() / sampleRate
            val envelope = exp(-t / profile.transientDecay)
            val white = noise.nextFloat() * 2f - 1f
            val click = white - previousNoise * 0.6f
            previousNoise = white
            buffer[i] += click * profile.transientAmp * envelope
        }

        return finishWave(buffer, profile.drive, sampleRate, peakTarget = 0.85f, attackSec = 0f)
    }

    /**
     * Warm, calm two-tone chime (root + fifth) with a wooden body partial.
     * Used for durak transitions and completed rounds.
     */
    private fun synthesizeMilestone(material: BeadMaterial): ShortArray {
        val root = when (material) {
            BeadMaterial.KEHRIBAR -> 392.0f
            BeadMaterial.INCI -> 528.0f
            BeadMaterial.OLTU -> 440.0f
            BeadMaterial.KUKA -> 294.0f
            BeadMaterial.YESIM -> 494.0f
        }
        val sampleRate = 44_100
        val sampleCount = (0.42f * sampleRate).toInt()
        val buffer = FloatArray(sampleCount)
        val twoPi = 2.0 * PI
        val partials = listOf(
            Partial(1.00f, 0.70f, 0.28f),
            Partial(1.50f, 0.44f, 0.24f),
            Partial(2.00f, 0.22f, 0.18f),
            Partial(2.98f, 0.12f, 0.12f),
            Partial(0.50f, 0.28f, 0.14f)
        )
        for (partial in partials) {
            val frequency = root * partial.ratio
            if (frequency >= sampleRate / 2.2f) continue
            val omega = twoPi * frequency
            for (i in 0 until sampleCount) {
                val t = i.toFloat() / sampleRate
                val envelope = exp(-t / partial.decaySec)
                buffer[i] += sin(omega * t).toFloat() * partial.amplitude * envelope
            }
        }
        // Gentle soft-thud transient so the chime still feels physical.
        val thudFreq = 180.0f
        for (i in 0 until sampleCount) {
            val t = i.toFloat() / sampleRate
            val envelope = exp(-t / 0.022f)
            buffer[i] += sin(twoPi * thudFreq * t).toFloat() * 0.22f * envelope
        }
        return finishWave(buffer, drive = 0.95f, sampleRate = sampleRate, peakTarget = 0.80f, attackSec = 0.006f)
    }

    private fun finishWave(
        buffer: FloatArray,
        drive: Float,
        sampleRate: Int,
        peakTarget: Float,
        attackSec: Float
    ): ShortArray {
        var peak = 0f
        for (value in buffer) {
            val magnitude = abs(value)
            if (magnitude > peak) peak = magnitude
        }
        val normalization = if (peak > 0.0001f) peakTarget / peak else 1f

        // Fade the tail so playback never ends with a click.
        val fadeSamples = (0.008f * sampleRate).toInt().coerceAtMost(buffer.size / 2)
        val attackSamples = (attackSec * sampleRate).toInt()
        val result = ShortArray(buffer.size)
        for (i in buffer.indices) {
            var sample = buffer[i] * normalization
            if (attackSamples > 0 && i < attackSamples) {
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
}
