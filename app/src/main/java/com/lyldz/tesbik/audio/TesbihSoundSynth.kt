package com.lyldz.tesbik.audio

import com.lyldz.tesbik.data.BeadMaterial
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Pure-JVM procedural synthesis for the tesbih collision sounds.
 *
 * The engine keeps no audio assets: every waveform is synthesized in memory at
 * startup (a few hundred kilobytes) so the APK stays small and the app stays
 * fully offline.
 *
 * Acoustic model (v0.2.1) - a full, warm, material-specific bead-to-bead
 * contact instead of a thin high-frequency tick:
 *  1. a 1.2 ms raised-cosine contact onset (crisp but never a pop),
 *  2. a 225-550 Hz body fundamental plus a slightly detuned partner for
 *     warmth, with 27-40 ms decay so it stays audible on a tiny phone speaker
 *     (which rolls off below ~250-300 Hz),
 *  3. 8 inharmonic upper material modes (7-31 ms decays) and a low-mid impact
 *     thump (band-passed noise, ~10-16 ms) that give body,
 *  4. a short band-passed contact noise burst (2.9-3.6 kHz centre, ~4 ms) for
 *     the tactile "tick" edge without the old thin high-frequency hiss,
 *  5. a faint secondary contact (~7-12 ms later, 24-27%) and a tiny neighbor
 *     bead micro-touch (~14-22 ms, 9-10%), both darker and lower than the main
 *     hit so they read as a physical chain, never as reverb/echo,
 *  6. gentle tanh saturation + peak normalization to 0.90/0.92 full scale,
 *     which lifts RMS and lowers crest factor while guaranteeing no hard
 *     clipping (|sample| stays far below 1.0).
 *
 * Milestone / round completion is a fuller, lower, double-contact durak event:
 * a long-body "tak" at t=0, a short inharmonic metallic durak "tin" layer, a
 * second warm "tok" 44 ms later at 74% level and a faint settling chain touch
 * 16 ms after that.
 */
object TesbihSoundSynth {

    const val SAMPLE_RATE = 44_100
    const val VARIANT_COUNT = 5

    const val PEAK_TARGET_NORMAL = 0.90f
    const val PEAK_TARGET_MILESTONE = 0.92f
    const val ATTACK_SEC = 0.0012f

    /** Lowest body fundamental allowed in any layer (phone-speaker friendly). */
    const val MIN_BODY_HZ = 225f

    const val MILESTONE_DURATION_SEC = 0.185f
    const val MILESTONE_FADE_SEC = 0.014f
    const val MILESTONE_DRIVE = 1.65f

    const val MILESTONE_BODY_BOOST = 1.12f
    const val MILESTONE_THUMP_BOOST = 1.15f
    const val MILESTONE_UPPER_SCALE = 0.97f

    const val MILESTONE_FIRST_BODY_PITCH = 0.86f
    const val MILESTONE_FIRST_MODE_PITCH = 1.00f
    const val MILESTONE_FIRST_DECAY_SCALE = 1.45f
    const val MILESTONE_FIRST_CRACK_SCALE = 0.95f
    const val MILESTONE_FIRST_CRACK_PITCH = 0.88f
    const val MILESTONE_FIRST_THUMP_SCALE = 1.20f
    const val MILESTONE_FIRST_THUMP_PITCH = 0.86f

    const val MILESTONE_SECOND_DELAY_SEC = 0.044f
    const val MILESTONE_SECOND_GAIN = 0.74f
    const val MILESTONE_SECOND_BODY_PITCH = 0.82f
    const val MILESTONE_SECOND_MODE_PITCH = 0.94f
    const val MILESTONE_SECOND_DECAY_SCALE = 1.20f
    const val MILESTONE_SECOND_BRIGHTNESS = 0.92f
    const val MILESTONE_SECOND_CRACK_SCALE = 0.85f
    const val MILESTONE_SECOND_CRACK_PITCH = 0.88f
    const val MILESTONE_SECOND_THUMP_SCALE = 1.20f
    const val MILESTONE_SECOND_THUMP_PITCH = 0.84f

    const val MILESTONE_RING_LEVEL = 0.28f
    const val MILESTONE_RING_DECAY_SCALE = 1.15f

