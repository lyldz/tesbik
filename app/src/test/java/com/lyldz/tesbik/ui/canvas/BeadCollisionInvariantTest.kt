package com.lyldz.tesbik.ui.canvas

import com.lyldz.tesbik.physics.DurakPhase
import com.lyldz.tesbik.physics.DurakStack
import com.lyldz.tesbik.physics.PhysicsDrawFrame
import com.lyldz.tesbik.physics.RopeCurveMath
import com.lyldz.tesbik.physics.StrandLayoutMath
import com.lyldz.tesbik.physics.TesbihPhysicsEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max

/**
 * Hard collision invariants for the strand:
 *  - no moving bead may ever overlap its nearest upper/lower neighbour
 *    (centre distance >= 1.0D between bead centres, with the appropriate
 *    imame / separator clearance), including drag, flight, collision frames
 *    and the 1.0D seating transition;
 *  - separators (divider disks) never sink into a neighbouring bead;
 *  - every drawn bead/imame/divider/durak centre lies exactly on the rope
 *    curve at its own height, and the cord path evaluates that same curve.
 */
class BeadCollisionInvariantTest {

    private val beadHalfD = 0.5f
    private val imameHalfD = 0.86f
    private val dividerHalfHeightD = DividerStyles.allStyles().maxOf { it.ryRatio }
    private val tol = 1e-3f
    private val viewportHeightD = 8.5f
    private val gapCenterFraction = 0.47f

    private data class Item(
        val number: Int,
        val yD: Float,
        val kind: Int,
        val moving: Boolean,
    ) {
        val halfD: Float
            get() = if (kind == KIND_IMAME) 0.86f else 0.5f
    }

    private data class DurakItem(
        val number: Int,
        val yD: Float,
        val hasVisual: Boolean,
    )

    private data class Layout(
        val items: List<Item>,
        val duraks: List<DurakItem>,
        val slideOffsetD: Float,
        val inFlightCount: Int,
    )

    private fun sampleLayout(engine: TesbihPhysicsEngine): Layout {
        val frame = engine.prepareDrawFrame()
        return buildLayout(frame, engine)
    }

