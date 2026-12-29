package com.lyldz.tesbik.haptics

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.annotation.RequiresApi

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
 */
class TesbihHapticsEngine(context: Context) {

    companion object {
        /** Secondary separator tick is ~45% of a normal bead collision. */
        const val DURAK_LANDED_SCALE = 0.45f
        const val DURAK_LANDED_FALLBACK_DURATION_MS = 8L
    }

    private val vibrator: Vibrator? = resolveVibrator(context.applicationContext)

    fun playBead(
        impactSpeedNormalized: Float,
        isMilestone: Boolean = false,
        isRoundComplete: Boolean = false
    ) {
        val activeVibrator = vibrator ?: return
        val impact = if (impactSpeedNormalized.isFinite()) {
            impactSpeedNormalized.coerceIn(0f, 1f)
        } else {
            0.5f
        }
        val special = isMilestone || isRoundComplete
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (playComposition(activeVibrator, impact, special)) {
                    return
                }
            }
            playFallback(activeVibrator, impact, special)
        } catch (_: Throwable) {
            // Haptics must never crash the app (e.g. disabled by policy).
        }
    }

    /**
     * Lighter second tick once the separator (ayrac) has landed on the lower
     * stack. It deliberately never reproduces the heavier milestone thud.
     */
    fun playDurakLanded(impactSpeedNormalized: Float) {
        val activeVibrator = vibrator ?: return
        val impact = if (impactSpeedNormalized.isFinite()) {
            impactSpeedNormalized.coerceIn(0f, 1f)
        } else {
            0.5f
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (playDurakLandedComposition(activeVibrator, impact)) {
                    return
                }
            }
            playDurakLandedFallback(activeVibrator, impact)
        } catch (_: Throwable) {
            // Haptics must never crash the app (e.g. disabled by policy).
        }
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

    @RequiresApi(Build.VERSION_CODES.R)
    private fun playComposition(
        activeVibrator: Vibrator,
        impact: Float,
        special: Boolean
    ): Boolean {
        val clickId = VibrationEffect.Composition.PRIMITIVE_CLICK
        if (!activeVibrator.areAllPrimitivesSupported(clickId)) {
            return false
        }
        val composition = VibrationEffect.startComposition()
        val clickScale = (0.5f + 0.4f * impact).coerceIn(0.5f, 0.9f)
        if (special) {
            val supportsThud = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                activeVibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_THUD)
            if (supportsThud) {
                composition.addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.8f, 0)
            } else {
                composition.addPrimitive(clickId, 0.9f, 0)
            }
            // Short 45 ms pause, then a lighter click.
            composition.addPrimitive(clickId, 0.55f, 45)
        } else {
            composition.addPrimitive(clickId, clickScale, 0)
        }
        activeVibrator.vibrate(composition.compose())
        return true
    }

    private fun playFallback(activeVibrator: Vibrator, impact: Float, special: Boolean) {
        if (special) {
            val timings = longArrayOf(0L, 22L, 45L, 28L)
            val amplitudes = intArrayOf(0, 200, 0, 150)
            activeVibrator.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
        } else {
            val amplitude = (90 + 130 * impact).toInt().coerceIn(90, 220)
            activeVibrator.vibrate(VibrationEffect.createOneShot(12L, amplitude))
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun playDurakLandedComposition(
        activeVibrator: Vibrator,
        impact: Float
    ): Boolean {
        val scale = ((0.5f + 0.4f * impact) * DURAK_LANDED_SCALE).coerceIn(0.18f, 0.40f)
        val primitive = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                activeVibrator.areAllPrimitivesSupported(
                    VibrationEffect.Composition.PRIMITIVE_LOW_TICK
                ) -> VibrationEffect.Composition.PRIMITIVE_LOW_TICK
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                activeVibrator.areAllPrimitivesSupported(
                    VibrationEffect.Composition.PRIMITIVE_TICK
                ) -> VibrationEffect.Composition.PRIMITIVE_TICK
            activeVibrator.areAllPrimitivesSupported(
                VibrationEffect.Composition.PRIMITIVE_CLICK
            ) -> VibrationEffect.Composition.PRIMITIVE_CLICK
            else -> return false
        }
        val composition = VibrationEffect.startComposition()
        composition.addPrimitive(primitive, scale, 0)
        activeVibrator.vibrate(composition.compose())
        return true
    }

    private fun playDurakLandedFallback(activeVibrator: Vibrator, impact: Float) {
        val normalAmplitude = (90 + 130 * impact).toInt().coerceIn(90, 220)
        val amplitude = (normalAmplitude * DURAK_LANDED_SCALE)
            .toInt()
            .coerceIn(38, 96)
        activeVibrator.vibrate(
            VibrationEffect.createOneShot(DURAK_LANDED_FALLBACK_DURATION_MS, amplitude)
        )
    }
}