    const val MILESTONE_MICRO_DELAY_AFTER_SECOND_SEC = 0.016f
    const val MILESTONE_MICRO_GAIN = 0.10f

    const val MIN_SECONDARY_DELAY_SEC = 0.0065f
    const val MAX_SECONDARY_DELAY_SEC = 0.0125f
    const val MIN_SECONDARY_GAIN = 0.15f
    const val MAX_SECONDARY_GAIN = 0.30f

    data class Mode(
        val freqHz: Float,
        val amplitude: Float,
        val decaySec: Float
    )

    data class MaterialProfile(
        val bodyHz: Float,
        val bodyAmp: Float,
        val bodyDecaySec: Float,
        val upperModes: List<Mode>,
        val thumpHz: Float,
        val thumpQ: Float,
        val thumpDecaySec: Float,
        val thumpAmp: Float,
        val crackCenterHz: Float,
        val crackQ: Float,
        val crackDecaySec: Float,
        val crackAmp: Float,
        val secondaryDelaySec: Float,
        val secondaryGain: Float,
        val secondaryPitch: Float,
        val microDelaySec: Float,
        val microGain: Float,
        val microPitch: Float,
        val durationSec: Float,
        val drive: Float,
        val fadeSec: Float,
        val ringHz: Float,
        val ringDecaySec: Float,
        val seed: Long
    )

    data class SoundBank(
        val normal: Map<BeadMaterial, List<ShortArray>>,
        val milestone: Map<BeadMaterial, ShortArray>
    )

    fun synthesizeBank(): SoundBank {
        val materials = BeadMaterial.values().toList()
        val normal = HashMap<BeadMaterial, List<ShortArray>>(materials.size)
        val milestone = HashMap<BeadMaterial, ShortArray>(materials.size)
        for (material in materials) {
            normal[material] = List(VARIANT_COUNT) { variant ->
                synthesizeHit(material, variant)
            }
            milestone[material] = synthesizeMilestone(material)
        }
        return SoundBank(normal = normal, milestone = milestone)
    }

