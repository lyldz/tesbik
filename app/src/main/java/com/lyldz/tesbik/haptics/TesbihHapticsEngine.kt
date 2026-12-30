package com.lyldz.tesbik.haptics

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.annotation.RequiresApi
import com.lyldz.tesbik.data.HapticsLevel

/** Primitive kinds a [HapticPulse] can ask for on API 30+. */
enum class HapticPrimitive {
    CLICK,
    THUD,
    LOW_TICK,
    TICK
}

/**
 * One vibration pulse in a [HapticPlan]. [scale] is the API 30+ composition
 * primitive scale (0..1); [fallbackAmplitude] (0..255) and
 * [fallbackDurationMs] drive the waveform/one-shot fallback on older devices.
 * [compositionDelayMs] and [fallbackPauseMs] are the pause inserted before this
 * pulse on the composition and waveform paths respectively.
 */
data class HapticPulse(
    val primitive: HapticPrimitive,
    val scale: Float,
    val fallbackAmplitude: Int,
    val fallbackDurationMs: Long,
    val compositionDelayMs: Long = 0L,
    val fallbackPauseMs: Long = 0L
)

/**
 * Pure, platform-independent description of the vibration to play for one
 * event at a given [HapticsLevel].
 */
data class HapticPlan(
    val level: HapticsLevel,
    val pulses: List<HapticPulse>
) {
    val isEmpty: Boolean get() = pulses.isEmpty()
    val pulseCount: Int get() = pulses.size
    val isDoublePulse: Boolean get() = pulses.size > 1
    val maxScale: Float get() = pulses.maxOfOrNull { it.scale } ?: 0f
    val maxAmplitude: Int get() = pulses.maxOfOrNull { it.fallbackAmplitude } ?: 0
    val longestPulseMs: Long get() = pulses.maxOfOrNull { it.fallbackDurationMs } ?: 0L
    val totalDurationMs: Long
        get() = pulses.sumOf { it.fallbackPauseMs.coerceAtLeast(0L) + it.fallbackDurationMs }
}

/**
 * Pure planner for the graduated haptics levels.
 *
 * STRONG reproduces the original profile exactly: one impact-scaled click for
 * normal beads, THUD + 45 ms pause + CLICK for milestones/round completion,
 * LOW_TICK for a landed separator, and the medium double tap for Tesbihat
 * phase transitions. LIGHT keeps every event to a single softer/shorter pulse
 * (never a double tap). OFF returns an empty plan.
 */
object HapticPlanner {

    fun beadPlan(
        level: HapticsLevel,
        impactSpeedNormalized: Float,
        special: Boolean
    ): HapticPlan {
        val impact = normalizeImpact(impactSpeedNormalized)
        return when (level) {
            HapticsLevel.OFF -> HapticPlan(level, emptyList())
            HapticsLevel.LIGHT -> if (special) {
                HapticPlan(
                    level = level,
                    pulses = listOf(
                        HapticPulse(
                            primitive = HapticPrimitive.CLICK,
                            scale = levelLightSpecialScale(),
                            fallbackAmplitude = LIGHT_SPECIAL_FALLBACK_AMPLITUDE,
                            fallbackDurationMs = LIGHT_SPECIAL_FALLBACK_DURATION_MS
                        )
                    )
                )
            } else {
                HapticPlan(
                    level = level,
                    pulses = listOf(
                        HapticPulse(
                            primitive = HapticPrimitive.CLICK,
                            scale = lightBeadScale(impact),
                            fallbackAmplitude = lightBeadAmplitude(impact),
                            fallbackDurationMs = LIGHT_BEAD_FALLBACK_DURATION_MS
                        )
                    )
                )
            }

            HapticsLevel.STRONG -> if (special) {
                HapticPlan(
                    level = level,
                    pulses = listOf(
                        HapticPulse(
                            primitive = HapticPrimitive.THUD,
                            scale = STRONG_SPECIAL_FIRST_SCALE,
                            fallbackAmplitude = STRONG_SPECIAL_FIRST_AMPLITUDE,
                            fallbackDurationMs = STRONG_SPECIAL_FIRST_DURATION_MS
                        ),
                        HapticPulse(
                            primitive = HapticPrimitive.CLICK,
                            scale = STRONG_SPECIAL_SECOND_SCALE,
                            fallbackAmplitude = STRONG_SPECIAL_SECOND_AMPLITUDE,
                            fallbackDurationMs = STRONG_SPECIAL_SECOND_DURATION_MS,
                            compositionDelayMs = STRONG_SPECIAL_GAP_MS,
                            fallbackPauseMs = STRONG_SPECIAL_GAP_MS
                        )
                    )
                )
            } else {
                HapticPlan(
                    level = level,
                    pulses = listOf(
                        HapticPulse(
                            primitive = HapticPrimitive.CLICK,
                            scale = strongBeadScale(impact),
                            fallbackAmplitude = strongBeadAmplitude(impact),
                            fallbackDurationMs = STRONG_BEAD_FALLBACK_DURATION_MS
                        )
                    )
                )
            }
        }
    }