    private fun buildLayout(frame: PhysicsDrawFrame, engine: TesbihPhysicsEngine): Layout {
        val target = frame.target?.takeIf { it > 0 }
        val counter = frame.counter
        val slide = frame.slideOffsetD
        val probeNumbers = IntArray(64)
        val probeDirections = IntArray(64)
        val probeProgress = FloatArray(64)
        val probeCount = StrandLayoutMath.fillProbes(
            target = target,
            counter = counter,
            inFlightNumbers = frame.inFlightBeadNumber,
            inFlightDirections = frame.inFlightDirection,
            inFlightProgress = frame.inFlightProgress,
            inFlightCount = frame.inFlightCount,
            dragProgress = frame.dragProgress,
            outNumbers = probeNumbers,
            outDirections = probeDirections,
            outProgress = probeProgress,
        )

        val slotCount = 12
        val upperYs = FloatArray(slotCount)
        val lowerYs = FloatArray(slotCount)
        for (i in 0 until slotCount) {
            upperYs[i] = StrandLayoutMath.upperSlotYD(
                target, counter, probeNumbers, probeDirections, probeProgress, probeCount, i, slide,
            )
            lowerYs[i] = StrandLayoutMath.lowerSlotYD(
                target, counter, probeNumbers, probeDirections, probeProgress, probeCount, i, slide,
            )
        }

        val hiddenUpper = HashSet<Int>()
        val hiddenLower = HashSet<Int>()
        for (i in 0 until frame.inFlightCount) {
            val number = frame.inFlightBeadNumber[i]
            if (frame.inFlightDirection[i] >= 0) hiddenUpper.add(number) else hiddenLower.add(number)
        }
        val dragDir = StrandLayoutMath.dragDirection(frame.dragProgress)
        val dragNumber = if (dragDir != 0) {
            StrandLayoutMath.dragBeadNumber(
                target, counter,
                frame.inFlightDirection, frame.inFlightCount, dragDir,
            )
        } else {
            0
        }
        var dragIsInFlight = false
        if (dragDir != 0) {
            for (i in 0 until frame.inFlightCount) {
                if (frame.inFlightDirection[i] == dragDir &&
                    frame.inFlightBeadNumber[i] == dragNumber
                ) {
                    dragIsInFlight = true
                    break
                }
            }
        }
        val showDrag = dragDir != 0 && !dragIsInFlight
        if (showDrag) {
            if (dragDir > 0) hiddenUpper.add(dragNumber) else hiddenLower.add(dragNumber)
        }

        val items = ArrayList<Item>()
        for (i in 0 until slotCount) {
            val number = StrandLayoutMath.upperNumber(target, counter, i)
            if (!hiddenUpper.contains(number)) {
                items.add(
                    Item(
                        number = number,
                        yD = upperYs[i],
                        kind = if (engine.isImameBead(number)) KIND_IMAME else KIND_BEAD,
                        moving = false,
                    )
                )
            }
            val lowNumber = StrandLayoutMath.lowerNumber(target, counter, i)
            if (!hiddenLower.contains(lowNumber)) {
                items.add(
                    Item(
                        number = lowNumber,
                        yD = lowerYs[i],
                        kind = if (engine.isImameBead(lowNumber)) KIND_IMAME else KIND_BEAD,
                        moving = false,
                    )
                )
            }
        }
        val duraks = ArrayList<DurakItem>()
        val b = frame.duraks
        for (i in 0 until b.count) {
            duraks.add(
                DurakItem(
                    number = b.beadNumber[i],
                    yD = b.yFromGapCenterD[i],
                    hasVisual = b.hasVisual[i],
                )
            )
        }
        fun clampMoving(proposed: Float, kind: Int, direction: Int, base: Float): Float {
            var y = proposed
            val movingHalf = if (kind == KIND_IMAME) imameHalfD else beadHalfD
            for (other in items) {
                y = StrandLayoutMath.constrainMovingYD(
                    proposedYD = y,
                    movingHalfD = movingHalf,
                    direction = direction,
                    baseYD = base,
                    neighborYD = other.yD,
                    neighborHalfD = other.halfD,
                )
            }
            for (durak in duraks) {
                if (!durak.hasVisual) continue
                y = StrandLayoutMath.constrainMovingYD(
                    proposedYD = y,
                    movingHalfD = movingHalf,
                    direction = direction,
                    baseYD = base,
                    neighborYD = durak.yD,
                    neighborHalfD = dividerHalfHeightD,
                )
            }
            return y
        }
        for (i in 0 until frame.inFlightCount) {
            val direction = frame.inFlightDirection[i]
            val number = frame.inFlightBeadNumber[i]
            val progress = frame.inFlightProgress[i].coerceIn(0f, 1f)
            val slot = if (direction >= 0) {
                StrandLayoutMath.upperSlotIndex(target, counter, number)
            } else {
                StrandLayoutMath.lowerSlotIndex(target, counter, number)
            }
            val base = if (direction >= 0 && slot in 0 until slotCount) {
                upperYs[slot]
            } else if (direction < 0 && slot in 0 until slotCount) {
                lowerYs[slot]
            } else {
                Float.NaN
            }
            assertTrue("in-flight bead $number slot $slot must be in range", !base.isNaN())
            val kind = if (engine.isImameBead(number)) KIND_IMAME else KIND_BEAD
            val proposed = StrandLayoutMath.movingItemYD(base, direction, progress)
            items.add(
                Item(
                    number = number,
                    yD = clampMoving(proposed, kind, direction, base),
                    kind = kind,
                    moving = true,
                )
            )
        }
        if (showDrag) {
            val progress = TesbihPhysicsEngine.dragToGapProgress(frame.dragProgress)
            val slot = if (dragDir >= 0) {
                StrandLayoutMath.upperSlotIndex(target, counter, dragNumber)
            } else {
                StrandLayoutMath.lowerSlotIndex(target, counter, dragNumber)
            }
            val base = if (dragDir >= 0 && slot in 0 until slotCount) {
                upperYs[slot]
            } else if (dragDir < 0 && slot in 0 until slotCount) {
                lowerYs[slot]
            } else {
                Float.NaN
            }
            assertTrue("dragged bead $dragNumber slot $slot must be in range", !base.isNaN())
            val kind = if (engine.isImameBead(dragNumber)) KIND_IMAME else KIND_BEAD
            val proposed = StrandLayoutMath.movingItemYD(base, dragDir, progress)
            items.add(
                Item(
                    number = dragNumber,
                    yD = clampMoving(proposed, kind, dragDir, base),
                    kind = kind,
                    moving = true,
                )
            )
        }
        return Layout(items, duraks, slide, frame.inFlightCount)
    }