    fun profileFor(material: BeadMaterial): MaterialProfile = when (material) {
        // Kuka Ağacı: warm, full coconut-wood "tok-tık"; mid-low heavy body,
        // rounded wood decay and a darker contact burst.
        BeadMaterial.KUKA -> MaterialProfile(
            bodyHz = 285f,
            bodyAmp = 0.50f,
            bodyDecaySec = 0.040f,
            upperModes = listOf(
                Mode(430f, 0.38f, 0.031f),
                Mode(640f, 0.46f, 0.031f),
                Mode(880f, 0.44f, 0.029f),
                Mode(1_220f, 0.38f, 0.025f),
                Mode(1_660f, 0.54f, 0.021f),
                Mode(2_250f, 0.48f, 0.018f),
                Mode(3_000f, 0.40f, 0.0135f),
                Mode(3_850f, 0.26f, 0.010f)
            ),
            thumpHz = 330f,
            thumpQ = 1.10f,
            thumpDecaySec = 0.016f,
            thumpAmp = 0.30f,
            crackCenterHz = 3_000f,
            crackQ = 1.00f,
            crackDecaySec = 0.0045f,
            crackAmp = 1.65f,
            secondaryDelaySec = 0.0105f,
            secondaryGain = 0.26f,
            secondaryPitch = 0.86f,
            microDelaySec = 0.0195f,
            microGain = 0.10f,
            microPitch = 0.78f,
            durationSec = 0.130f,
            drive = 1.50f,
            fadeSec = 0.014f,
            ringHz = 2_280f,
            ringDecaySec = 0.022f,
            seed = 404L
        )

        // Sıkma Kehribar: dense, warm resin-bone "şık/tok"; clearer mid-high
        // brightness than wood while keeping a full warm body.
        BeadMaterial.KEHRIBAR -> MaterialProfile(
            bodyHz = 340f,
            bodyAmp = 0.54f,
            bodyDecaySec = 0.032f,
            upperModes = listOf(
                Mode(530f, 0.40f, 0.026f),
                Mode(760f, 0.38f, 0.025f),
                Mode(1_060f, 0.38f, 0.024f),
                Mode(1_450f, 0.50f, 0.023f),
                Mode(1_950f, 0.56f, 0.019f),
                Mode(2_600f, 0.48f, 0.0145f),
                Mode(3_300f, 0.36f, 0.011f),
                Mode(4_100f, 0.22f, 0.0075f)
            ),
            thumpHz = 390f,
            thumpQ = 1.20f,
            thumpDecaySec = 0.012f,
            thumpAmp = 0.30f,
            crackCenterHz = 3_300f,
            crackQ = 1.00f,
            crackDecaySec = 0.0045f,
            crackAmp = 1.65f,
            secondaryDelaySec = 0.0095f,
            secondaryGain = 0.26f,
            secondaryPitch = 0.89f,
            microDelaySec = 0.0180f,
            microGain = 0.10f,
            microPitch = 0.80f,
            durationSec = 0.120f,
            drive = 1.50f,
            fadeSec = 0.012f,
            ringHz = 2_640f,
            ringDecaySec = 0.019f,
            seed = 101L
        )

        // Oltu Taşı: heavy, dense, matte-hard stone click; solid low-mid strike
        // with a controlled short stone resonance and no hissy top.
        BeadMaterial.OLTU -> MaterialProfile(
            bodyHz = 265f,
            bodyAmp = 0.50f,
            bodyDecaySec = 0.0324f,
            upperModes = listOf(
                Mode(405f, 0.40f, 0.027f),
                Mode(610f, 0.38f, 0.027f),
                Mode(900f, 0.38f, 0.024f),
                Mode(1_300f, 0.44f, 0.020f),
                Mode(1_850f, 0.58f, 0.016f),
                Mode(2_500f, 0.52f, 0.012f),
                Mode(3_250f, 0.38f, 0.0095f),
                Mode(4_200f, 0.22f, 0.0068f)
            ),
            thumpHz = 310f,
            thumpQ = 1.00f,
            thumpDecaySec = 0.015f,
            thumpAmp = 0.30f,
            crackCenterHz = 2_900f,
            crackQ = 0.95f,
            crackDecaySec = 0.0045f,
            crackAmp = 1.65f,
            secondaryDelaySec = 0.0088f,
            secondaryGain = 0.27f,
            secondaryPitch = 0.86f,
            microDelaySec = 0.0168f,
            microGain = 0.10f,
            microPitch = 0.78f,
            durationSec = 0.118f,
            drive = 1.40f,
            fadeSec = 0.012f,
            ringHz = 2_480f,
            ringDecaySec = 0.018f,
            seed = 303L
        )

        // Doğal İnci: bright but full nacre/porcelain "tık"; sweet highs that
        // never scratch, with a supported body underneath.
        BeadMaterial.INCI -> MaterialProfile(
            bodyHz = 420f,
            bodyAmp = 0.52f,
            bodyDecaySec = 0.027f,
            upperModes = listOf(
                Mode(650f, 0.36f, 0.023f),
                Mode(930f, 0.38f, 0.022f),
                Mode(1_290f, 0.38f, 0.020f),
                Mode(1_780f, 0.46f, 0.019f),
                Mode(2_350f, 0.46f, 0.015f),
                Mode(3_050f, 0.42f, 0.012f),
                Mode(3_800f, 0.34f, 0.0088f),
                Mode(4_600f, 0.22f, 0.006f)
            ),
            thumpHz = 470f,
            thumpQ = 1.30f,
            thumpDecaySec = 0.010f,
            thumpAmp = 0.24f,
            crackCenterHz = 3_600f,
            crackQ = 1.00f,
            crackDecaySec = 0.0042f,
            crackAmp = 1.90f,
            secondaryDelaySec = 0.0075f,
            secondaryGain = 0.24f,
            secondaryPitch = 0.90f,
            microDelaySec = 0.0145f,
            microGain = 0.09f,
            microPitch = 0.82f,
            durationSec = 0.112f,
            drive = 1.45f,
            fadeSec = 0.011f,
            ringHz = 2_920f,
            ringDecaySec = 0.021f,
            seed = 202L
        )

        // Zümrüt Yeşim: cold/dense polished stone with a heavy body, a clean
        // high-mid stone mode and a fine, fast crystalline shimmer.
        BeadMaterial.YESIM -> MaterialProfile(
            bodyHz = 310f,
            bodyAmp = 0.52f,
            bodyDecaySec = 0.035f,
            upperModes = listOf(
                Mode(480f, 0.38f, 0.029f),
                Mode(730f, 0.46f, 0.028f),
                Mode(1_080f, 0.44f, 0.025f),
                Mode(1_550f, 0.48f, 0.022f),
                Mode(2_150f, 0.48f, 0.019f),
                Mode(2_850f, 0.44f, 0.0145f),
                Mode(3_600f, 0.36f, 0.0116f),
                Mode(4_500f, 0.24f, 0.008f)
            ),
            thumpHz = 350f,
            thumpQ = 1.10f,
            thumpDecaySec = 0.014f,
            thumpAmp = 0.30f,
            crackCenterHz = 3_300f,
            crackQ = 1.00f,
            crackDecaySec = 0.0044f,
            crackAmp = 1.80f,
            secondaryDelaySec = 0.0090f,
            secondaryGain = 0.25f,
            secondaryPitch = 0.88f,
            microDelaySec = 0.0175f,
            microGain = 0.09f,
            microPitch = 0.80f,
            durationSec = 0.125f,
            drive = 1.45f,
            fadeSec = 0.012f,
            ringHz = 2_740f,
            ringDecaySec = 0.020f,
            seed = 505L
        )
    }

