package com.lyldz.tesbik.physics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Pure Kotlin tests for the 1D flexible rope model and its integration with
 * the counting physics engine (Issue #14).
 */
class RopeStringPhysicsTest {

    private fun stepFrames(rope: RopeString, seconds: Float, frameDt: Float): Int {
        var elapsed = 0f
        var frames = 0
        while (elapsed < seconds) {
            rope.stepFrame(frameDt)
            elapsed += frameDt
            frames++
        }
        return frames
    }

    private fun localDeviation(rope: RopeString, indices: IntArray, weights: FloatArray): Float {
        var sum = 0f
        for (j in indices.indices) {
            sum += weights[j] * rope.currentDeviationD(indices[j])
        }
        return sum
    }

    @Test
    fun restStateIsTautWithSubtleNaturalBowAndHasNoJitter() {
        val rope = RopeString()
        assertTrue("node count must sit in 24..32", rope.nodeCount in 24..32)
        assertEquals(0f, rope.restXD(0), 1e-6f)
        assertEquals(0f, rope.restXD(rope.nodeCount - 1), 1e-6f)
        assertTrue(
            "rest bow must stay a subtle taut-strand curve",
            RopeString.DEFAULT_REST_AMPLITUDE_D in 0.02f..0.04f,
        )

        var curvedPoints = 0
        var maxRest = 0f
        var lastRest = Float.NaN
        var signChanges = 0
        for (i in 0 until rope.nodeCount) {
            val rest = rope.restXD(i)
            val magnitude = abs(rest)
            maxRest = max(maxRest, magnitude)
            if (magnitude >= 0.01f) curvedPoints++
            if (lastRest.isFinite() && lastRest * rest < 0f) signChanges++
            lastRest = rest
        }
        assertTrue("rest curve must visibly bow at >=3 nodes, was $curvedPoints", curvedPoints >= 3)
        assertTrue("rest bow is subtle and taut, max=$maxRest", maxRest in 0.015f..0.045f)
        assertTrue("rest curve must be a real curve, not a ruler line", signChanges >= 1)

        // Idle at rest must stay exactly on the natural curve: no shimmer.
        stepFrames(rope, 4f, 1f / 60f)
        assertEquals(0f, rope.maxAbsDeviationD(), 1e-6f)
        assertTrue(rope.isAtRest(1e-6f, 1e-4f))
        for (i in 0 until rope.nodeCount) {
            assertEquals(rope.restXD(i), rope.sampledXD(i, 1f), 1e-5f)
            assertEquals(rope.restXD(i), rope.currentXD(i), 1e-5f)
        }
    }

    @Test
    fun touchForceIsWeightedOverThreeNearestNodes() {
        val rope = RopeString()
        val indices = IntArray(3)
        val weights = FloatArray(3)
        val count = rope.touchDistribution(0.47f, indices, weights)
        assertEquals(3, count)
        var sum = 0f
        for (j in 0 until 3) {
            assertTrue("node index interior", indices[j] in 1 until rope.nodeCount - 1)
            assertTrue("positive weight", weights[j] > 0f)
            sum += weights[j]
        }
        assertEquals(1f, sum, 1e-4f)
        // The nearest node has the largest share and the neighbours both carry
        // a meaningful portion (not a single-node impulse).
        assertTrue(weights[1] > weights[0] && weights[1] > weights[2])
        assertTrue(weights[0] > 0.15f && weights[2] > 0.15f)
        assertTrue("only the 3 nearest nodes are addressed", indices[2] - indices[0] == 2)
    }

    @Test
    fun horizontalDragMovesRopeWithinTautBoundsAndSpreads() {
        val rope = RopeString()
        val indices = IntArray(3)
        val weights = FloatArray(3)
        rope.touchDistribution(0.47f, indices, weights)

        rope.applyHorizontalDrag(0.8f, 0.47f)
        stepFrames(rope, 1f, 1f / 60f)

        val local = localDeviation(rope, indices, weights)
        assertTrue("local rope movement must stay visible yet taut, was $local", local in 0.35f..0.50f)
        val maxDisplacement = rope.maxAbsDeviationD()
        assertTrue(
            "horizontal drag capacity must stay within 0.35..0.55D, was $maxDisplacement",
            maxDisplacement in 0.35f..0.55f,
        )

        // Motion spreads across the connected curve: the two neighbouring touch
        // nodes move, while far nodes lag clearly behind the touched region.
        val leftNeighbour = rope.currentDeviationD(indices[0])
        val rightNeighbour = rope.currentDeviationD(indices[2])
        assertTrue("left neighbour must follow the pull, was $leftNeighbour", leftNeighbour > 0.15f)
        assertTrue("right neighbour must follow the pull, was $rightNeighbour", rightNeighbour > 0.15f)
        val farNode = rope.currentDeviationD(indices[0] - 5)
        assertTrue(
            "far node must lag behind local drag (far=$farNode local=$local)",
            abs(farNode) < abs(local) * 0.6f,
        )

        // Opposite drag is symmetric.
        rope.reset()
        rope.applyHorizontalDrag(-0.8f, 0.47f)
        stepFrames(rope, 1f, 1f / 60f)
        val negativeLocal = localDeviation(rope, indices, weights)
        assertTrue("left drag must reach <= -0.35D, was $negativeLocal", negativeLocal <= -0.35f)

        // Extreme drag input stays bounded on screen.
        rope.reset()
        rope.applyHorizontalDrag(100f, 0.5f)
        stepFrames(rope, 1.5f, 1f / 60f)
        val extremeLocal = localDeviation(rope, indices, weights)
        assertTrue(
            "extreme drag must clamp to the taut horizontal limit, was $extremeLocal",
            extremeLocal <= RopeString.MAX_HORIZONTAL_DRAG_D + 0.03f,
        )
        for (i in 0 until rope.nodeCount) {
            assertTrue(
                "node $i must stay in screen bounds, x=${rope.currentXD(i)}",
                abs(rope.currentXD(i)) <= rope.maxLateralD + 1e-4f,
            )
            assertTrue(rope.currentXD(i).isFinite())
        }
    }

    @Test
    fun releaseSettlesDampedQuicklyAt60And120Hz() {
        val results = ArrayList<Pair<Int, Float>>()
        for (frameRate in listOf(60, 120)) {
            val frameDt = 1f / frameRate
            val rope = RopeString()
            val indices = IntArray(3)
            val weights = FloatArray(3)
            rope.touchDistribution(0.47f, indices, weights)
            rope.applyHorizontalDrag(0.8f, 0.47f)
            stepFrames(rope, 0.4f, frameDt)
            assertTrue("rope must be deflected before release", abs(localDeviation(rope, indices, weights)) > 0.35f)

            rope.endHorizontalDrag()
            var elapsed = 0f
            var settleTime = -1f
            var previousSign = if (localDeviation(rope, indices, weights) >= 0f) 1 else -1
            var oscillations = 0
            var peakAfterRelease = 0f
            while (elapsed < 3f) {
                rope.stepFrame(frameDt)
                elapsed += frameDt
                peakAfterRelease = max(peakAfterRelease, rope.maxAbsDeviationD())
                val local = localDeviation(rope, indices, weights)
                val sign = if (local >= 0f) 1 else if (local < 0f) -1 else 0
                if (sign != 0 && sign != previousSign) {
                    oscillations++
                    previousSign = sign
                }
                if (settleTime < 0f && rope.isAtRest(0.002f, 0.05f)) {
                    settleTime = elapsed
                }
            }
            assertTrue("release must actually swing, peak=$peakAfterRelease", peakAfterRelease > 0.2f)
            assertTrue("release must be a damped oscillation, changes=$oscillations", oscillations >= 1)
            assertTrue(
                "taut rope must settle heavily and quickly at ${frameRate}Hz, was $settleTime",
                settleTime in 0.40f..0.85f,
            )
            // After the settle window there must be zero residual jitter and
            // the rope must be back on its natural rest curve.
            stepFrames(rope, 1f, frameDt)
            assertTrue("must stay at rest without jitter (${frameRate}Hz)", rope.isAtRest(1e-5f, 1e-3f))
            assertEquals(0f, rope.maxAbsDeviationD(), 1e-4f)
            for (i in 0 until rope.nodeCount) {
                assertEquals(
                    "natural rest curve restored at ${frameRate}Hz",
                    rope.restXD(i),
                    rope.currentXD(i),
                    1e-4f,
                )
            }
            results.add(frameRate to settleTime)
        }
        assertTrue(
            "60Hz and 120Hz settle times must agree closely: $results",
            abs(results[0].second - results[1].second) <= 0.2f,
        )
    }

    @Test
    fun longFramePauseIsClampedToFourSubstepsAndNeverBlowsUp() {
        val rope = RopeString()
        rope.applyHorizontalDrag(0.8f, 0.47f)
        repeat(120) {
            val steps = rope.stepFrame(100f)
            assertTrue("max 4 fixed substeps per frame, was $steps", steps in 0..RopeString.MAX_SUBSTEPS)
            for (i in 0 until rope.nodeCount) {
                assertTrue(rope.currentXD(i).isFinite())
                assertTrue(rope.currentVelocityD(i).isFinite())
                assertTrue(abs(rope.currentXD(i)) <= rope.maxLateralD + 1e-4f)
            }
        }
        // While holding the drag the clamped long frames still reach the target
        // instead of exploding or snapping off-screen.
        val indices = IntArray(3)
        val weights = FloatArray(3)
        rope.touchDistribution(0.47f, indices, weights)
        assertTrue(
            "clamped long frames must keep a stable deflection",
            localDeviation(rope, indices, weights) in 0.35f..0.55f,
        )

        rope.endHorizontalDrag()
        var settled = false
        repeat(200) {
            val steps = rope.stepFrame(1000f)
            assertTrue("max 4 fixed substeps per long frame, was $steps", steps in 0..RopeString.MAX_SUBSTEPS)
            if (!settled && rope.isAtRest()) settled = true
        }
        assertTrue("rope must settle after long clamped frames", settled)
        assertTrue(rope.maxAbsXD().isFinite())
        assertEquals(RopeString.DEFAULT_NODE_COUNT, rope.nodeCount)
    }

    @Test
    fun stiffestSpringAndLightestNodeStayStableAt60And120Hz() {
        for (frameRate in listOf(60, 120)) {
            val frameDt = 1f / frameRate
            val rope = RopeString(
                nodeCount = 32,
                springStiffness = RopeString.STIFFEST_SPRING_STIFFNESS,
                damping = 9f,
                nodeMass = RopeString.LIGHTEST_NODE_MASS,
            )
            rope.applyHorizontalDrag(0.8f, 0.4f)
            stepFrames(rope, 0.4f, frameDt)
            assertTrue(
                "stiff/light rope must still move (${frameRate}Hz)",
                rope.maxAbsDeviationD() in 0.35f..0.55f,
            )
            rope.endHorizontalDrag()
            // Also kick it with a release momentum impulse.
            rope.addLateralImpulse(0.4f, 8f)
            stepFrames(rope, 2f, frameDt)
            for (i in 0 until rope.nodeCount) {
                assertTrue("finite node $i at ${frameRate}Hz", rope.currentXD(i).isFinite())
                assertTrue(
                    "bounded node $i at ${frameRate}Hz, x=${rope.currentXD(i)}",
                    abs(rope.currentXD(i)) <= rope.maxLateralD + 1e-4f,
                )
            }
            assertTrue(
                "stiffest/lightest rope must settle at ${frameRate}Hz",
                rope.isAtRest(0.01f, 0.1f),
            )
        }

        // Even beyond the documented stiffest/lightest envelope, parameter
        // clamping keeps the fixed-step integrator finite and on-screen.
        val extreme = RopeString(
            nodeCount = 24,
            springStiffness = 500_000f,
            damping = 4f,
            nodeMass = 0.05f,
        )
        extreme.applyHorizontalDrag(0.9f, 0.5f)
        stepFrames(extreme, 0.5f, 1f / 60f)
        extreme.endHorizontalDrag()
        extreme.addLateralImpulse(0.5f, 30f)
        stepFrames(extreme, 3f, 1f / 60f)
        for (i in 0 until extreme.nodeCount) {
            assertTrue("extreme rope node $i finite", extreme.currentXD(i).isFinite())
            assertTrue(
                "extreme rope node $i bounded",
                abs(extreme.currentXD(i)) <= extreme.maxLateralD + 1e-4f,
            )
        }
    }

    @Test
    fun verticalPullLeavesFaintTensionRippleAndReturnsToNaturalCurve() {
        val engine = TesbihPhysicsEngine()
        engine.configure(0, 0, 99)

        // Rest baseline from the engine snapshot sample.
        val restSample = engine.snapshot.rope
        var restPeak = 0f
        for (i in 0 until restSample.nodeCount) restPeak = max(restPeak, abs(restSample.x[i]))

        engine.updateDrag(0.5f)
        var elapsed = 0f
        val dt = 1f / 60f
        while (elapsed < 0.5f) {
            engine.step(dt)
            elapsed += dt
        }

        val pulled = engine.snapshot.rope
        var pulledPeak = 0f
        var visiblyCurvedNodes = 0
        for (i in 0 until pulled.nodeCount) {
            val x = abs(pulled.x[i])
            pulledPeak = max(pulledPeak, x)
            if (x >= 0.03f) visiblyCurvedNodes++
        }
        // Compare against the straight vertical ruler (x = 0) at the pinned
        // ends: a taut vertical pull leaves a controlled tension ripple at >=3
        // points and clearly exceeds the subtle rest bow without whipping.
        assertTrue(
            "vertical pull must bend >=3 nodes away from a straight line, was $visiblyCurvedNodes",
            visiblyCurvedNodes >= 3,
        )
        assertTrue(
            "vertical pull ripple must be visible yet taut (rest=$restPeak pulled=$pulledPeak)",
            pulledPeak > restPeak + 0.03f && pulledPeak < restPeak + 0.12f,
        )

        // Release: the descending bead drags the local rope bend while it
        // travels, then the rope settles back to its natural rest curve.
        engine.onDragEnd(0f)
        var sawFlightBend = false
        var flightElapsed = 0f
        while (flightElapsed < 2f) {
            engine.step(dt)
            flightElapsed += dt
            val snap = engine.snapshot
            if (snap.inFlightBeads.isNotEmpty()) {
                val sample = snap.rope
                var peak = 0f
                for (i in 0 until sample.nodeCount) peak = max(peak, abs(sample.x[i]))
                if (peak > restPeak + 0.025f) sawFlightBend = true
            }
            if (snap.inFlightBeads.isEmpty() && flightElapsed > 0.3f) break
        }
        assertTrue("descending bead must carry a faint local tension ripple", sawFlightBend)
        assertEquals(1, engine.snapshot.counter)

        // Let the post-collision local sway damp out completely.
        repeat(180) { engine.step(dt) }
        val settled = engine.snapshot
        assertTrue(
            "rope must settle after the flight, max=${settled.rope.x.maxOf { abs(it) }}",
            settled.rope.x.all { it.isFinite() } &&
                settled.rope.x.zip(settled.rope.restX).all { (x, rest) -> abs(x - rest) <= 0.01f },
        )
    }

    @Test
    fun tautRopeContractKeepsVerticalBendAndCollisionRecoilTight() {
        assertTrue(RopeString.DEFAULT_REST_AMPLITUDE_D in 0.02f..0.04f)
        assertTrue(RopeString.VERTICAL_BEND_D in 0.05f..0.09f)
        assertTrue(RopeString.MAX_HORIZONTAL_DRAG_D in 0.30f..0.55f)
        assertTrue(RopeString.DEFAULT_MAX_LATERAL_D <= 0.80f)
        assertTrue(RopeString.DEFAULT_DAMPING > 8f)
        assertTrue(TesbihPhysicsEngine.MAX_BEND_DRIVE_D <= 0.10f)
        assertTrue(TesbihPhysicsEngine.LOCAL_RECOIL_MAX_IMPULSE_D_PER_SEC <= 0.12f)
        assertTrue(TesbihPhysicsEngine.LOCAL_RECOIL_MIN_IMPULSE_D_PER_SEC <= 0.06f)

        // A landing recoil imparts only a tiny lateral micro-ripple, never a
        // visible sideways whip of the cord.
        val rope = RopeString()
        rope.addLateralImpulse(0.5f, TesbihPhysicsEngine.LOCAL_RECOIL_MAX_IMPULSE_D_PER_SEC)
        var impulsePeak = 0f
        repeat(120) {
            rope.stepFrame(1f / 120f)
            impulsePeak = max(impulsePeak, rope.maxAbsDeviationD())
        }
        assertTrue(
            "collision recoil must stay a subtle micro-response, was $impulsePeak",
            impulsePeak < 0.005f,
        )

        // A full vertical pull must stay inside the tightened bend budget and
        // never exceed MAX_BEND_DRIVE_D by more than the discrete-node margin.
        val engine = TesbihPhysicsEngine()
        engine.configure(10, 0, 99)
        var peakDeviation = 0f
        var elapsed = 0f
        while (elapsed < 1f) {
            engine.updateDrag(1f)
            engine.step(1f / 60f)
            elapsed += 1f / 60f
            val sample = engine.snapshot.rope
            for (i in 1 until sample.nodeCount - 1) {
                peakDeviation = max(peakDeviation, abs(sample.x[i] - sample.restX[i]))
            }
        }
        assertTrue(
            "vertical pull must leave a light tension ripple, was $peakDeviation",
            peakDeviation > 0.02f,
        )
        assertTrue(
            "vertical pull must not whip the cord sideways, was $peakDeviation",
            peakDeviation <= TesbihPhysicsEngine.MAX_BEND_DRIVE_D * 1.25f,
        )
    }

    @Test
    fun sampledCurveInterpolatesLinearlyBetweenLastTwoFixedSteps() {
        val rope = RopeString()
        rope.applyHorizontalDrag(0.8f, 0.5f)
        repeat(10) { rope.stepFrame(1f / 120f) }

        assertTrue(rope.interpolationAlpha in 0f..1f)
        for (i in 1 until rope.nodeCount - 1) {
            val previous = rope.sampledXD(i, 0f)
            val current = rope.sampledXD(i, 1f)
            val middle = rope.sampledXD(i, 0.5f)
            assertEquals("linear interpolation at midpoint (node $i)", (previous + current) * 0.5f, middle, 1e-5f)
            assertEquals("alpha=1 is the current step (node $i)", rope.currentXD(i), current, 1e-5f)
        }

        // The engine snapshot exposes the same reusable sampled curve data.
        val engine = TesbihPhysicsEngine()
        engine.configure(0, 0, 99)
        engine.updateHorizontalDrag(0.8f, 0.5f)
        repeat(30) { engine.step(1f / 60f) }
        val sample = engine.snapshot.rope
        assertEquals(engine.rope.nodeCount, sample.nodeCount)
        assertTrue("snapshot rope curve must carry horizontal deflection", sample.x.any { abs(it) > 0.2f })
        assertTrue("snapshot rope curve must carry local slope", sample.slope.any { abs(it) > 0.01f })
    }

    @Test
    fun horizontalMotionNeverTriggersCountingRoundsDuraksSoundsOrHaptics() {
        val engine = TesbihPhysicsEngine()
        engine.configure(32, 0, 99)
        val before = engine.snapshot
        val durakBefore = before.duraks.associate { it.beadNumber to it.phase }
        val targetBefore = before.target

        val events = ArrayList<PhysicsEvent>()
        val dt = 1f / 120f
        engine.updateHorizontalDrag(0.8f, 0.47f)
        var elapsed = 0f
        var peakSway = 0f
        while (elapsed < 1f) {
            events += engine.step(dt)
            elapsed += dt
            for (x in engine.snapshot.rope.x) peakSway = max(peakSway, abs(x))
        }
        // Sweep to the other side and flick-release with horizontal momentum.
        engine.updateHorizontalDrag(-0.7f, 0.62f)
        while (elapsed < 1.8f) {
            events += engine.step(dt)
            elapsed += dt
            for (x in engine.snapshot.rope.x) peakSway = max(peakSway, abs(x))
        }
        engine.onHorizontalDragEnd(4.5f, 0.62f)
        while (elapsed < 3.5f) {
            events += engine.step(dt)
            elapsed += dt
        }

        assertTrue("horizontal-only gestures must emit no physics events: $events", events.isEmpty())
        val after = engine.snapshot
        assertEquals(32, after.counter)
        assertEquals(0, after.completedRounds)
        assertEquals(targetBefore, after.target)
        assertEquals(0f, after.dragProgress, 1e-6f)
        assertFalse(after.isDragging)
        assertTrue(after.inFlightBeads.isEmpty())
        assertTrue(after.duraks.isNotEmpty())
        for (durak in after.duraks) {
            assertEquals(durakBefore[durak.beadNumber], durak.phase)
        }
        assertTrue("rope should have visibly swayed from pure horizontal input, peak=$peakSway", peakSway > 0.25f)
        assertTrue(
            "rope should be calm again long after the horizontal release",
            after.rope.x.zip(after.rope.restX).all { (x, rest) -> abs(x - rest) < 0.05f },
        )

        // Horizontal drag plus a small sub-threshold vertical tremor must only
        // snap back (no count, no durak landing, no round change), exactly like
        // the pure-vertical threshold protection.
        val jitterEngine = TesbihPhysicsEngine()
        jitterEngine.configure(32, 0, 99)
        jitterEngine.updateHorizontalDrag(0.5f, 0.47f)
        jitterEngine.updateDrag(0.06f)
        jitterEngine.onDragEnd(0f)
        val jitterEvents = ArrayList<PhysicsEvent>()
        repeat(180) { jitterEvents += jitterEngine.step(dt) }
        assertTrue(
            "sub-threshold jitter must never count: ${jitterEvents.filter { it.kind == PhysicsEventKind.COUNT_CHANGED }}",
            jitterEvents.none { it.kind == PhysicsEventKind.COUNT_CHANGED },
        )
        assertTrue(
            "sub-threshold jitter must never land a durak",
            jitterEvents.none { it.kind == PhysicsEventKind.DURAK_LANDED },
        )
        assertTrue(
            "sub-threshold release should snap back quietly",
            jitterEvents.any { it.kind == PhysicsEventKind.SNAPPED_BACK },
        )
        assertEquals(32, jitterEngine.snapshot.counter)
        assertEquals(0, jitterEngine.snapshot.completedRounds)
    }

    @Test
    fun verticalCountingLimitsAndIndependentDurakFallStayIntactWithRopeActive() {
        val dt = 1f / 120f

        // 33 mode: 32 -> 33 stays visible with a divider; the next bead opens
        // the new round as bead 1, while 33's separator falls independently.
        run {
            val engine = TesbihPhysicsEngine()
            engine.configure(32, 0, 33)
            engine.updateHorizontalDrag(0.8f, 0.47f)
            repeat(20) { engine.step(dt) }
            engine.onHorizontalDragEnd(1.5f, 0.47f)

            engine.triggerTapAdvance()
            val events = ArrayList<PhysicsEvent>()
            var elapsed = 0f
            while (elapsed < 2.5f) {
                events += engine.step(dt)
                elapsed += dt
            }
            val counts = events.filter { it.kind == PhysicsEventKind.COUNT_CHANGED }
            assertEquals(1, counts.size)
            val at33 = counts.single()
            assertEquals(33, at33.newCounter)
            assertTrue(at33.isMilestone)
            assertFalse(at33.isRoundComplete)
            assertEquals(0, at33.newCompletedRounds)
            val landings = events.filter { it.kind == PhysicsEventKind.DURAK_LANDED }
            assertEquals("independent 33 separator must land once", 1, landings.size)
            assertTrue(events.indexOf(landings.single()) > events.indexOf(at33))
            val durak33 = engine.snapshot.duraks.first { it.beadNumber == 33 }
            assertEquals(DurakPhase.SEATED, durak33.phase)
            assertEquals(DurakStack.LOWER, durak33.stack)
            assertTrue(durak33.landed)

            engine.triggerTapAdvance()
            val nextEvents = ArrayList<PhysicsEvent>()
            elapsed = 0f
            while (elapsed < 2.5f) {
                nextEvents += engine.step(dt)
                elapsed += dt
            }
            val nextCount = nextEvents.single { it.kind == PhysicsEventKind.COUNT_CHANGED }
            assertEquals(1, nextCount.newCounter)
            assertTrue(nextCount.isRoundComplete)
            assertEquals(1, nextCount.newCompletedRounds)
            assertEquals(1, engine.snapshot.completedRounds)
        }

        // 99 mode: 98 -> 99 milestone, the imame is visible but not counted and
        // closes the round; each 33/66/99 separator falls on its own.
        run {
            val engine = TesbihPhysicsEngine()
            engine.configure(98, 0, 99)
            engine.updateHorizontalDrag(-0.7f, 0.55f)
            repeat(20) { engine.step(dt) }
            engine.onHorizontalDragEnd(0f, 0.55f)

            engine.triggerTapAdvance()
            val events = ArrayList<PhysicsEvent>()
            var elapsed = 0f
            while (elapsed < 2.5f) {
                events += engine.step(dt)
                elapsed += dt
            }
            val counts99 = events.filter { it.kind == PhysicsEventKind.COUNT_CHANGED }
            assertEquals(1, counts99.size)
            assertEquals(99, counts99.single().newCounter)
            assertTrue(counts99.single().isMilestone)
            assertFalse(counts99.single().isRoundComplete)
            assertEquals(1, events.count { it.kind == PhysicsEventKind.DURAK_LANDED })
            assertEquals(99, engine.snapshot.counter)
            assertEquals(0, engine.snapshot.completedRounds)

            engine.triggerTapAdvance()
            assertEquals(100, engine.snapshot.inFlightBeads.single().beadNumber)
            val imameEvents = ArrayList<PhysicsEvent>()
            elapsed = 0f
            while (elapsed < 2.5f) {
                imameEvents += engine.step(dt)
                elapsed += dt
            }
            val imamePass = imameEvents.single { it.kind == PhysicsEventKind.COUNT_CHANGED }
            assertEquals(0, imamePass.delta)
            assertTrue(imamePass.isMilestone)
            assertTrue(imamePass.isRoundComplete)
            assertEquals(0, imamePass.newCounter)
            assertEquals(1, imamePass.newCompletedRounds)
            assertEquals(0, engine.snapshot.counter)
            assertEquals(1, engine.snapshot.completedRounds)
        }

        // 100 mode: 98 -> 99 milestone, then the counted imame at 100 closes
        // the round and resets the counter to 0.
        run {
            val engine = TesbihPhysicsEngine()
            engine.configure(98, 0, 100)
            engine.updateHorizontalDrag(0.6f, 0.47f)
            repeat(20) { engine.step(dt) }
            engine.onHorizontalDragEnd(0f, 0.47f)

            engine.triggerTapAdvance()
            var events = ArrayList<PhysicsEvent>()
            var elapsed = 0f
            while (elapsed < 2.5f) {
                events += engine.step(dt)
                elapsed += dt
            }
            val at99 = events.filter { it.kind == PhysicsEventKind.COUNT_CHANGED }.single()
            assertEquals(99, at99.newCounter)
            assertTrue(at99.isMilestone)
            assertFalse(at99.isRoundComplete)
            assertEquals(1, events.count { it.kind == PhysicsEventKind.DURAK_LANDED })

            engine.triggerTapAdvance()
            assertEquals(100, engine.snapshot.inFlightBeads.single().beadNumber)
            events = ArrayList()
            elapsed = 0f
            while (elapsed < 2.5f) {
                events += engine.step(dt)
                elapsed += dt
            }
            val at100 = events.single { it.kind == PhysicsEventKind.COUNT_CHANGED }
            assertEquals(1, at100.delta)
            assertTrue(at100.isMilestone)
            assertTrue(at100.isRoundComplete)
            assertEquals(0, at100.newCounter)
            assertEquals(1, at100.newCompletedRounds)
            assertEquals(0, engine.snapshot.counter)
            assertEquals(1, engine.snapshot.completedRounds)
        }
    }

    @Test
    fun ropeSamplesStayFiniteUnderRepeatedSweepsAndLongDt() {
        val engine = TesbihPhysicsEngine()
        engine.configure(0, 0, 100)
        val dt = 1f / 90f
        repeat(180) { frame ->
            val phase = frame % 30
            engine.updateHorizontalDrag(
                displacementD = if (phase < 15) 0.9f else -0.9f,
                touchYFraction = 0.25f + 0.5f * (phase / 30f),
            )
            engine.step(dt)
            val sample = engine.snapshot.rope
            assertTrue(sample.x.all { it.isFinite() })
            assertTrue(sample.slope.all { it.isFinite() })
            assertTrue(sample.x.all { abs(it) <= engine.rope.maxLateralD + 1e-3f })
        }
        engine.onHorizontalDragEnd(0f, 0.5f)
        repeat(60) { engine.step(100f) }
        val sample = engine.snapshot.rope
        assertTrue(sample.x.all { it.isFinite() })
        assertTrue(sqrt(sample.x.sumOf { (it * it).toDouble() }.toFloat()).isFinite())
        assertEquals(0, engine.snapshot.counter)
        assertTrue(engine.snapshot.inFlightBeads.isEmpty())
    }

    @Test
    fun reusableDrawFrameMirrorsStateWithoutReplacingBuffers() {
        val engine = TesbihPhysicsEngine()
        engine.configure(32, 0, 99)
        val first = engine.prepareDrawFrame()
        assertEquals(32, first.counter)
        assertEquals(0, first.inFlightCount)
        assertEquals(99, first.target)
        assertEquals(engine.rope.nodeCount, first.rope.nodeCount)

        engine.triggerTapAdvance()
        val second = engine.prepareDrawFrame()
        assertSame("draw frame object must be reused", first, second)
        assertEquals(1, second.inFlightCount)
        assertEquals(33, second.inFlightBeadNumber[0])
        assertEquals(1, second.inFlightDirection[0])
        assertTrue(second.duraks.count >= 1)
        assertTrue(second.duraks.hasVisual[0])
        assertTrue(second.duraks.yFromGapCenterD[0].isFinite())

        engine.step(1f / 120f)
        val third = engine.prepareDrawFrame()
        assertSame("draw frame object must stay reused", first, third)
        assertTrue(third.rope.x.any { it.isFinite() })
        assertTrue(third.rope.slope.any { it.isFinite() })
    }
}