    private fun assertLayoutInvariant(layout: Layout, label: String) {
        // 1) Every pair of bead/imame centres keeps its physical clearance.
        for (i in layout.items.indices) {
            val a = layout.items[i]
            assertTrue("$label: item ${a.number} y finite (${a.yD})", a.yD.isFinite())
            for (j in i + 1 until layout.items.size) {
                val b = layout.items[j]
                val minSeparation = a.halfD + b.halfD
                val distance = abs(a.yD - b.yD)
                assertTrue(
                    "$label: bead ${a.number}(y=${a.yD},moving=${a.moving}) overlaps " +
                        "bead ${b.number}(y=${b.yD},moving=${b.moving}); distance=$distance " +
                        "required>=$minSeparation",
                    distance >= minSeparation - tol,
                )
            }
        }

        // 2) Each moving bead specifically keeps at least 1.0D (or imame
        //    equivalent) from its nearest upper and lower bead neighbour.
        for (a in layout.items.filter { it.moving }) {
            var upperNeighbour: Item? = null
            var lowerNeighbour: Item? = null
            for (b in layout.items) {
                if (b === a) continue
                if (b.yD < a.yD - 1e-4f) {
                    if (upperNeighbour == null || b.yD > upperNeighbour.yD) upperNeighbour = b
                }
                if (b.yD > a.yD + 1e-4f) {
                    if (lowerNeighbour == null || b.yD < lowerNeighbour.yD) lowerNeighbour = b
                }
            }
            upperNeighbour?.let {
                val required = a.halfD + it.halfD
                val distance = a.yD - it.yD
                assertTrue(
                    "$label: moving bead ${a.number} too close to upper neighbour " +
                        "${it.number}; distance=$distance required>=$required",
                    distance >= required - tol,
                )
            }
            lowerNeighbour?.let {
                val required = a.halfD + it.halfD
                val distance = it.yD - a.yD
                assertTrue(
                    "$label: moving bead ${a.number} too close to lower neighbour " +
                        "${it.number}; distance=$distance required>=$required",
                    distance >= required - tol,
                )
            }
        }

        // 3) Visible divider disks never sink into any bead/imame body.
        for (durak in layout.duraks) {
            if (!durak.hasVisual) continue
            for (item in layout.items) {
                val required = item.halfD + dividerHalfHeightD
                val distance = abs(item.yD - durak.yD)
                assertTrue(
                    "$label: durak ${durak.number}(y=${durak.yD}) overlaps " +
                        "item ${item.number}(y=${item.yD}); distance=$distance required>=$required",
                    distance >= required - tol,
                )
            }
        }
    }

    private fun runAndCollect(
        engine: TesbihPhysicsEngine,
        seconds: Float,
        label: String,
        onFrame: (Layout) -> Unit = {},
    ) {
        val dt = 1f / 120f
        var elapsed = 0f
        var frameIndex = 0
        while (elapsed < seconds) {
            val layout = sampleLayout(engine)
            assertLayoutInvariant(layout, "$label@$frameIndex")
            onFrame(layout)
            engine.step(dt)
            elapsed += dt
            frameIndex++
        }
    }

    @Test
    fun forwardAndBackwardDragNeverOverlapAcrossSeamsAndImame() {
        val cases = listOf(
            Triple(99, 10, 1), // ordinary bead
            Triple(99, 32, 1), // bead 33 dragging its divider seam
            Triple(99, 33, 1), // bead 34 crossing the seated divider after 33
            Triple(99, 65, 1), // bead 66 dragging its divider seam
            Triple(99, 66, 1), // bead 67 crossing the seated divider after 66
            Triple(99, 98, 1), // bead 99 into the imame seam
            Triple(99, 99, 1), // non-counted imame into lower stack
            Triple(100, 99, 1), // counted imame into lower stack
            Triple(33, 32, 1), // 33 mode divider bead
            Triple(33, 33, 1), // next-round bead 1 over the 33 divider
            Triple(99, 33, -1), // undo bead 33 with lifting divider
            Triple(99, 66, -1), // undo bead 66 with lifting divider
            Triple(99, 98, -1), // undo ordinary bead
            Triple(100, 0, -1), // undo imame across round boundary
            Triple(33, 1, -1), // undo new-round opener back to 33
        )
        for ((target, startCounter, direction) in cases) {
            val engine = TesbihPhysicsEngine()
            engine.configure(startCounter, 0, target)
            val dragRaws = if (direction > 0) {
                listOf(0.05f, 0.20f, 0.35f, 0.50f, 0.5833f, 0.75f, 1.0f, 1.25f)
            } else {
                listOf(-0.05f, -0.20f, -0.35f, -0.50f, -0.70f, -1.0f, -1.25f)
            }
            val label = "drag target=$target counter=$startCounter dir=$direction"
            for (raw in dragRaws) {
                engine.updateDrag(raw)
                runAndCollect(engine, 0.04f, "$label raw=$raw hold")
            }
            // Release at the clamped contact boundary and sample the whole
            // flight, collision and 1.0D seating transition.
            engine.updateDrag(direction * 0.75f)
            engine.onDragEnd(0f)
            runAndCollect(engine, 1.2f, "$label release")
        }
    }