    fun synthesizeHit(material: BeadMaterial, variantIndex: Int): ShortArray {
        val profile = profileFor(material)
        val random = Random(profile.seed + variantIndex * 7_919L + 17L)
        val sampleCount = (profile.durationSec * SAMPLE_RATE).roundToInt().coerceAtLeast(512)
        val pitchDrift = 1f + (random.nextFloat() - 0.5f) * 0.04f // +/-2%
        val buffer = FloatArray(sampleCount)

        // Layer 1+2+4: full body, inharmonic material modes, low-mid thump and
        // soft contact crack.
        renderHitLayer(
            buffer = buffer,
            profile = profile,
            random = random,
            bodyPitch = pitchDrift,
            modePitch = pitchDrift,
            decayScale = 1f,
            brightness = 1f,
            crackScale = 1f,
            crackPitch = 1f,
            thumpScale = 1f,
            thumpPitch = 1f,
            noiseSeed = profile.seed * 31L + variantIndex * 1_013L
        )
        val mainPeak = maxAbs(buffer)
        if (mainPeak > 0.0001f) {
            // Layer 3a: subtle secondary contact / neighbor bead response.
            val secondaryDelay = (profile.secondaryDelaySec + (random.nextFloat() - 0.5f) * 0.002f)
                .coerceIn(MIN_SECONDARY_DELAY_SEC, MAX_SECONDARY_DELAY_SEC)
            val secondaryOffset = (secondaryDelay * SAMPLE_RATE).roundToInt()
                .coerceIn(1, (sampleCount - 128).coerceAtLeast(1))
            val secondary = FloatArray(sampleCount - secondaryOffset)
            renderHitLayer(
                buffer = secondary,
                profile = profile,
                random = random,
                bodyPitch = pitchDrift * profile.secondaryPitch,
                modePitch = pitchDrift * profile.secondaryPitch,
                decayScale = 0.72f,
                brightness = 0.35f,
                crackScale = 0.16f,
                crackPitch = 0.80f,
                thumpScale = 0.55f,
                thumpPitch = 0.86f,
                noiseSeed = profile.seed * 53L + variantIndex * 2_027L
            )
            val secondaryGain = (profile.secondaryGain * jitter(random, 0.12f))
                .coerceIn(MIN_SECONDARY_GAIN, MAX_SECONDARY_GAIN)
            mixNormalizedLayer(buffer, secondary, secondaryOffset, mainPeak * secondaryGain)

            // Layer 3b: whisper of a third bead/chain settling contact.
            val microDelay = (profile.microDelaySec + (random.nextFloat() - 0.5f) * 0.002f)
                .coerceIn(MIN_SECONDARY_DELAY_SEC, 0.022f)
            val microOffset = (microDelay * SAMPLE_RATE).roundToInt()
                .coerceIn(1, (sampleCount - 64).coerceAtLeast(1))
            val micro = FloatArray(sampleCount - microOffset)
            renderHitLayer(
                buffer = micro,
                profile = profile,
                random = random,
                bodyPitch = pitchDrift * profile.microPitch,
                modePitch = pitchDrift * profile.microPitch,
                decayScale = 0.58f,
                brightness = 0.22f,
                crackScale = 0.06f,
                crackPitch = 0.74f,
                thumpScale = 0.45f,
                thumpPitch = 0.80f,
                noiseSeed = profile.seed * 71L + variantIndex * 3_011L
            )
            mixNormalizedLayer(
                buffer,
                micro,
                microOffset,
                mainPeak * profile.microGain * jitter(random, 0.15f)
            )
        }

        return finishWave(
            buffer = buffer,
            drive = profile.drive,
            peakTarget = PEAK_TARGET_NORMAL,
            attackSec = ATTACK_SEC,
            fadeSec = profile.fadeSec
        )
    }

