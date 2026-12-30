package com.lyldz.tesbik.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TesbihSeriesModeTransitionTest {

    private val preset = TesbihPresets.PRESETS.first()
    private val custom50 = ZikirItem(
        id = "custom_50",
        name = "Özel 50",
        arabic = "",
        defaultTarget = 50,
        isCustom = true
    )

    @Test
    fun sameModeAndResolvedTargetIsNoOp() {
        // B1: tapping the already selected preset segment must keep the round.
        assertNull(
            planSeriesModeTransition(
                currentMode = SeriesMode.M33,
                currentTarget = 33,
                activeZikir = preset,
                newMode = SeriesMode.M33
            )
        )
        // B1+B2: custom zikir's SERBEST target is already 50; tapping Serbest
        // while selected must not reset the round or drop the target.
        assertNull(
            planSeriesModeTransition(
                currentMode = SeriesMode.SERBEST,
                currentTarget = 50,
                activeZikir = custom50,
                newMode = SeriesMode.SERBEST
            )
        )
    }

    @Test
    fun customDefaultTargetIsPreservedWhenSelectingSerbest() {
        val transition = planSeriesModeTransition(
            currentMode = SeriesMode.M99,
            currentTarget = 99,
            activeZikir = custom50,
            newMode = SeriesMode.SERBEST
        )
        assertNotNull("mode change must produce a transition", transition)
        assertEquals(50, transition!!.target)
    }

    @Test
    fun presetSerbestModeResolvesToUnboundedTarget() {
        val transition = planSeriesModeTransition(
            currentMode = SeriesMode.M99,
            currentTarget = 99,
            activeZikir = preset,
            newMode = SeriesMode.SERBEST
        )
        assertNotNull(transition)
        assertNull(transition!!.target)
    }

    @Test
    fun switchingToSmallerTargetResolvesNewTargetForReset() {
        // M-04: switching M99 (counter could be 50) to M33 must transition to 33.
        val transition = planSeriesModeTransition(
            currentMode = SeriesMode.M99,
            currentTarget = 99,
            activeZikir = preset,
            newMode = SeriesMode.M33
        )
        assertNotNull(transition)
        assertEquals(33, transition!!.target)
    }
}