    fun durakLandedPlan(
        level: HapticsLevel,
        impactSpeedNormalized: Float
    ): HapticPlan {
        val impact = normalizeImpact(impactSpeedNormalized)
        val strongScale = (
            (STRONG_BEAD_SCALE_MIN + STRONG_BEAD_SCALE_SPAN * impact) *
                TesbihHapticsEngine.DURAK_LANDED_SCALE
            ).coerceIn(0.18f, 0.40f)
        val strongAmplitude = (
            strongBeadAmplitude(impact) * TesbihHapticsEngine.DURAK_LANDED_SCALE
            ).toInt().coerceIn(38, 96)
        return when (level) {
            HapticsLevel.OFF -> HapticPlan(level, emptyList())
            HapticsLevel.LIGHT -> {
                val scale = (strongScale * LIGHT_DURAK_LANDED_SCALE_FACTOR)
                    .coerceIn(0.12f, 0.26f)
                val amplitude = (strongAmplitude * LIGHT_DURAK_LANDED_SCALE_FACTOR)
                    .toInt()
                    .coerceIn(24, 60)
                HapticPlan(
                    level = level,
                    pulses = listOf(
                        HapticPulse(
                            primitive = HapticPrimitive.LOW_TICK,
                            scale = scale,
                            fallbackAmplitude = amplitude,
                            fallbackDurationMs = LIGHT_DURAK_LANDED_FALLBACK_DURATION_MS
                        )
                    )
                )
            }

            HapticsLevel.STRONG -> HapticPlan(
                level = level,
                pulses = listOf(
                    HapticPulse(
                        primitive = HapticPrimitive.LOW_TICK,
                        scale = strongScale,
                        fallbackAmplitude = strongAmplitude,
                        fallbackDurationMs = TesbihHapticsEngine.DURAK_LANDED_FALLBACK_DURATION_MS
                    )
                )
            )
        }
    }

    fun phaseTransitionPlan(level: HapticsLevel): HapticPlan = when (level) {
        HapticsLevel.OFF -> HapticPlan(level, emptyList())
        HapticsLevel.LIGHT -> HapticPlan(
            level = level,
            pulses = listOf(
                HapticPulse(
                    primitive = HapticPrimitive.CLICK,
                    scale = LIGHT_PHASE_TRANSITION_SCALE,
                    fallbackAmplitude = LIGHT_PHASE_TRANSITION_FALLBACK_AMPLITUDE,
                    fallbackDurationMs = LIGHT_PHASE_TRANSITION_FALLBACK_DURATION_MS
                )
            )
        )

        HapticsLevel.STRONG -> HapticPlan(
            level = level,
            pulses = listOf(
                HapticPulse(
                    primitive = HapticPrimitive.CLICK,
                    scale = TesbihHapticsEngine.PHASE_TRANSITION_FIRST_SCALE,
                    fallbackAmplitude =
                        TesbihHapticsEngine.PHASE_TRANSITION_FALLBACK_FIRST_AMPLITUDE,
                    fallbackDurationMs =
                        TesbihHapticsEngine.PHASE_TRANSITION_FALLBACK_FIRST_MS
                ),
                HapticPulse(
                    primitive = HapticPrimitive.CLICK,
                    scale = TesbihHapticsEngine.PHASE_TRANSITION_SECOND_SCALE,
                    fallbackAmplitude =
                        TesbihHapticsEngine.PHASE_TRANSITION_FALLBACK_SECOND_AMPLITUDE,
                    fallbackDurationMs =
                        TesbihHapticsEngine.PHASE_TRANSITION_FALLBACK_SECOND_MS,
                    compositionDelayMs =
                        TesbihHapticsEngine.PHASE_TRANSITION_DOUBLE_TAP_GAP_MS,
                    fallbackPauseMs =
                        TesbihHapticsEngine.PHASE_TRANSITION_FALLBACK_PAUSE_MS
                )
            )
        )
    }