    fun synthesizeMilestone(material: BeadMaterial): ShortArray =
        synthesizeMilestone(material, milestoneSeedOffset(material))

    /**
     * Durak / round completion: fuller long-body "tak" + short inharmonic
     * metallic durak "tin", then a second warm lower "tok" 44 ms later and a
     * faint settling chain touch 16 ms after that.
     *
     * [seedOffset] lets the deterministic phase/jitter realization be chosen
     * per material for a full, low-crest milestone transient.
     */
    internal fun synthesizeMilestone(material: BeadMaterial, seedOffset: Long): ShortArray {
        val profile = profileFor(material)
        val milestoneProfile = profile.copy(
            bodyAmp = profile.bodyAmp * MILESTONE_BODY_BOOST,
            thumpAmp = profile.thumpAmp * MILESTONE_THUMP_BOOST,
            upperModes = profile.upperModes.map { mode ->
                mode.copy(amplitude = mode.amplitude * MILESTONE_UPPER_SCALE)
            }
        )
        val random = Random(profile.seed * 97L + 0x51ED + seedOffset)
        val sampleCount = (MILESTONE_DURATION_SEC * SAMPLE_RATE).roundToInt().coerceAtLeast(1_024)
        val buffer = FloatArray(sampleCount)

        // First, longer, lower "tak" where the bead meets the durak ring.
        val first = FloatArray(sampleCount)
        renderHitLayer(
            buffer = first,
            profile = milestoneProfile,
            random = random,
            bodyPitch = pitchForBodyFloor(profile, MILESTONE_FIRST_BODY_PITCH),
            modePitch = MILESTONE_FIRST_MODE_PITCH,
            decayScale = MILESTONE_FIRST_DECAY_SCALE,
            brightness = 1f,
            crackScale = MILESTONE_FIRST_CRACK_SCALE,
            crackPitch = MILESTONE_FIRST_CRACK_PITCH,
            thumpScale = MILESTONE_FIRST_THUMP_SCALE,
            thumpPitch = MILESTONE_FIRST_THUMP_PITCH,
            noiseSeed = profile.seed * 131L + 7L + seedOffset * 37L
        )
        val firstPeak = maxAbs(first)
        if (firstPeak > 0.0001f) {
            for (i in buffer.indices) buffer[i] = first[i]

            // Short inharmonic metallic durak "tin" - never a long chime.
            val ring = renderMilestoneRing(sampleCount, profile.ringHz, profile.ringDecaySec, random)
            mixNormalizedLayer(buffer, ring, offset = 0, targetPeak = firstPeak * MILESTONE_RING_LEVEL)

            // Second full, warm contact 44 ms later.
            val secondOffset = (MILESTONE_SECOND_DELAY_SEC * SAMPLE_RATE).roundToInt()
                .coerceIn(1, (sampleCount - 256).coerceAtLeast(1))
            val second = FloatArray(sampleCount - secondOffset)
            renderHitLayer(
                buffer = second,
                profile = milestoneProfile,
                random = random,
                bodyPitch = pitchForBodyFloor(profile, MILESTONE_SECOND_BODY_PITCH),
                modePitch = MILESTONE_SECOND_MODE_PITCH,
                decayScale = MILESTONE_SECOND_DECAY_SCALE,
                brightness = MILESTONE_SECOND_BRIGHTNESS,
                crackScale = MILESTONE_SECOND_CRACK_SCALE,
                crackPitch = MILESTONE_SECOND_CRACK_PITCH,
                thumpScale = MILESTONE_SECOND_THUMP_SCALE,
                thumpPitch = MILESTONE_SECOND_THUMP_PITCH,
                noiseSeed = profile.seed * 173L + 11L + seedOffset * 41L
            )
            mixNormalizedLayer(
                buffer,
                second,
                offset = secondOffset,
                targetPeak = firstPeak * MILESTONE_SECOND_GAIN
            )

            // Faint neighbor-chain settle after the second contact.
            val microOffset = (secondOffset +
                (MILESTONE_MICRO_DELAY_AFTER_SECOND_SEC * SAMPLE_RATE).roundToInt())
                .coerceIn(1, (sampleCount - 128).coerceAtLeast(1))
            val micro = FloatArray(sampleCount - microOffset)
            renderHitLayer(
                buffer = micro,
                profile = milestoneProfile,
                random = random,
                bodyPitch = pitchForBodyFloor(profile, 0.80f),
                modePitch = 0.82f,
                decayScale = 0.70f,
                brightness = 0.25f,
                crackScale = 0.10f,
                crackPitch = 0.74f,
                thumpScale = 0.60f,
                thumpPitch = 0.82f,
                noiseSeed = profile.seed * 197L + 13L + seedOffset * 43L
            )
            mixNormalizedLayer(
                buffer,
                micro,
                offset = microOffset,
                targetPeak = firstPeak * MILESTONE_MICRO_GAIN
            )
        }

        return finishWave(
            buffer = buffer,
            drive = MILESTONE_DRIVE,
            peakTarget = PEAK_TARGET_MILESTONE,
            attackSec = ATTACK_SEC,
            fadeSec = MILESTONE_FADE_SEC
        )
    }