    @Test
    fun flightCollisionAndSeatingTransitionsStayCollisionFree() {
        val forwardCases = listOf(
            Pair(99, 10), Pair(99, 32), Pair(99, 33), Pair(99, 65),
            Pair(99, 66), Pair(99, 98), Pair(99, 99), Pair(100, 99),
            Pair(100, 98), Pair(33, 32), Pair(33, 33),
        )
        for ((target, startCounter) in forwardCases) {
            val engine = TesbihPhysicsEngine()
            engine.configure(startCounter, 0, target)
            engine.triggerTapAdvance()
            var sawCollision = false
            var sawSeatingSlide = false
            runAndCollect(engine, 1.3f, "forward target=$target counter=$startCounter") { layout ->
                if (layout.slideOffsetD != 0f) sawSeatingSlide = true
            }
            // Check the count event did happen (except maybe exact repeated state).
            sawCollision = engine.snapshot.counter != startCounter ||
                engine.snapshot.completedRounds > 0
            assertTrue(
                "forward case target=$target counter=$startCounter must advance state",
                sawCollision,
            )
            assertTrue(
                "forward case target=$target counter=$startCounter must exercise the seating slide",
                sawSeatingSlide,
            )
        }

        val backwardCases = listOf(
            Triple(99, 33, 0), Triple(99, 66, 0), Triple(99, 99, 0),
            Triple(100, 0, 1), Triple(99, 0, 1),
            Triple(33, 0, 1), Triple(33, 1, 0), Triple(99, 1, 0),
        )
        for ((target, startCounter, rounds) in backwardCases) {
            val engine = TesbihPhysicsEngine()
            engine.configure(startCounter, rounds, target)
            engine.updateDrag(-0.75f)
            engine.onDragEnd(0f)
            var sawSeatingSlide = false
            runAndCollect(engine, 1.3f, "backward target=$target counter=$startCounter") { layout ->
                if (layout.slideOffsetD != 0f) sawSeatingSlide = true
            }
            assertTrue(
                "backward case target=$target counter=$startCounter must exercise the seating slide",
                sawSeatingSlide,
            )
        }
    }

    @Test
    fun rapidMultiPullsNeverOverlapThroughQueuedFlightsAndSlides() {
        for (count in 1..4) {
            val engine = TesbihPhysicsEngine()
            engine.configure(31, 0, 99)
            repeat(count) { engine.triggerTapAdvance() }
            runAndCollect(engine, 2.2f, "rapidTaps count=$count")
            assertEquals(31 + count, engine.snapshot.counter)
            assertTrue(engine.snapshot.inFlightBeads.isEmpty())
        }
        // Rapid forward + overlapping undo (mixed directions).
        val engine = TesbihPhysicsEngine()
        engine.configure(99, 0, 100)
        engine.triggerTapAdvance()
        engine.updateDrag(-0.5f)
        engine.onDragEnd(0f)
        runAndCollect(engine, 2.0f, "mixedImameForwardUndo")
    }