    /**
     * Converts a plan into the alternating off/on timing and amplitude arrays
     * accepted by `VibrationEffect.createWaveform`.
     */
    fun waveform(plan: HapticPlan): Pair<LongArray, IntArray> {
        val pulses = plan.pulses
        if (pulses.isEmpty()) return LongArray(0) to IntArray(0)
        val times = ArrayList<Long>(pulses.size * 2)
        val amplitudes = ArrayList<Int>(pulses.size * 2)
        times.add(0L)
        amplitudes.add(0)
        pulses.forEachIndexed { index, pulse ->
            if (index > 0) {
                times.add(pulse.fallbackPauseMs.coerceAtLeast(0L))
                amplitudes.add(0)
            }
            times.add(pulse.fallbackDurationMs)
            amplitudes.add(pulse.fallbackAmplitude)
        }
        return times.toLongArray() to amplitudes.toIntArray()
    }

    private fun normalizeImpact(raw: Float): Float =
        if (raw.isFinite()) raw.coerceIn(0f, 1f) else 0.5f

    private fun strongBeadScale(impact: Float): Float =
        (STRONG_BEAD_SCALE_MIN + STRONG_BEAD_SCALE_SPAN * impact)
            .coerceIn(STRONG_BEAD_SCALE_MIN, STRONG_BEAD_SCALE_MAX)

    private fun strongBeadAmplitude(impact: Float): Int =
        (STRONG_BEAD_AMPLITUDE_MIN + STRONG_BEAD_AMPLITUDE_SPAN * impact)
            .toInt()
            .coerceIn(STRONG_BEAD_AMPLITUDE_MIN, STRONG_BEAD_AMPLITUDE_MAX)

    private fun lightBeadScale(impact: Float): Float =
        (LIGHT_BEAD_SCALE_MIN + LIGHT_BEAD_SCALE_SPAN * impact)
            .coerceIn(LIGHT_BEAD_SCALE_MIN, LIGHT_BEAD_SCALE_MAX)

    private fun lightBeadAmplitude(impact: Float): Int =
        (LIGHT_BEAD_AMPLITUDE_MIN + LIGHT_BEAD_AMPLITUDE_SPAN * impact)
            .toInt()
            .coerceIn(LIGHT_BEAD_AMPLITUDE_MIN, LIGHT_BEAD_AMPLITUDE_MAX)

    private fun levelLightSpecialScale(): Float = LIGHT_SPECIAL_SCALE

    // STRONG matches the pre-#19 haptic profile exactly.
    const val STRONG_BEAD_SCALE_MIN = 0.50f
    const val STRONG_BEAD_SCALE_SPAN = 0.40f
    const val STRONG_BEAD_SCALE_MAX = 0.90f
    const val STRONG_BEAD_AMPLITUDE_MIN = 90
    const val STRONG_BEAD_AMPLITUDE_SPAN = 130f
    const val STRONG_BEAD_AMPLITUDE_MAX = 220
    const val STRONG_BEAD_FALLBACK_DURATION_MS = 12L

    const val STRONG_SPECIAL_FIRST_SCALE = 0.80f
    const val STRONG_SPECIAL_FIRST_AMPLITUDE = 200
    const val STRONG_SPECIAL_FIRST_DURATION_MS = 22L
    const val STRONG_SPECIAL_SECOND_SCALE = 0.55f
    const val STRONG_SPECIAL_SECOND_AMPLITUDE = 150
    const val STRONG_SPECIAL_SECOND_DURATION_MS = 28L
    const val STRONG_SPECIAL_GAP_MS = 45L

    // LIGHT: short, soft single pulses with no double taps.
    const val LIGHT_BEAD_SCALE_MIN = 0.30f
    const val LIGHT_BEAD_SCALE_SPAN = 0.25f
    const val LIGHT_BEAD_SCALE_MAX = 0.55f
    const val LIGHT_BEAD_AMPLITUDE_MIN = 45
    const val LIGHT_BEAD_AMPLITUDE_SPAN = 70f
    const val LIGHT_BEAD_AMPLITUDE_MAX = 115
    const val LIGHT_BEAD_FALLBACK_DURATION_MS = 7L

    const val LIGHT_SPECIAL_SCALE = 0.55f
    const val LIGHT_SPECIAL_FALLBACK_AMPLITUDE = 140
    const val LIGHT_SPECIAL_FALLBACK_DURATION_MS = 16L