    private fun milestoneSeedOffset(material: BeadMaterial): Long = when (material) {
        BeadMaterial.KUKA -> 2L
        BeadMaterial.KEHRIBAR -> 9L
        BeadMaterial.OLTU -> 53L
        BeadMaterial.INCI -> 49L
        BeadMaterial.YESIM -> 79L
    }

    private fun pitchForBodyFloor(profile: MaterialProfile, requested: Float): Float =
        max(requested, MIN_BODY_HZ / profile.bodyHz)

    private fun renderHitLayer(
        buffer: FloatArray,
        profile: MaterialProfile,
        random: Random,
        bodyPitch: Float,
        modePitch: Float,
        decayScale: Float,
        brightness: Float,
        crackScale: Float,
        crackPitch: Float,
        thumpScale: Float,
        thumpPitch: Float,
        noiseSeed: Long
    ) {
        addBodyAndModes(buffer, profile, random, bodyPitch, modePitch, decayScale, brightness)
        if (thumpScale > 0f && profile.thumpAmp > 0f) {
            addBandpassNoise(
                buffer = buffer,
                centerHz = profile.thumpHz * thumpPitch * bodyPitch,
                q = profile.thumpQ,
                decaySec = profile.thumpDecaySec * decayScale,
                amplitude = profile.thumpAmp * thumpScale,
                noiseSeed = noiseSeed + 11L
            )
        }
        if (crackScale > 0f && profile.crackAmp > 0f) {
            addBandpassNoise(
                buffer = buffer,
                centerHz = profile.crackCenterHz * crackPitch * bodyPitch,
                q = profile.crackQ,
                decaySec = profile.crackDecaySec,
                amplitude = profile.crackAmp * crackScale,
                noiseSeed = noiseSeed + 29L
            )
        }
    }