    @Test
    fun draggingAgainstOpposingFlightNeverOverlaps() {
        // Forward bead already in the gap while the finger drags a bead upward.
        val forwardFirst = TesbihPhysicsEngine()
        forwardFirst.configure(50, 0, 99)
        forwardFirst.triggerTapAdvance()
        repeat(4) { forwardFirst.step(1f / 120f) }
        forwardFirst.updateDrag(-0.5f)
        runAndCollect(forwardFirst, 0.25f, "dragUpWhileForwardInFlight")
        forwardFirst.onDragEnd(0f)
        runAndCollect(forwardFirst, 1.2f, "dragUpReleaseWhileForwardInFlight")

        // Backward bead already in flight while the finger drags a bead down.
        val backwardFirst = TesbihPhysicsEngine()
        backwardFirst.configure(50, 0, 99)
        backwardFirst.updateDrag(-0.5f)
        backwardFirst.onDragEnd(0f)
        repeat(2) { backwardFirst.step(1f / 120f) }
        backwardFirst.updateDrag(0.5f)
        runAndCollect(backwardFirst, 0.25f, "dragDownWhileBackwardInFlight")
        backwardFirst.onDragEnd(0f)
        runAndCollect(backwardFirst, 1.2f, "dragDownReleaseWhileBackwardInFlight")
    }

    @Test
    fun rapidSeamLandingsKeepDividerSeparatorClearOfEveryBead() {
        // P2-01 regression: bead 33 nails the seam, then bead 1 lands two
        // frames later while the 33 separator is still falling. The landing
        // re-indexes the lower stack; the falling separator must not jump into
        // the freshly landed bead or leave a sub-0.61D gap.
        val engine = TesbihPhysicsEngine()
        engine.configure(32, 0, 33)
        fun pull() {
            engine.updateDrag(0.6f)
            engine.onDragEnd(0f)
        }
        pull()
        repeat(2) { engine.step(1f / 60f) }
        pull()
        repeat(180) { frame ->
            val layout = sampleLayout(engine)
            assertLayoutInvariant(layout, "rapidSeam@$frame")
            val divider = layout.duraks.first { it.number == 33 && it.hasVisual }
            for (item in layout.items) {
                val distance = abs(item.yD - divider.yD)
                val required = item.halfD + dividerHalfHeightD
                assertTrue(
                    "rapid seam frame $frame: item ${item.number} too close to " +
                        "divider 33; distance=$distance required>=$required",
                    distance >= required - tol,
                )
            }
            engine.step(1f / 60f)
        }
        assertEquals("33 target wraps to bead 1", 1, engine.snapshot.counter)
        assertEquals(1, engine.snapshot.completedRounds)
        val seated = engine.snapshot.duraks.first { it.beadNumber == 33 }
        assertEquals(DurakPhase.SEATED, seated.phase)
        assertEquals(DurakStack.LOWER, seated.stack)
        assertTrue(engine.snapshot.inFlightBeads.isEmpty())
    }

    @Test
    fun tapAdvanceDuringHeldDragAtImameDoesNotCloneDragIntoImameGhost() {
        // P2-02 regression: held forward drag at 98->99 plus tap/volume advance
        // must not count pendingDown in dragBeadNumber and turn the drag ghost
        // into the 100 imame overlapping fixed bead 1.
        val engine = TesbihPhysicsEngine()
        engine.configure(98, 0, 99)
        engine.updateDrag(0.72f)
        assertTrue("drag should be active before tap", engine.snapshot.isDragging)
        engine.triggerTapAdvance()
        assertFalse("tap advance must cancel the held drag", engine.snapshot.isDragging)
        assertEquals(0f, engine.snapshot.dragProgress, 1e-4f)
        val inFlightAfterTap = engine.snapshot.inFlightBeads.size
        engine.onDragEnd(8.5f)
        assertEquals(
            "stale release after canceled drag must not spawn a second bead",
            inFlightAfterTap,
            engine.snapshot.inFlightBeads.size,
        )
        val initialLayout = sampleLayout(engine)
        assertLayoutInvariant(initialLayout, "imameDragTap@0")
        assertTrue(
            "canceled drag must not leave a moving imame ghost",
            initialLayout.items.none { it.number == 100 && it.moving },
        )
        runAndCollect(engine, 1.8f, "imameDragTap")
        assertEquals(99, engine.snapshot.counter)
        assertTrue(engine.snapshot.inFlightBeads.isEmpty())
    }