    const val LIGHT_PHASE_TRANSITION_SCALE = 0.52f
    const val LIGHT_PHASE_TRANSITION_FALLBACK_AMPLITUDE = 130
    const val LIGHT_PHASE_TRANSITION_FALLBACK_DURATION_MS = 12L

    const val LIGHT_DURAK_LANDED_SCALE_FACTOR = 0.65f
    const val LIGHT_DURAK_LANDED_FALLBACK_DURATION_MS = 6L
}

/**
 * Tactile feedback for bead collisions.
 *
 * API 30+ uses [VibrationEffect.startComposition] primitives: a PRIMITIVE_CLICK
 * for normal beads (amplitude mapped from impact speed into 0.5..0.9) and
 * PRIMITIVE_THUD + 45 ms pause + PRIMITIVE_CLICK for durak / round completion.
 * When the independent separator (durak) lands later, [playDurakLanded] sends a
 * much shorter, softer secondary tick (about 45% of a normal bead hit) using
 * PRIMITIVE_LOW_TICK / PRIMITIVE_TICK when supported. Devices without
 * primitive support fall back to createOneShot / createWaveform.
 *
 * Every entry point takes a [HapticsLevel]: OFF cancels any vibration and
 * returns without vibrating, LIGHT plays a single softer/shorter pulse, and
 * STRONG keeps the original behavior.
 */
class TesbihHapticsEngine(context: Context) {

    companion object {
        /** Secondary separator tick is ~45% of a normal bead collision. */
        const val DURAK_LANDED_SCALE = 0.45f
        const val DURAK_LANDED_FALLBACK_DURATION_MS = 8L

        // Medium-strength double tap for Tesbihat 33/66 phase changes. Softer
        // and shorter than the heavy milestone THUD + CLICK, but clearly more
        // than a single normal bead click.
        const val PHASE_TRANSITION_FIRST_SCALE = 0.62f
        const val PHASE_TRANSITION_SECOND_SCALE = 0.46f
        const val PHASE_TRANSITION_DOUBLE_TAP_GAP_MS = 55L
        const val PHASE_TRANSITION_FALLBACK_FIRST_MS = 14L
        const val PHASE_TRANSITION_FALLBACK_PAUSE_MS = 38L
        const val PHASE_TRANSITION_FALLBACK_SECOND_MS = 16L
        const val PHASE_TRANSITION_FALLBACK_FIRST_AMPLITUDE = 150
        const val PHASE_TRANSITION_FALLBACK_SECOND_AMPLITUDE = 110
        const val STRONG_THUD_CLICK_FALLBACK_SCALE = 0.90f
    }

    private data class ResolvedPrimitive(val id: Int, val scale: Float)

    private val vibrator: Vibrator? = resolveVibrator(context.applicationContext)

    /** Cancels any currently playing or pending vibration (used when OFF). */
    fun cancel() {
        try {
            vibrator?.cancel()
        } catch (_: Throwable) {
            // Haptics must never crash the app (e.g. disabled by policy).
        }
    }

    fun playBead(
        impactSpeedNormalized: Float,
        isMilestone: Boolean = false,
        isRoundComplete: Boolean = false,
        level: HapticsLevel = HapticsLevel.STRONG
    ) {
        if (level == HapticsLevel.OFF) {
            cancel()
            return
        }
        val activeVibrator = vibrator ?: return
        val plan = HapticPlanner.beadPlan(
            level = level,
            impactSpeedNormalized = impactSpeedNormalized,
            special = isMilestone || isRoundComplete
        )
        playPlan(activeVibrator, plan)
    }

    /**
     * Lighter second tick once the separator (ayrac) has landed on the lower
     * stack. It deliberately never reproduces the heavier milestone thud.
     */
    fun playDurakLanded(
        impactSpeedNormalized: Float,
        level: HapticsLevel = HapticsLevel.STRONG
    ) {
        if (level == HapticsLevel.OFF) {
            cancel()
            return
        }
        val activeVibrator = vibrator ?: return
        val plan = HapticPlanner.durakLandedPlan(level, impactSpeedNormalized)
        playPlan(activeVibrator, plan)
    }

    /**
     * Distinct medium-strength double tap when Tesbihat advances from phase
     * 1->2 (33) or 2->3 (66). LIGHT reduces it to a single medium pulse; OFF
     * stays silent.
     */
    fun playPhaseTransition(level: HapticsLevel = HapticsLevel.STRONG) {
        if (level == HapticsLevel.OFF) {
            cancel()
            return
        }
        val activeVibrator = vibrator ?: return
        playPlan(activeVibrator, HapticPlanner.phaseTransitionPlan(level))
    }