    /**
     * Body fundamental + slightly detuned warm partner + inharmonic upper
     * modes. [brightness] of 1 keeps all modes; lower values progressively
     * darken the upper modes (used for the quieter secondary contacts).
     */
    private fun addBodyAndModes(
        buffer: FloatArray,
        profile: MaterialProfile,
        random: Random,
        bodyPitch: Float,
        modePitch: Float,
        decayScale: Float,
        brightness: Float
    ) {
        val bodyFreq = profile.bodyHz * bodyPitch
        addDampedSine(
            buffer = buffer,
            freqHz = bodyFreq,
            amplitude = profile.bodyAmp * jitter(random, 0.08f),
            decaySec = profile.bodyDecaySec * decayScale * jitter(random, 0.06f),
            random = random
        )
        // Detuned partner (0.7% apart) adds warm, non-musical body thickness.
        addDampedSine(
            buffer = buffer,
            freqHz = bodyFreq * 1.007f,
            amplitude = profile.bodyAmp * 0.24f * jitter(random, 0.15f),
            decaySec = profile.bodyDecaySec * decayScale * 0.78f * jitter(random, 0.08f),
            random = random
        )

        for (mode in profile.upperModes) {
            val frequency = mode.freqHz * modePitch
            if (frequency < 20f || frequency >= SAMPLE_RATE / 2.2f) continue
            val lowPass = 1f / (1f + (frequency / 1_800f).pow(2))
            val weight = brightness + (1f - brightness) * lowPass
            if (weight <= 0.01f) continue
            addDampedSine(
                buffer = buffer,
                freqHz = frequency,
                amplitude = mode.amplitude * weight * jitter(random, 0.12f),
                decaySec = mode.decaySec * decayScale * jitter(random, 0.10f),
                random = random
            )
        }
    }

    private fun addDampedSine(
        buffer: FloatArray,
        freqHz: Float,
        amplitude: Float,
        decaySec: Float,
        random: Random
    ) {
        if (!freqHz.isFinite() || freqHz < 20f || freqHz >= SAMPLE_RATE / 2.2f) return
        if (!amplitude.isFinite() || amplitude <= 0f) return
        val decay = decaySec.coerceAtLeast(0.004f)
        val omega = 2.0 * PI * freqHz.toDouble()
        // Small random phase keeps variants from phase-locking while the
        // global raised-cosine onset guarantees a pop-free start.
        val phase = (random.nextFloat() - 0.5f) * 0.6f
        val end = min(buffer.size, (decay * 7.0 * SAMPLE_RATE).roundToInt().coerceAtLeast(96))
        for (i in 0 until end) {
            val t = i.toFloat() / SAMPLE_RATE
            val envelope = exp(-t / decay)
            buffer[i] += sin(omega * t + phase).toFloat() * amplitude * envelope.toFloat()
        }
    }