    @Test
    fun heldUndoDragDuringForwardAdvanceKeepsDividerClearance() {
        // Defense note #11 regression: target=33, counter=1, dragProgress=-0.72
        // held while tap/volume advance launches bead 2 must keep the dragged
        // undo bead clear of divider 33 (previously ~0.6007D < 0.61D).
        val engine = TesbihPhysicsEngine()
        engine.configure(1, 0, 33)
        engine.updateDrag(-0.72f)
        engine.triggerTapAdvance()
        assertFalse("tap advance must cancel the held undo drag", engine.snapshot.isDragging)
        assertEquals(0f, engine.snapshot.dragProgress, 1e-4f)
        engine.onDragEnd(-8.5f)
        // The finger is still down; its next move re-arms the undo drag while
        // bead 2 is flying forward through the same gap.
        engine.updateDrag(-0.72f)
        var frames = 0
        val dt = 1f / 60f
        while (frames < 40) {
            val layout = sampleLayout(engine)
            assertLayoutInvariant(layout, "note11@$frames")
            val divider = layout.duraks.first { it.number == 33 && it.hasVisual }
            for (item in layout.items.filter { it.moving }) {
                val distance = abs(item.yD - divider.yD)
                val required = item.halfD + dividerHalfHeightD
                assertTrue(
                    "note11 frame $frames: moving item ${item.number} too close " +
                        "to divider 33; distance=$distance required>=$required",
                    distance >= required - tol,
                )
            }
            engine.step(dt)
            frames++
        }
    }

    @Test
    fun landingHandsOffToSeatingSlideWithoutVisualJumpOrOverlap() {
        for ((target, startCounter, landingBead) in listOf(
            Triple(99, 10, 11),
            Triple(99, 32, 33),
            Triple(99, 33, 34),
            Triple(99, 98, 99),
            Triple(100, 99, 100),
            Triple(99, 99, 100),
        )) {
            val engine = TesbihPhysicsEngine()
            engine.configure(startCounter, 0, target)
            val d = 280f
            val gapCenterY = 1200f
            val dt = 1f / 120f
            engine.triggerTapAdvance()
            var previousLayout = sampleLayout(engine)
            var previousMovingY: Float? = previousLayout.items
                .firstOrNull { it.number == landingBead && it.moving }?.yD
            var maxStepJump = 0f
            var sawLanding = false
            var settledSlide = false
            var frames = 0
            while (frames < 240) {
                val layout = sampleLayout(engine)
                assertLayoutInvariant(layout, "handoff target=$target $startCounter->$landingBead@$frames")
                val landing = layout.items.firstOrNull { it.number == landingBead }
                val newMoving = previousMovingY
                if (!sawLanding && landing != null && !landing.moving) {
                    sawLanding = true
                    if (newMoving != null) {
                        val jump = abs(landing.yD - newMoving)
                        maxStepJump = max(maxStepJump, jump)
                        assertTrue(
                            "landing $landingBead must not jump into place " +
                                "(prevMoving=$newMoving landed=${landing.yD} jump=$jump)",
                            jump <= 0.20f,
                        )
                    }
                }
                if (sawLanding && landing != null && !landing.moving) {
                    // While sliding, the landed bead keeps moving smoothly and
                    // ends exactly at lower slot 0 (1.2D from the gap centre).
                    if (layout.slideOffsetD == 0f) {
                        settledSlide = true
                        assertEquals(
                            "landed bead $landingBead rest position",
                            TesbihPhysicsEngine.DURAK_SLOT_LOWER_Y_D,
                            landing.yD,
                            1e-3f,
                        )
                    }
                }
                previousMovingY = layout.items
                    .firstOrNull { it.number == landingBead && it.moving }?.yD
                engine.step(dt)
                frames++
            }
            assertTrue("landing must be observed for $target $startCounter->$landingBead", sawLanding)
            assertTrue("seating slide must settle for $target $startCounter->$landingBead", settledSlide)
            assertTrue("seating slide must not jump", maxStepJump <= 0.20f)
        }
    }

    // ------------------------------------------------------------------
    // Rope alignment
    // ------------------------------------------------------------------