    private fun resolveVibrator(context: Context): Vibrator? {
        return try {
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(VibratorManager::class.java)
                manager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            resolved?.takeIf { it.hasVibrator() }
        } catch (_: Throwable) {
            null
        }
    }

    private fun playPlan(activeVibrator: Vibrator, plan: HapticPlan) {
        if (plan.isEmpty || plan.level == HapticsLevel.OFF) {
            cancel()
            return
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (playPlanComposition(activeVibrator, plan)) {
                    return
                }
            }
            playPlanFallback(activeVibrator, plan)
        } catch (_: Throwable) {
            // Haptics must never crash the app (e.g. disabled by policy).
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun playPlanComposition(
        activeVibrator: Vibrator,
        plan: HapticPlan
    ): Boolean {
        val composition = VibrationEffect.startComposition()
        for (pulse in plan.pulses) {
            val resolved = resolvePrimitive(activeVibrator, pulse) ?: return false
            composition.addPrimitive(
                resolved.id,
                resolved.scale.coerceIn(0f, 1f),
                pulse.compositionDelayMs.coerceAtLeast(0L).toInt()
            )
        }
        activeVibrator.vibrate(composition.compose())
        return true
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun resolvePrimitive(
        activeVibrator: Vibrator,
        pulse: HapticPulse
    ): ResolvedPrimitive? {
        fun supports(primitiveId: Int): Boolean = try {
            activeVibrator.areAllPrimitivesSupported(primitiveId)
        } catch (_: Throwable) {
            false
        }
        val click = VibrationEffect.Composition.PRIMITIVE_CLICK
        return when (pulse.primitive) {
            HapticPrimitive.CLICK -> if (supports(click)) {
                ResolvedPrimitive(click, pulse.scale)
            } else {
                null
            }

            HapticPrimitive.THUD -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val thud = VibrationEffect.Composition.PRIMITIVE_THUD
                    when {
                        supports(thud) -> ResolvedPrimitive(thud, pulse.scale)
                        // Preserve the previous fallback: a strong click
                        // replaces an unsupported THUD primitive.
                        supports(click) -> ResolvedPrimitive(
                            click,
                            maxOf(pulse.scale, STRONG_THUD_CLICK_FALLBACK_SCALE)
                        )
                        else -> null
                    }
                } else if (supports(click)) {
                    ResolvedPrimitive(
                        click,
                        maxOf(pulse.scale, STRONG_THUD_CLICK_FALLBACK_SCALE)
                    )
                } else {
                    null
                }
            }

            HapticPrimitive.LOW_TICK -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val lowTick = VibrationEffect.Composition.PRIMITIVE_LOW_TICK
                    val tick = VibrationEffect.Composition.PRIMITIVE_TICK
                    when {
                        supports(lowTick) -> ResolvedPrimitive(lowTick, pulse.scale)
                        supports(tick) -> ResolvedPrimitive(tick, pulse.scale)
                        supports(click) -> ResolvedPrimitive(click, pulse.scale)
                        else -> null
                    }
                } else if (supports(click)) {
                    ResolvedPrimitive(click, pulse.scale)
                } else {
                    null
                }
            }

            HapticPrimitive.TICK -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val tick = VibrationEffect.Composition.PRIMITIVE_TICK
                    when {
                        supports(tick) -> ResolvedPrimitive(tick, pulse.scale)
                        supports(click) -> ResolvedPrimitive(click, pulse.scale)
                        else -> null
                    }
                } else if (supports(click)) {
                    ResolvedPrimitive(click, pulse.scale)
                } else {
                    null
                }
            }
        }
    }

    private fun playPlanFallback(activeVibrator: Vibrator, plan: HapticPlan) {
        val pulses = plan.pulses
        if (pulses.isEmpty()) return
        if (pulses.size == 1 && pulses[0].fallbackPauseMs == 0L) {
            val pulse = pulses[0]
            activeVibrator.vibrate(
                VibrationEffect.createOneShot(
                    pulse.fallbackDurationMs.coerceAtLeast(1L),
                    pulse.fallbackAmplitude.coerceIn(0, 255)
                )
            )
        } else {
            val (timings, amplitudes) = HapticPlanner.waveform(plan)
            activeVibrator.vibrate(
                VibrationEffect.createWaveform(timings, amplitudes, -1)
            )
        }
    }
}