    /**
     * RBJ band-passed noise burst with an exponential decay, peak-normalized
     * to [amplitude]. Used for both the low-mid impact thump and the contact
     * crack.
     */
    private fun addBandpassNoise(
        buffer: FloatArray,
        centerHz: Float,
        q: Float,
        decaySec: Float,
        amplitude: Float,
        noiseSeed: Long
    ) {
        if (!centerHz.isFinite() || !decaySec.isFinite() || !amplitude.isFinite()) return
        if (amplitude <= 0f || decaySec <= 0f) return
        val clampedCenter = centerHz.coerceIn(120f, SAMPLE_RATE * 0.42f)
        val w0 = 2.0 * PI * clampedCenter / SAMPLE_RATE
        val alpha = sin(w0) / (2.0 * q.coerceAtLeast(0.4f))
        val cosW0 = cos(w0)
        val a0 = 1.0 + alpha
        val b0 = (alpha / a0).toFloat()
        val b2 = (-alpha / a0).toFloat()
        val a1 = (-2.0 * cosW0 / a0).toFloat()
        val a2 = ((1.0 - alpha) / a0).toFloat()

        val length = min(buffer.size, (decaySec * 8f * SAMPLE_RATE).roundToInt().coerceAtLeast(64))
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

    /** Inharmonic, short metallic durak ring (decays in ~18-25 ms). */
    private fun renderMilestoneRing(
        sampleCount: Int,
        ringHz: Float,
        ringDecaySec: Float,
        random: Random
    ): FloatArray {
        val buffer = FloatArray(sampleCount)
        val partials = listOf(
            Triple(ringHz, 1.00f, 1.00f),
            Triple(ringHz * 1.006f, 0.60f, 0.94f),
            Triple(ringHz * 1.42f, 0.70f, 0.90f),
            Triple(ringHz * 1.95f, 0.65f, 0.86f),
            Triple(ringHz * 2.68f, 0.50f, 0.80f),
            Triple(ringHz * 3.45f, 0.35f, 0.74f),
            Triple(ringHz * 4.20f, 0.20f, 0.68f)
        )
        for ((frequency, amplitude, decayScale) in partials) {
            addDampedSine(
                buffer = buffer,
                freqHz = frequency,
                amplitude = amplitude,
                decaySec = ringDecaySec * MILESTONE_RING_DECAY_SCALE * decayScale,
                random = random
            )
        }
        return buffer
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

    /**
     * Removes DC, applies the raised-cosine onset, normalized tanh soft
     * saturation, a DC-blocking high-pass and tail fade, then peak scaling.
     * Because tanh(drive * x) / tanh(drive) is bounded by 1 for |x| <= 1, the
     * output can never reach full scale and hard clipping is impossible.
     */
    internal fun finishWave(
        buffer: FloatArray,
        drive: Float,
        peakTarget: Float,
        attackSec: Float,
        fadeSec: Float,
        sampleRate: Int = SAMPLE_RATE
    ): ShortArray {
        val result = ShortArray(buffer.size)
        if (buffer.isEmpty()) return result

        var mean = 0.0
        for (value in buffer) mean += value
        mean /= buffer.size
        for (i in buffer.indices) buffer[i] -= mean.toFloat()

        val attackSamples = (attackSec * sampleRate).roundToInt().coerceAtLeast(2)
            .coerceAtMost(buffer.size / 2).coerceAtLeast(1)
        for (i in 0 until attackSamples) {
            buffer[i] *= (0.5 - 0.5 * cos(PI * i / attackSamples)).toFloat()
        }

        val normalization = maxAbs(buffer)
        if (normalization <= 0.0001f) return result
        val invPeak = 1f / normalization
        val safeDrive = drive.coerceIn(0.1f, 4f)
        val driveNorm = tanh(safeDrive.toDouble()).toFloat().coerceAtLeast(1e-4f)

        // One-pole DC blocker (R = 0.997, ~21 Hz corner). Removes any DC from
        // the asymmetric saturated transient without touching the 225-550 Hz
        // body and keeps the waveform starting at exactly zero.
        val dcBlocker = 0.997f
        var previousInput = 0f
        var previousOutput = 0f
        val shaped = FloatArray(buffer.size)
        for (i in buffer.indices) {
            val x = buffer[i] * invPeak
            val saturated = tanh((safeDrive * x).toDouble()).toFloat() / driveNorm
            val filtered = saturated - previousInput + dcBlocker * previousOutput
            previousInput = saturated
            previousOutput = filtered
            shaped[i] = filtered
        }

        val shapedPeak = maxAbs(shaped)
        if (shapedPeak <= 0.0001f) return result
        val invShapedPeak = 1f / shapedPeak
        val fadeSamples = (fadeSec * sampleRate).roundToInt()
            .coerceAtLeast(2).coerceAtMost(buffer.size / 3).coerceAtLeast(1)
        val last = buffer.size - 1
        val scale = peakTarget.coerceIn(0f, 0.98f) * Short.MAX_VALUE.toFloat()

        for (i in buffer.indices) {
            var sample = shaped[i] * invShapedPeak
            val remaining = last - i
            if (remaining < fadeSamples) {
                sample *= (0.5 - 0.5 * cos(PI * remaining / fadeSamples)).toFloat()
            }
            val out = sample * scale
            result[i] = out.roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt() + 1, Short.MAX_VALUE.toInt() - 1)
                .toShort()
        }
        return result
    }

    private fun jitter(random: Random, range: Float): Float =
        1f + (random.nextFloat() - 0.5f) * 2f * range
}
