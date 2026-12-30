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

    @Test
    fun ozelSameTargetIsNoOp() {
        assertNull(
            planSeriesModeTransition(
                currentMode = SeriesMode.OZEL,
                currentTarget = 313,
                activeZikir = preset,
                newMode = SeriesMode.OZEL,
                customSeriesTarget = 313
            )
        )
    }

    @Test
    fun switchingFromM99ToOzelUsesStoredCustomTarget() {
        val transition = planSeriesModeTransition(
            currentMode = SeriesMode.M99,
            currentTarget = 99,
            activeZikir = preset,
            newMode = SeriesMode.OZEL,
            customSeriesTarget = 313
        )
        assertNotNull(transition)
        assertEquals(313, transition!!.target)
    }

    @Test
    fun switchingFromOzelToM33UsesNewModeTarget() {
        val transition = planSeriesModeTransition(
            currentMode = SeriesMode.OZEL,
            currentTarget = 313,
            activeZikir = preset,
            newMode = SeriesMode.M33,
            customSeriesTarget = 313
        )
        assertNotNull(transition)
        assertEquals(33, transition!!.target)
    }

    @Test
    fun ozelWithoutValidTargetDoesNotTransition() {
        assertNull(
            planSeriesModeTransition(
                currentMode = SeriesMode.M99,
                currentTarget = 99,
                activeZikir = preset,
                newMode = SeriesMode.OZEL,
                customSeriesTarget = null
            )
        )
        assertNull(
            planSeriesModeTransition(
                currentMode = SeriesMode.M99,
                currentTarget = 99,
                activeZikir = preset,
                newMode = SeriesMode.OZEL,
                customSeriesTarget = 0
            )
        )
        assertNull(
            planSeriesModeTransition(
                currentMode = SeriesMode.M99,
                currentTarget = 99,
                activeZikir = preset,
                newMode = SeriesMode.OZEL,
                customSeriesTarget = 10001
            )
        )
    }

    @Test
    fun tesbihatAlwaysResolvesTo99AndSameModeIsNoOp() {
        assertEquals(99, resolveSeriesModeTarget(custom50, SeriesMode.TESBIHAT, 313))
        assertEquals(99, resolveSeriesModeTarget(preset, SeriesMode.TESBIHAT, null))

        val transition = planSeriesModeTransition(
            currentMode = SeriesMode.M99,
            currentTarget = 99,
            activeZikir = preset,
            newMode = SeriesMode.TESBIHAT,
            customSeriesTarget = 313
        )
        assertNotNull(transition)
        assertEquals(99, transition!!.target)

        assertNull(
            planSeriesModeTransition(
                currentMode = SeriesMode.TESBIHAT,
                currentTarget = 99,
                activeZikir = preset,
                newMode = SeriesMode.TESBIHAT,
                customSeriesTarget = 313
            )
        )
    }

    @Test
    fun ozelResolvesOnlyValidCustomTarget() {
        assertEquals(313, resolveSeriesModeTarget(preset, SeriesMode.OZEL, 313))
        assertEquals(1, resolveSeriesModeTarget(preset, SeriesMode.OZEL, 1))
        assertEquals(10000, resolveSeriesModeTarget(preset, SeriesMode.OZEL, 10000))
        assertNull(resolveSeriesModeTarget(preset, SeriesMode.OZEL, null))
        assertNull(resolveSeriesModeTarget(preset, SeriesMode.OZEL, 0))
        assertNull(resolveSeriesModeTarget(preset, SeriesMode.OZEL, 10001))
    }

    @Test
    fun seriesModeForTargetNeverAutoSelectsTesbihatOrOzel() {
        assertEquals(SeriesMode.M33, seriesModeForTarget(33))
        assertEquals(SeriesMode.M99, seriesModeForTarget(99))
        assertEquals(SeriesMode.M100, seriesModeForTarget(100))
        assertEquals(SeriesMode.SERBEST, seriesModeForTarget(313))
        assertEquals(SeriesMode.SERBEST, seriesModeForTarget(null))
        assertEquals(
            50,
            resolveSeriesModeTarget(custom50, SeriesMode.SERBEST, 313)
        )
        assertNull(resolveSeriesModeTarget(preset, SeriesMode.SERBEST, 313))
        assertEquals(33, resolveSeriesModeTarget(custom50, SeriesMode.M33, 313))
        assertEquals(99, resolveSeriesModeTarget(custom50, SeriesMode.M99, 313))
        assertEquals(100, resolveSeriesModeTarget(custom50, SeriesMode.M100, 313))
    }
}