    @Test
    fun ropeCurveMathMatchesDrawnCubicPathExactly() {
        val engine = TesbihPhysicsEngine()
        engine.configure(32, 0, 99)
        engine.updateHorizontalDrag(0.75f, 0.47f)
        engine.updateDrag(0.4f)
        repeat(40) { engine.step(1f / 60f) }
        val ropeSample = engine.snapshot.rope
        val xNodes = ropeSample.x.copyOf()
        val n = ropeSample.nodeCount
        val centerX = 540f
        val d = 280f
        val h = 2200f
        val screenNodes = FloatArray(n) { centerX + xNodes[it] * d }

        // Rebuild the exact cubic Bezier controls used by drawTwistedCord and
        // compare them against RopeCurveMath at dense samples inside each
        // segment (including the pinned endpoints).
        for (segment in 0 until n - 1) {
            val y1 = h * segment / (n - 1).toFloat()
            val y2 = h * (segment + 1) / (n - 1).toFloat()
            val p0 = screenNodes[(segment - 1).coerceAtLeast(0)]
            val p1 = screenNodes[segment]
            val p2 = screenNodes[segment + 1]
            val p3 = screenNodes[(segment + 2).coerceAtMost(n - 1)]
            val c1 = p1 + (p2 - p0) / 6f
            val c2 = p2 - (p3 - p1) / 6f
            for (step in 0..8) {
                val t = step / 8f
                val mt = 1f - t
                val bezierX = mt * mt * mt * p1 + 3f * mt * mt * t * c1 +
                    3f * mt * t * t * c2 + t * t * t * p2
                val y = y1 + (y2 - y1) * t
                val mathX = RopeCurveMath.screenXAtY(screenNodes, n, h, y)
                assertEquals(
                    "curve must match drawn cubic segment=$segment t=$t",
                    bezierX,
                    mathX,
                    1e-3f,
                )
                val mathSlope = RopeCurveMath.screenSlopeDxDyAtY(screenNodes, n, h, y)
                assertTrue("slope finite", mathSlope.isFinite())
            }
        }

        // Analytic slope must match a finite difference of the same curve
        // (evaluated in bead-diameter units to avoid float cancellation).
        val eps = 1e-4f
        for (step in 1..19) {
            val s = step / 20f
            val derivative = RopeCurveMath.dxDsAtY(xNodes, n, s)
            val finite = (
                RopeCurveMath.xAtY(xNodes, n, s + eps) -
                    RopeCurveMath.xAtY(xNodes, n, s - eps)
                ) / (2f * eps)
            assertEquals("slope derivative at s=$s", finite, derivative, 5e-3f)
        }

        // The node slope exposed by the engine matches the analytic curve slope
        // at every interior node.
        for (i in 1 until n - 1) {
            val s = i / (n - 1).toFloat()
            val analytic = RopeCurveMath.dxDsAtY(xNodes, n, s)
            assertEquals(
                "rope.slope[$i] must match curve tangent",
                analytic,
                ropeSample.slope[i],
                1e-3f,
            )
        }
    }

    @Test
    fun allBeadsImameAndDuraksDrawOnTheRopeCurveAtTheirOwnY() {
        val engine = TesbihPhysicsEngine()
        engine.setViewport(viewportHeightD, gapCenterFraction)
        engine.configure(32, 0, 99)
        engine.updateHorizontalDrag(0.70f, 0.47f)
        engine.updateDrag(0.45f)
        repeat(30) { engine.step(1f / 60f) }
        val frame = engine.prepareDrawFrame()
        val layout = buildLayout(frame, engine)
        val ropeXD = frame.rope.x.copyOf()
        val n = frame.rope.nodeCount
        val d = 280f
        val h = viewportHeightD * d
        val gapCenterY = h * gapCenterFraction
        val centerX = 540f
        val screenNodes = FloatArray(n) { centerX + ropeXD[it] * d }

        val allY = ArrayList<Pair<String, Float>>()
        for (item in layout.items) {
            allY.add((if (item.kind == KIND_IMAME) "imame" else "bead") + "#${item.number}" to item.yD)
        }
        for (durak in layout.duraks) {
            allY.add("durak#${durak.number}" to durak.yD)
        }
        assertTrue("layout must contain beads", layout.items.size >= 6)
        assertTrue("layout must contain a durak marker", layout.duraks.isNotEmpty())
        for ((label, yD) in allY) {
            val y = gapCenterY + yD * d
            val yFraction = y / h
            val expectedX = centerX + RopeCurveMath.xAtY(ropeXD, n, yFraction) * d
            val drawnX = RopeCurveMath.screenXAtY(screenNodes, n, h, y)
            assertEquals(
                "$label at yD=$yD must sit exactly on the rope curve",
                expectedX,
                drawnX,
                1e-3f,
            )
            // And the same curve X is what the xAtY node-unit helper returns.
            assertEquals(
                "$label xAtY affine equivalence",
                centerX + RopeCurveMath.xAtY(ropeXD, n, yFraction) * d,
                drawnX,
                1e-3f,
            )
        }
    }

    @Test
    fun threadHolePolesSitOnBeadSurfaceAlongRopeTangent() {
        val r = 140f
        for (slope in listOf(-0.8f, -0.25f, 0f, 0.18f, 0.75f)) {
            for (top in listOf(true, false)) {
                val dx = RopeCurveMath.tangentPoleDeltaX(slope, r, top)
                val dy = RopeCurveMath.tangentPoleDeltaY(slope, r, top)
                // Exactly radius away from the bead centre.
                assertEquals(
                    "pole must lie on the bead silhouette (slope=$slope top=$top)",
                    r,
                    kotlin.math.sqrt(dx * dx + dy * dy),
                    1e-3f,
                )
                // Parallel to the rope tangent (slope, 1) with the right sign.
                assertEquals(
                    "pole vector must follow the rope tangent (slope=$slope top=$top)",
                    slope,
                    dx / dy,
                    1e-4f,
                )
                if (top) {
                    assertTrue("top pole above centre", dy < 0f)
                } else {
                    assertTrue("bottom pole below centre", dy > 0f)
                }
            }
        }
    }

    @Test
    fun verticalBendHeightFollowsMovingBeadAndTensionIsNatural() {
        assertTrue(
            "VERTICAL_BEND_D must stay inside the taut 0.05..0.09D band",
            RopeStringBendConfig.verticalBendD in 0.05f..0.09f,
        )
        val engine = TesbihPhysicsEngine()
        val dt = 1f / 60f
        val beadYFractions = ArrayList<Float>()
        val ropePeakFractions = ArrayList<Float>()
        val maxBendDeviations = ArrayList<Float>()
        for (raw in listOf(0.15f, 0.35f, 0.55f, 0.75f, 1.0f)) {
            engine.configure(10, 0, 99)
            engine.updateDrag(raw)
            var elapsed = 0f
            while (elapsed < 1.0f) {
                engine.updateDrag(raw)
                engine.step(dt)
                elapsed += dt
            }
            val layout = sampleLayout(engine)
            val moving = layout.items.single { it.moving }
            val beadYFraction = gapCenterFraction + moving.yD / viewportHeightD
            val ropeSample = engine.snapshot.rope
            var peakNode = 1
            var peakDeviation = 0f
            for (i in 1 until ropeSample.nodeCount - 1) {
                val deviation = abs(ropeSample.x[i] - ropeSample.restX[i])
                if (deviation > peakDeviation) {
                    peakDeviation = deviation
                    peakNode = i
                }
            }
            val peakYFraction = peakNode / (ropeSample.nodeCount - 1).toFloat()
            beadYFractions.add(beadYFraction)
            ropePeakFractions.add(peakYFraction)
            maxBendDeviations.add(peakDeviation)
            val expectedTarget = TesbihPhysicsEngine.dragToGapProgress(raw) *
                RopeStringBendConfig.verticalBendD
            assertTrue(
                "rope bend must be visibly away from rest at raw=$raw " +
                    "(peak=$peakDeviation target=$expectedTarget)",
                peakDeviation > expectedTarget * 0.5f && peakDeviation > 0.005f,
            )
            assertTrue(
                "rope bend must stay taut, not a huge kink (peak=$peakDeviation)",
                peakDeviation < 0.12f,
            )
            assertEquals(
                "rope bend height must track the moving bead's screen y at raw=$raw " +
                    "(beadY=$beadYFraction peakY=$peakYFraction)",
                beadYFraction,
                peakYFraction,
                0.10f,
            )
        }
        // Lowering the bead must carry the local bow downward with it.
        assertTrue(
            "bend height must move down with the moving bead: $ropePeakFractions",
            ropePeakFractions.last() > ropePeakFractions.first() + 0.05f,
        )
        assertTrue(
            "bead y must move down with drag progress: $beadYFractions",
            beadYFractions.last() > beadYFractions.first() + 0.10f,
        )
    }

    companion object {
        private const val KIND_BEAD = 0
        private const val KIND_IMAME = 1
    }
}

/** Small indirection so the test names the production constant clearly. */
private object RopeStringBendConfig {
    val verticalBendD: Float = com.lyldz.tesbik.physics.RopeString.VERTICAL_BEND_D
}
