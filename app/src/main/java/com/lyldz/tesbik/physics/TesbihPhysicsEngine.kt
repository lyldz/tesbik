package com.lyldz.tesbik.physics

import com.lyldz.tesbik.domain.TesbihRoundModel
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class PhysicsEventKind { COUNT_CHANGED, SNAPPED_BACK, DURAK_LANDED }

data class PhysicsEvent(
    val kind: PhysicsEventKind,
    val delta: Int, // +1, -1 or 0
    val isMilestone: Boolean, // 33, 66, 99 durak gecisi
    val isRoundComplete: Boolean, // target tamamlandi (sifirlanip yeni tura gecildi)
    val impactSpeedNormalized: Float, // 0f..1f
    val newCounter: Int,
    val newCompletedRounds: Int,
    // True when a forward launch (the 99/100 mode imame) was rejected out of
    // sequence with SNAPPED_BACK; the ViewModel must drop its material tag.
    val isEliminatedForwardLaunch: Boolean = false
)

data class InFlightBead(
    val id: Long,
    val direction: Int, // +1 asagi, -1 yukari
    val progress: Float, // startProgress -> 1f (yonu `direction` verir)
    val velocity: Float, // gap/sn
    val beadNumber: Int, // gorsel damar/ton deterministik indeksi
    val hasDurakAfter: Boolean, // 33/66/99 durak halkasini bu tane tasir mi?
    val startProgress: Float = 0f // tane ucusa basladigi ilerleme (0f..0.98f)
)

data class PhysicsSnapshot(
    val counter: Int,
    val completedRounds: Int,
    val dragProgress: Float, // -1f..1f (asagi +, yukari -)
    val isDragging: Boolean,
    val activeDirection: Int, // +1 asagi, -1 yukari, 0 yok
    val inFlightBeads: List<InFlightBead>,
    val upperRecoilDp: Float, // ust grup dikey sekme (dp, negatif yukari)
    val lowerRecoilDp: Float, // alt grup dikey sekme (dp, pozitif asagi)
    val target: Int?,
    val dividerSnap: Float = 0f, // 33/66/99/100 durak oturma geri yayini (0..1)
    // Uniform post-collision seating slide in bead-diameter units (starts at
    // +/-1.0D on a landing and eases to zero). Shared by both stacks, moving
    // beads and separator seats so nothing ever jumps or overlaps.
    val slideOffsetD: Float = 0f,
    val duraks: List<DurakState> = emptyList(), // bagimsiz ayrac/durak fizigi konumlari
    // Reusable sampled rope centre curve (lateral position + slope). The
    // arrays are refreshed on every snapshot read and must be consumed before
    // the next read; drawing copies them into its own cache once per frame.
    val rope: RopeCurveSample = RopeCurveSample(0)
)

enum class DurakPhase {
    SEATED, // yiginda oturuyor (ust veya alt)
    WAITING_UPPER, // ilgili boncuk ucarken ust yiginin altinda bekliyor
    FALLING, // alt yigina dogru serbest dusuyor
    BOUNCING, // alt yigina carpti, sonumlu sekme
    LIFTING // geri alma sirasinda boncugun ittigi yonde yukari cekiliyor
}

enum class DurakStack { UPPER, LOWER, FREE }

/**
 * Independent physics state of one separator (durak) marker. Its vertical
 * position is expressed relative to the gap centre in bead-diameter units so
 * the canvas can draw it directly from the snapshot without attaching it to
 * any bead's screen position.
 */
data class DurakState(
    val beadNumber: Int, // seam after this bead (33/66/99)
    val phase: DurakPhase,
    val stack: DurakStack,
    val recoilSlot: Int,
    val yFromGapCenterD: Float,
    val fallProgress: Float, // 0 waiting/release .. 1 seated
    val velocityD: Float, // + asagi (alt yigina dogru)
    val bounceCount: Int,
    val landed: Boolean,
    val hasVisual: Boolean // 33/66 diskleri; 100 modunda 99 imame gecisi icin sanal
)

/**
 * Pure Kotlin physics for the tesbih string, beads, snap-back spring and
 * collision recoil waves. No Android or platform imports are allowed here.
 *
 * Coordinates:
 *  - dragProgress: -1f..1f, positive means pulling downward (+1 bead),
 *    negative means pushing upward (-1 bead).
 *  - In-flight beads travel from `startProgress` to 1f, with `direction` giving
 *    the sign of the movement. `velocity` is a positive speed in gap/second.
 *  - Flying beads accelerate along the gap instead of sliding at a constant
 *    speed, so the impact speed is the accelerated speed at collision time.
 *  - One physical gesture/pull spawns at most one bead. There is no flick
 *    momentum and no automatic follow-up bead: once the single released bead
 *    lands, the strand stays at rest until the next gesture.
 */
class TesbihPhysicsEngine {

    companion object {
        const val SNAP_THRESHOLD = 0.35f
        const val GAP_TO_DIAMETER_RATIO = 1.40f
        const val MIN_FLING_VELOCITY = 2.2f
        const val MAX_DT_SEC = 0.032f
        const val DURAK_INTERVAL = 33
        const val MIN_RECOIL_DP = 1.8f
        const val MAX_RECOIL_DP = 5.5f
        // Heavier, less flighty fall: lower launch speeds and acceleration make
        // the bead read as a weight sliding along the taut strand instead of
        // snapping across the gap.
        const val ACCEL_GAP_PER_SEC2 = 13.5f

        // Independent durak (separator) fall physics in bead-diameter units.
        const val DURAK_GRAVITY_D_PER_SEC2 = 20.0f
        const val DURAK_RESTITUTION = 0.24f
        const val DURAK_LANDED_MIN_BOUNCE_SPEED_D = 0.75f
        const val DURAK_LANDED_MAX_BOUNCES = 2
        const val DURAK_IMPACT_SPEED_NORM_D = 8.0f
        // Extra spacing opened between the beads on each side of a divider seam.
        // The canvas divider disk is 0.22 D tall (RY = 0.11 D) and is seated at
        // the seam centre (DURAK_BEAD_HALF_D + DURAK_SEAM_EXTRA_D * 0.5f), so
        // this leaves an equal 0.09 D gap to the bead above and the bead below.
        // Keep these two values in sync with DIVIDER_RX_RATIO / DIVIDER_RY_RATIO.
        const val DURAK_SEAM_EXTRA_D = 0.40f
        const val DURAK_CLEARANCE_D = 0.20f
        const val DURAK_MIN_DROP_HEIGHT_D = 0.08f
        const val DURAK_GAP_HALF_D = GAP_TO_DIAMETER_RATIO * 0.5f
        const val DURAK_SLOT_UPPER_Y_D = -(DURAK_GAP_HALF_D + 0.5f) // -1.20d
        const val DURAK_SLOT_LOWER_Y_D = DURAK_GAP_HALF_D + 0.5f // +1.20d
        const val DURAK_BEAD_HALF_D = 0.5f
        const val DURAK_IMAME_HALF_D = 0.86f
        private val DURAK_MARKER_NUMBERS = intArrayOf(
            TesbihRoundModel.DIVIDER_AFTER_FIRST,
            TesbihRoundModel.DIVIDER_AFTER_SECOND,
            TesbihRoundModel.IMAME_POSITION - 1
        )

        private const val MAX_DRAG = 1f
        private const val ZERO_STATE_UPWARD_RESISTANCE = -0.18f
        private const val FIXED_SUBSTEP_SEC = 0.004f
        private const val MAX_SUBSTEPS = 8
        private const val BASE_SPAWN_VELOCITY = 4.2f
        private const val TAP_SPAWN_VELOCITY = 5.8f
        private const val MIN_SPAWN_VELOCITY = MIN_FLING_VELOCITY
        private const val MAX_SPAWN_VELOCITY = 24.0f
        private const val MAX_FLIGHT_VELOCITY = 36.0f
        private const val MAX_IMPACT_VELOCITY = 20.0f
        private const val BEAD_DIAMETER_PROGRESS = 1f / GAP_TO_DIAMETER_RATIO

        /**
         * Raw drag fraction (finger travel / one full 2.4D bead step) at which
         * the moving bead crosses the free gap and touches the opposite stack.
         * The moving bead travels only the open gap (1.4D) before contact; the
         * remaining 1.0D of the finger step is the seating slide of the stacks
         * after the collision. Beyond this fraction the dragged bead is hard
         * clamped at the contact point, so it can never dive into its neighbour.
         */
        const val CONTACT_FRACTION = GAP_TO_DIAMETER_RATIO / (1f + GAP_TO_DIAMETER_RATIO)
        private const val MAX_START_PROGRESS = 1f

        private const val SNAP_SPRING_K = 260f
        private const val SNAP_SPRING_C = 32f
        private const val RECOIL_SPRING_K = 1200f
        private const val RECOIL_SPRING_C = 42f
        private const val DIVIDER_SNAP_SPRING_K = 160f
        private const val DIVIDER_SNAP_SPRING_C = 28f
        // Critically damped spring for the 1.0D post-collision seating slide.
        // Tuned from 1400 to 1000 (omega ~= 31.6 rad/s) so the landing settles
        // with a weightier, slightly slower seat while still completing in
        // ~0.3 s without overshoot or bounce.
        private const val SEAT_SLIDE_SPRING_K = 1000f
        private val SEAT_SLIDE_SPRING_C = 2f * sqrt(SEAT_SLIDE_SPRING_K)
        private const val SETTLE_EPSILON = 0.0005f
        private const val DRAG_EPSILON = 0.001f

        // Rope / bee-line response tuning (bead-diameter units).
        const val DEFAULT_VIEWPORT_HEIGHT_D = 8.5f
        const val DEFAULT_GAP_CENTER_FRACTION = 0.47f
        const val MAX_BEND_DRIVE_D = 0.09f
        const val LOCAL_RECOIL_MIN_IMPULSE_D_PER_SEC = 0.05f
        const val LOCAL_RECOIL_MAX_IMPULSE_D_PER_SEC = 0.10f
        const val MAX_RELEASE_VELOCITY_D_PER_SEC = 8f

        /**
         * Converts a raw signed drag fraction (-1..1, where 1 is a full 2.4D
         * bead step) into the unsigned 0..1 fraction of the free 1.4D gap the
         * bead has crossed. Values beyond contact clamp at 1, which is the
         * hard collision boundary that keeps the dragged bead from entering
         * the neighbouring stack.
         */
        fun dragToGapProgress(dragFraction: Float): Float {
            if (!dragFraction.isFinite()) return 0f
            return (abs(dragFraction) / CONTACT_FRACTION).coerceIn(0f, 1f)
        }
    }

    private var counter: Int = 0
    private var completedRounds: Int = 0
    private var target: Int? = null

    private var dragProgress: Float = 0f
    private var isDragging: Boolean = false
    // Set when tap/volume-key advance cancels an active drag; suppresses a
    // stale release velocity from the old finger-down gesture until the next
    // updateDrag or configure/reset.
    private var dragCanceledByAdvance: Boolean = false
    private var activeDirection: Int = 0

    // Spring that pulls an under-threshold release back to 0.
    private var springActive: Boolean = false
    private var snapVelocity: Float = 0f

    // Damped recoil waves for the upper (negative dp = up) and lower stacks.
    private var upperRecoilDp: Float = 0f
    private var upperRecoilVelocity: Float = 0f
    private var lowerRecoilDp: Float = 0f
    private var lowerRecoilVelocity: Float = 0f

    // Weighted settle pulse after a 33/66/99/100 divider stop.
    private var dividerSnap: Float = 0f
    private var dividerSnapVelocity: Float = 0f

    // Uniform post-collision seating slide (bead-diameter units, positive =
    // down). A forward landing adds -1.0D (stacks start one diameter higher
    // and slide down into place); an upward landing adds +1.0D. The spring
    // eases it back to zero, so every item keeps its exact relative spacing.
    private var landingSlideD: Float = 0f
    private var landingSlideVelocityD: Float = 0f

    private var nextBeadId: Long = 1L
    private val inFlight = ArrayList<FlyingBead>()
    private val pendingEvents = ArrayList<PhysicsEvent>()
    private val durakDrops = LinkedHashMap<Int, DurakDrop>()

    /** Pure 1D flexible rope model owned by the engine. */
    val rope: RopeString = RopeString()
    /** Per-bead axial rotation simulation owned by the engine. */
    val beadRotation: BeadRotationState = BeadRotationState()
    private val ropeSample = RopeCurveSample(rope.nodeCount)
    private var viewportHeightD: Float = DEFAULT_VIEWPORT_HEIGHT_D
    private var gapCenterFraction: Float = DEFAULT_GAP_CENTER_FRACTION

    // Reusable allocation-free buffers for the canvas draw pass.
    private val drawFrame = PhysicsDrawFrame(rope.nodeCount, DURAK_MARKER_NUMBERS.size)
    private val snapshotDurakBuffer = DrawDurakBuffer(DURAK_MARKER_NUMBERS.size)
    private val probes = ProbeBuffer()

    private class FlyingBead(
        val id: Long,
        val direction: Int,
        var progress: Float,
        var speed: Float,
        val beadNumber: Int,
        val hasDurakAfter: Boolean,
        val startProgress: Float
    )

    private class DurakDrop(
        val beadNumber: Int,
        var heightD: Float, // height above the current lower-stack seat
        var velocityUpD: Float, // + up, - down
        val initialHeightD: Float,
        var bounceCount: Int,
        var landed: Boolean,
        var settled: Boolean,
        var seatYD: Float = 0f, // last seat used to anchor heightD
        var seatSlot: Int = -1,
        var seatStack: DurakStack = DurakStack.LOWER
    )

    /**
     * Reusable probe storage (moving beads + active drag as seam probes).
     * Arrays only grow if the queue outgrows the initial capacity.
     */
    private class ProbeBuffer(capacity: Int = 16) {
        var count: Int = 0
        var number = IntArray(capacity)
        var direction = IntArray(capacity)
        var progress = FloatArray(capacity)

        fun clear() {
            count = 0
        }

        fun add(beadNumber: Int, dir: Int, p: Float) {
            if (count >= number.size) {
                var newCapacity = number.size
                while (newCapacity <= count) newCapacity *= 2
                number = number.copyOf(newCapacity)
                direction = direction.copyOf(newCapacity)
                progress = progress.copyOf(newCapacity)
            }
            val i = count
            number[i] = beadNumber
            direction[i] = dir
            progress[i] = p
            count = i + 1
        }
    }

    fun configure(counter: Int, completedRounds: Int, target: Int?) {
        this.counter = counter.coerceAtLeast(0)
        this.completedRounds = completedRounds.coerceAtLeast(0)
        this.target = target
        clearMotion()
    }

    fun setCounter(counter: Int, completedRounds: Int) {
        this.counter = counter.coerceAtLeast(0)
        this.completedRounds = completedRounds.coerceAtLeast(0)
        clearMotion()
    }

    fun setTarget(target: Int?) {
        if (this.target != target) {
            durakDrops.clear()
        }
        this.target = target
    }

    /**
     * Updates the screen mapping used to place rope forces at bead-height
     * positions. [heightInBeadDiameters] is the canvas height divided by the
     * bead diameter and [gapCenterFraction] is the gap centre as a fraction of
     * the canvas height (0 = top, 1 = bottom). Pure Kotlin; safe to call on
     * every size change.
     */
    fun setViewport(heightInBeadDiameters: Float, gapCenterFraction: Float) {
        if (heightInBeadDiameters.isFinite() && heightInBeadDiameters > 0.5f) {
            this.viewportHeightD = heightInBeadDiameters.coerceIn(1f, 64f)
        }
        if (gapCenterFraction.isFinite()) {
            this.gapCenterFraction = gapCenterFraction.coerceIn(0.05f, 0.95f)
        }
    }

    /**
     * Feeds a horizontal finger drag to the rope. [displacementD] is the
     * horizontal displacement from touch-down in bead-diameter units and
     * [touchYFraction] is the touched height (0 = top, 1 = bottom). The force
     * is weighed over the 3 rope nodes nearest to the touched height.
     *
     * Horizontal input is intentionally isolated from counting: it never
     * touches [dragProgress], the counter, rounds, events, target or separators.
     */
    fun updateHorizontalDrag(displacementD: Float, touchYFraction: Float) {
        if (!displacementD.isFinite() || !touchYFraction.isFinite()) return
        rope.applyHorizontalDrag(displacementD, touchYFraction)
    }

    /**
     * Releases the horizontal grab and transfers the finger's horizontal
     * release velocity (bead-diameter units per second) as local momentum.
     * Still never generates counting/durak events.
     */
    fun onHorizontalDragEnd(velocityDPerSec: Float, touchYFraction: Float) {
        rope.endHorizontalDrag()
        if (!velocityDPerSec.isFinite() || !touchYFraction.isFinite()) return
        if (abs(velocityDPerSec) <= 0.01f) return
        rope.addLateralImpulse(
            yFraction = touchYFraction,
            impulseDPerSec = velocityDPerSec.coerceIn(
                -MAX_RELEASE_VELOCITY_D_PER_SEC,
                MAX_RELEASE_VELOCITY_D_PER_SEC,
            ),
        )
    }

    /** Cancels an active horizontal drag without transferring momentum. */
    fun cancelHorizontalDrag() {
        rope.cancelHorizontalDrag()
    }

    /**
     * Tracks a drag gesture 1:1. When there is nothing above the thumb
     * (counter == 0 and completedRounds == 0), an upward push only stretches
     * against resistance up to -0.18f and never counts.
     */
    fun updateDrag(progressFraction: Float) {
        if (!progressFraction.isFinite()) return
        if (!isDragging) {
            // A fresh drag cancels any in-progress snap-back.
            dragCanceledByAdvance = false
            springActive = false
            snapVelocity = 0f
            dragProgress = 0f
        }
        val raw = progressFraction.coerceIn(-MAX_DRAG, MAX_DRAG)
        dragProgress = if (raw < 0f && isAtZeroBoundary()) {
            max(raw, ZERO_STATE_UPWARD_RESISTANCE)
        } else {
            raw
        }
        isDragging = true
        activeDirection = when {
            dragProgress > SETTLE_EPSILON -> 1
            dragProgress < -SETTLE_EPSILON -> -1
            else -> 0
        }
        enforceDragAgainstOpposingFlight()
    }

    /**
     * Ends the active drag. If the pull passed the snap threshold or the
     * release velocity is a fling in the pull direction, a bead is queued and
     * the drag state is released immediately so consecutive pulls never lock.
     * Otherwise a spring returns the residual drag to zero and a SNAPPED_BACK
     * event is delivered by the next [step] call.
     */
    fun onDragEnd(velocityGapPerSec: Float) {
        val velocity = if (velocityGapPerSec.isFinite()) velocityGapPerSec else 0f
        if (dragCanceledByAdvance) {
            dragCanceledByAdvance = false
            isDragging = false
            dragProgress = 0f
            springActive = false
            snapVelocity = 0f
            return
        }
        if (!isDragging && abs(dragProgress) <= SETTLE_EPSILON && abs(velocity) <= SETTLE_EPSILON) {
            dragProgress = 0f
            springActive = false
            snapVelocity = 0f
            return
        }

        val progress = dragProgress
        val absProgress = abs(progress)
        val progressDir = when {
            progress > SETTLE_EPSILON -> 1
            progress < -SETTLE_EPSILON -> -1
            else -> 0
        }
        val velocityDir = when {
            velocity > SETTLE_EPSILON -> 1
            velocity < -SETTLE_EPSILON -> -1
            else -> 0
        }
        val pullDir = if (progressDir != 0) progressDir else velocityDir

        val upwardBlocked = pullDir < 0 && isAtZeroBoundary()
        val thresholdReached = absProgress >= SNAP_THRESHOLD
        val flingInPullDirection =
            pullDir != 0 && velocityDir == pullDir && abs(velocity) >= MIN_FLING_VELOCITY
        val shouldSpawn = !upwardBlocked && pullDir != 0 && (thresholdReached || flingInPullDirection)

        // Release the active drag immediately so the next gesture can start.
        isDragging = false
        activeDirection = 0
        springActive = false
        snapVelocity = 0f

        if (shouldSpawn) {
            val speed = if (velocityDir == pullDir) {
                max(abs(velocity), BASE_SPAWN_VELOCITY)
            } else {
                BASE_SPAWN_VELOCITY
            }
            val startProgress = dragToGapProgress(absProgress)
                .coerceIn(0f, MAX_START_PROGRESS)
            val clampedSpeed = speed.coerceIn(MIN_SPAWN_VELOCITY, MAX_SPAWN_VELOCITY)
            spawnBead(
                direction = pullDir,
                speed = clampedSpeed,
                startProgress = startProgress
            )
            dragProgress = 0f
        } else {
            dragProgress = progress
            if (absProgress > SETTLE_EPSILON) {
                springActive = true
                snapVelocity = velocity.coerceIn(-8f, 8f) * 0.25f
            } else {
                dragProgress = 0f
                snapVelocity = 0f
            }
            if (absProgress > SETTLE_EPSILON || abs(velocity) > SETTLE_EPSILON) {
                pendingEvents.add(
                    PhysicsEvent(
                        kind = PhysicsEventKind.SNAPPED_BACK,
                        delta = 0,
                        isMilestone = false,
                        isRoundComplete = false,
                        impactSpeedNormalized = 0f,
                        newCounter = counter,
                        newCompletedRounds = completedRounds
                    )
                )
            }
        }
    }

    /** Queues one +1 bead immediately (tap-to-advance). */
    fun triggerTapAdvance() {
        // An active finger drag owns the next bead in its direction. A volume
        // key / tap advance while the finger is still down must not clone or
        // re-index that ghost bead (which could turn a dragged bead into the
        // next imame). Cancel the drag cleanly: a forward drag hands its
        // current gap progress to the launched bead, an opposing undo drag is
        // discarded in favour of the requested forward advance.
        val startProgress = if (isDragging) {
            val dir = dragDirection()
            val gapProgress = dragToGapProgress(dragProgress)
            isDragging = false
            dragCanceledByAdvance = true
            activeDirection = 0
            springActive = false
            snapVelocity = 0f
            dragProgress = 0f
            if (dir > 0) gapProgress else 0f
        } else {
            0f
        }
        spawnBead(direction = 1, speed = TAP_SPAWN_VELOCITY, startProgress = startProgress)
    }

    /**
     * Advances the simulation by [dtSec] (clamped to [0, MAX_DT_SEC]) using
     * small fixed sub-steps of semi-implicit Euler integration and returns all
     * events generated since the previous step.
     */
    fun step(dtSec: Float): List<PhysicsEvent> {
        val events = ArrayList<PhysicsEvent>(pendingEvents.size + 2)
        if (pendingEvents.isNotEmpty()) {
            events.addAll(pendingEvents)
            pendingEvents.clear()
        }
        val dt = if (dtSec.isFinite()) dtSec.coerceIn(0f, MAX_DT_SEC) else 0f
        if (dt <= 0f) return events

        val substeps = ceil(dt / FIXED_SUBSTEP_SEC).toInt().coerceIn(1, MAX_SUBSTEPS)
        val subDt = dt / substeps
        var i = 0
        while (i < substeps) {
            stepSub(subDt, events)
            i++
        }
        updateRopeDrive()
        rope.stepFrame(dt)
        beadRotation.step(dt)
        return events
    }

    /**
     * Durak separators live on the 33/66 seams in 33/99 modes. Both the 99
     * mode (non-counted imame) and the 100 mode (counted imame) also carry the
     * 99 seam for the big imame; in those modes the 99 separator has no disk
     * visual but still drives the snap/durak landing physics.
     */
    fun shouldShowDurakAfter(beadNumber: Int): Boolean {
        val currentTarget = target?.takeIf { it > 0 } ?: return false
        if (beadNumber <= 0) return false
        if (TesbihRoundModel.shouldShowDividerAfter(currentTarget, beadNumber)) return true
        return TesbihRoundModel.hasImameSlot(currentTarget) &&
            beadNumber <= currentTarget &&
            beadNumber == TesbihRoundModel.IMAME_POSITION - 1
    }

    /** Divider disks (pul / nisane) belong after bead 33 and bead 66 only. */
    fun shouldShowDividerAfter(beadNumber: Int): Boolean =
        TesbihRoundModel.shouldShowDividerAfter(target, beadNumber)

    /** True for the big imame position (100) in the 99 and 100 modes. */
    fun isImameBead(beadNumber: Int): Boolean =
        TesbihRoundModel.isImamePosition(target, beadNumber)

    val snapshot: PhysicsSnapshot
        get() {
            rope.fillSample(ropeSample, rope.interpolationAlpha)
            return PhysicsSnapshot(
                counter = counter,
                completedRounds = completedRounds,
                dragProgress = dragProgress,
                isDragging = isDragging,
                activeDirection = activeDirection,
                inFlightBeads = inFlight.map { bead ->
                    InFlightBead(
                        id = bead.id,
                        direction = bead.direction,
                        progress = bead.progress.coerceIn(0f, 1f),
                        velocity = bead.speed,
                        beadNumber = bead.beadNumber,
                        hasDurakAfter = bead.hasDurakAfter,
                        startProgress = bead.startProgress
                    )
                },
                upperRecoilDp = upperRecoilDp,
                lowerRecoilDp = lowerRecoilDp,
                target = target,
                dividerSnap = dividerSnap.coerceIn(0f, 1f),
                slideOffsetD = landingSlideD,
                duraks = buildDurakStates(),
                rope = ropeSample,
            )
        }

    /**
     * Refreshes and returns the reusable allocation-free draw view for the
     * canvas. Calling this never allocates frame lists/arrays (buffers only
     * grow if the in-flight queue exceeds their capacity) and leaves the
     * immutable [snapshot] API untouched for tests and ViewModel logic.
     */
    fun prepareDrawFrame(): PhysicsDrawFrame {
        val frame = drawFrame
        frame.counter = counter
        frame.dragProgress = dragProgress
        frame.target = target
        frame.dividerSnap = dividerSnap.coerceIn(0f, 1f)
        frame.slideOffsetD = landingSlideD
        rope.fillSample(frame.rope, rope.interpolationAlpha)
        val n = inFlight.size
        frame.ensureInFlightCapacity(n)
        frame.inFlightCount = n
        for (i in 0 until n) {
            val bead = inFlight[i]
            frame.inFlightDirection[i] = bead.direction
            frame.inFlightProgress[i] = bead.progress.coerceIn(0f, 1f)
            frame.inFlightBeadNumber[i] = bead.beadNumber
        }
        writeDurakStates(frame.duraks)
        return frame
    }

    private fun clearMotion() {
        inFlight.clear()
        pendingEvents.clear()
        durakDrops.clear()
        dragProgress = 0f
        isDragging = false
        dragCanceledByAdvance = false
        activeDirection = 0
        springActive = false
        snapVelocity = 0f
        upperRecoilDp = 0f
        upperRecoilVelocity = 0f
        lowerRecoilDp = 0f
        lowerRecoilVelocity = 0f
        dividerSnap = 0f
        dividerSnapVelocity = 0f
        landingSlideD = 0f
        landingSlideVelocityD = 0f
        rope.reset()
        beadRotation.cancelDragSpin()
    }

    /**
     * Maps an engine Y (bead-diameter units relative to the gap centre) to the
     * normalised screen height fraction used by [RopeString].
     */
    private fun ropeYFractionForEngineYD(yD: Float): Float =
        (gapCenterFraction + yD / viewportHeightD).coerceIn(0f, 1f)

    /**
     * Feeds the rope's local lateral bend from the active vertical gesture
     * and/or the primary in-flight bead. The bend tracks the moving bead's
     * height so the descending bead pulls the local curve along with it.
     */
    private fun updateRopeDrive() {
        // Pick the lead moving bead (finger-held or in-flight, whichever has
        // crossed more of the free gap) and place the local rope bow exactly at
        // that bead's current height and lateral tension.
        var leadDirection = 0
        var leadProgress = 0f
        var leadIsDrag = false
        val dragDir = if (isDragging && abs(dragProgress) > DRAG_EPSILON) {
            if (dragProgress > 0f) 1 else -1
        } else {
            0
        }
        if (dragDir != 0) {
            val dragGap = dragToGapProgress(dragProgress)
            if (dragGap > DRAG_EPSILON) {
                leadDirection = dragDir
                leadProgress = dragGap
                leadIsDrag = true
            }
        }
        var primary: FlyingBead? = null
        for (bead in inFlight) {
            if (primary == null || bead.progress > primary.progress) primary = bead
        }
        val primaryBead = primary
        if (primaryBead != null) {
            val progress = primaryBead.progress.coerceIn(0f, 1f)
            if (!leadIsDrag || progress >= leadProgress) {
                leadDirection = if (primaryBead.direction >= 0) 1 else -1
                leadProgress = progress
                leadIsDrag = false
            }
        }
        if (leadDirection == 0 || leadProgress <= DRAG_EPSILON) {
            rope.clearVerticalBend()
            return
        }

        fillProbes(probes)
        val yD = if (leadIsDrag) {
            val number = dragBeadNumber(leadDirection)
            movingBeadEngineYD(leadDirection, number, leadProgress, probes)
        } else {
            val bead = primaryBead
            if (bead != null) {
                movingBeadEngineYD(bead.direction, bead.beadNumber, leadProgress, probes)
            } else {
                null
            }
        }
        if (yD == null || !yD.isFinite()) {
            rope.clearVerticalBend()
            return
        }
        val targetD = leadDirection * leadProgress * RopeString.VERTICAL_BEND_D
        rope.applyVerticalBend(
            targetDeviationD = targetD.coerceIn(-MAX_BEND_DRIVE_D, MAX_BEND_DRIVE_D),
            yFraction = ropeYFractionForEngineYD(yD),
        )
    }

    /**
     * Current engine-space Y (bead-diameter units from the gap centre) of a
     * moving bead. Mirrors the canvas trajectory exactly: it starts at its
     * stack slot (including seam extras and the shared seating slide) and
     * travels only the free open gap (1.4D) until contact.
     */
    private fun movingBeadEngineYD(
        direction: Int,
        beadNumber: Int,
        gapProgress: Float,
        probes: ProbeBuffer,
    ): Float? {
        val cycle = TesbihRoundModel.strandCycleForTarget(currentTarget())
        val p = gapProgress.coerceIn(0f, 1f)
        return if (direction >= 0) {
            val slot = if (cycle != null) {
                Math.floorMod(beadNumber - 1 - counter, cycle)
            } else {
                beadNumber - 1 - counter
            }
            if (slot < 0) {
                null
            } else {
                computeUpperSlotYD(slot, probes) + p * GAP_TO_DIAMETER_RATIO
            }
        } else {
            val slot = if (cycle != null) {
                Math.floorMod(counter - beadNumber, cycle)
            } else {
                counter - beadNumber
            }
            if (slot < 0) {
                null
            } else {
                computeLowerSlotYD(slot, probes) - p * GAP_TO_DIAMETER_RATIO
            }
        }
    }

    private fun dragDirection(): Int = when {
        dragProgress > DRAG_EPSILON -> 1
        dragProgress < -DRAG_EPSILON -> -1
        else -> 0
    }

    private fun dragBeadNumber(direction: Int): Int {
        val cycle = TesbihRoundModel.strandCycleForTarget(currentTarget())
        return if (direction > 0) {
            val pendingDown = inFlight.count { it.direction > 0 }
            if (cycle != null) {
                Math.floorMod(counter + pendingDown, cycle) + 1
            } else {
                counter + pendingDown + 1
            }
        } else {
            val pendingUp = inFlight.count { it.direction < 0 }
            if (counter > 0) {
                (counter - pendingUp).coerceAtLeast(1)
            } else if (cycle != null) {
                (cycle - pendingUp).coerceAtLeast(0)
            } else {
                0
            }
        }
    }

    private fun isAtZeroBoundary(): Boolean = counter <= 0 && completedRounds <= 0

    private fun spawnBead(
        direction: Int,
        speed: Float,
        startProgress: Float
    ) {
        val beadNumber = computeBeadNumber(direction)
        val start = startProgress.coerceIn(0f, MAX_START_PROGRESS)
        inFlight.add(
            FlyingBead(
                id = nextBeadId++,
                direction = direction,
                progress = start,
                speed = speed.coerceIn(MIN_SPAWN_VELOCITY, MAX_SPAWN_VELOCITY),
                beadNumber = beadNumber,
                hasDurakAfter = shouldShowDurakAfter(beadNumber),
                startProgress = start
            )
        )
    }

    private fun computeBeadNumber(direction: Int): Int {
        val currentTarget = target
        val cycle = TesbihRoundModel.strandCycleForTarget(currentTarget)
        return if (direction >= 0) {
            val pendingDown = inFlight.count { it.direction > 0 }
            if (cycle != null) {
                Math.floorMod(counter + pendingDown, cycle) + 1
            } else {
                counter + pendingDown + 1
            }
        } else {
            val pendingUp = inFlight.count { it.direction < 0 }
            if (counter > 0) {
                (counter - pendingUp).coerceAtLeast(1)
            } else if (cycle != null) {
                (cycle - pendingUp).coerceAtLeast(0)
            } else {
                0
            }
        }
    }

    private fun stepSub(subDt: Float, events: MutableList<PhysicsEvent>) {
        // 1) Snap-back spring for an under-threshold release.
        if (!isDragging && springActive) {
            snapVelocity += (-SNAP_SPRING_K * dragProgress - SNAP_SPRING_C * snapVelocity) * subDt
            dragProgress += snapVelocity * subDt
            if (abs(dragProgress) <= 0.0008f && abs(snapVelocity) <= 0.01f) {
                dragProgress = 0f
                snapVelocity = 0f
                springActive = false
            }
        } else if (!isDragging && !springActive) {
            dragProgress = 0f
        }

        // 2) Damped recoil waves, semi-implicit Euler.
        if (upperRecoilDp != 0f || upperRecoilVelocity != 0f) {
            upperRecoilVelocity +=
                (-RECOIL_SPRING_K * upperRecoilDp - RECOIL_SPRING_C * upperRecoilVelocity) * subDt
            upperRecoilDp += upperRecoilVelocity * subDt
            if (abs(upperRecoilDp) < 0.01f && abs(upperRecoilVelocity) < 0.05f) {
                upperRecoilDp = 0f
                upperRecoilVelocity = 0f
            }
        }
        if (lowerRecoilDp != 0f || lowerRecoilVelocity != 0f) {
            lowerRecoilVelocity +=
                (-RECOIL_SPRING_K * lowerRecoilDp - RECOIL_SPRING_C * lowerRecoilVelocity) * subDt
            lowerRecoilDp += lowerRecoilVelocity * subDt
            if (abs(lowerRecoilDp) < 0.01f && abs(lowerRecoilVelocity) < 0.05f) {
                lowerRecoilDp = 0f
                lowerRecoilVelocity = 0f
            }
        }

        // 2b) Weighted divider-stop settle pulse.
        if (dividerSnap != 0f || dividerSnapVelocity != 0f) {
            dividerSnapVelocity +=
                (-DIVIDER_SNAP_SPRING_K * dividerSnap - DIVIDER_SNAP_SPRING_C * dividerSnapVelocity) * subDt
            dividerSnap += dividerSnapVelocity * subDt
            if (abs(dividerSnap) < 0.004f && abs(dividerSnapVelocity) < 0.02f) {
                dividerSnap = 0f
                dividerSnapVelocity = 0f
            }
        }

        // 2c) Uniform post-collision seating slide: critically damped return
        //     to rest so both stacks advance exactly 1.0D smoothly.
        if (landingSlideD != 0f || landingSlideVelocityD != 0f) {
            landingSlideVelocityD += (
                -SEAT_SLIDE_SPRING_K * landingSlideD -
                    SEAT_SLIDE_SPRING_C * landingSlideVelocityD
                ) * subDt
            landingSlideD += landingSlideVelocityD * subDt
            if (abs(landingSlideD) < 0.0005f && abs(landingSlideVelocityD) < 0.005f) {
                landingSlideD = 0f
                landingSlideVelocityD = 0f
            }
        }

        // 3) In-flight beads accelerate from startProgress to 1 along their
        //    direction. Semi-implicit Euler: accelerate first, then advance.
        if (inFlight.isNotEmpty()) {
            var i = 0
            while (i < inFlight.size) {
                val bead = inFlight[i]
                bead.speed = min(bead.speed + ACCEL_GAP_PER_SEC2 * subDt, MAX_FLIGHT_VELOCITY)
                bead.progress += bead.speed * subDt
                i++
            }

            // 4) Queue spacing: same-direction beads never overlap (bead diameter
            //    in progress units is 1 / GAP_TO_DIAMETER_RATIO).
            i = 0
            while (i < inFlight.size) {
                val bead = inFlight[i]
                var leaderIndex = i - 1
                while (leaderIndex >= 0 && inFlight[leaderIndex].direction != bead.direction) {
                    leaderIndex--
                }
                if (leaderIndex >= 0) {
                    val leader = inFlight[leaderIndex]
                    val maxProgress = (leader.progress - BEAD_DIAMETER_PROGRESS).coerceAtLeast(0f)
                    if (bead.progress > maxProgress) bead.progress = maxProgress
                }
                i++
            }

            // 4b) Opposing in-flight beads (forward + undo launched together)
            //     share the same free gap. Keep the trailing bead short of the
            //     leading one so they can never pass through / overlap each
            //     other; once the leader lands the follower continues normally.
            if (inFlight.any { it.direction > 0 } && inFlight.any { it.direction < 0 }) {
                enforceOpposingBeadSeparation()
            }
            // 4c) An active finger drag shares the gap with opposing in-flight
            //     beads. Clamp the drag at the contact boundary instead of
            //     letting the flying bead pass through the dragged bead (and
            //     instead of pushing the dragged bead into the lower stack).
            enforceDragAgainstOpposingFlight()

            // 5) Collisions at progress >= 1, processed oldest first so events keep
            //    the visual queue order.
            var advancedDirection = 0
            var index = 0
            while (index < inFlight.size) {
                val bead = inFlight[index]
                if (bead.progress >= 1f) {
                    // Capture the waiting durak anchor before the bead leaves the
                    // in-flight list; the separator stays under the upper stack.
                    val releaseDurakY = if (
                        bead.direction > 0 && shouldShowDurakAfter(bead.beadNumber)
                    ) {
                        fillProbes(probes)
                        waitingDurakYD(probes, bead.beadNumber)
                    } else {
                        Float.NaN
                    }
                    inFlight.removeAt(index)
                    val adv = handleCollision(bead, events, releaseDurakY)
                    if (adv != 0) advancedDirection = adv
                } else {
                    index++
                }
            }

            // A landing in one direction re-bases the strand so beads launched
            // in the opposite direction belong to the old sequence. Drop them
            // with the same SNAPPED_BACK signal as an out-of-sequence landing
            // instead of letting them cross through the freshly landed bead.
            if (advancedDirection != 0) {
                var j = 0
                while (j < inFlight.size) {
                    val stale = inFlight[j]
                    if (stale.direction == -advancedDirection) {
                        inFlight.removeAt(j)
                        events.add(
                            PhysicsEvent(
                                kind = PhysicsEventKind.SNAPPED_BACK,
                                delta = 0,
                                isMilestone = false,
                                isRoundComplete = false,
                                impactSpeedNormalized = 0f,
                                newCounter = counter,
                                newCompletedRounds = completedRounds,
                                isEliminatedForwardLaunch = stale.direction > 0
                            )
                        )
                    } else {
                        j++
                    }
                }
            }
        }

        // 6) Independent durak (separator) free-fall / damped bounce. Runs even
        //    when no bead is in flight so a separator always finishes its fall.
        updateDurakDrops(subDt, events)
    }

    /**
     * Resolves collisions between beads travelling in opposite directions in
     * the open gap. The leading bead (larger free-gap progress) proceeds; the
     * trailing one is clamped on the contact boundary (half-height sum, e.g.
     * 1.0D bead-bead or 1.36D bead-imame) instead of passing through it.
     */
    private fun enforceOpposingBeadSeparation() {
        var iteration = 0
        while (iteration < 12) {
            fillProbes(probes)
            var changed = false
            var i = 0
            while (i < inFlight.size) {
                val a = inFlight[i]
                var j = i + 1
                while (j < inFlight.size) {
                    val b = inFlight[j]
                    if (a.direction != b.direction) {
                        val forward = if (a.direction > 0) a else b
                        val backward = if (a.direction > 0) b else a
                        val pF = forward.progress.coerceIn(0f, 1f)
                        val pB = backward.progress.coerceIn(0f, 1f)
                        val yF = movingBeadEngineYD(forward.direction, forward.beadNumber, pF, probes)
                        val yB = movingBeadEngineYD(backward.direction, backward.beadNumber, pB, probes)
                        if (yF != null && yB != null) {
                            val halfF = if (isImameBead(forward.beadNumber)) {
                                DURAK_IMAME_HALF_D
                            } else {
                                DURAK_BEAD_HALF_D
                            }
                            val halfB = if (isImameBead(backward.beadNumber)) {
                                DURAK_IMAME_HALF_D
                            } else {
                                DURAK_BEAD_HALF_D
                            }
                            val required = halfF + halfB
                            val distance = yB - yF
                            if (distance < required - 1e-4f) {
                                val excess = required - distance
                                val delta = excess / GAP_TO_DIAMETER_RATIO
                                if (pF <= pB) {
                                    forward.progress = (pF - delta).coerceAtLeast(0f)
                                } else {
                                    backward.progress = (pB - delta).coerceAtLeast(0f)
                                }
                                changed = true
                            }
                        }
                    }
                    j++
                }
                i++
            }
            if (!changed) break
            iteration++
        }
    }

    /**
     * Keeps the finger-dragged bead on its source side of any opposing
     * in-flight bead. The drag always yields (its progress is pulled back
     * toward the source slot) so a volume-key/tap launch is never stalled by
     * the finger, while the dragged bead cannot be squeezed through the
     * flying bead into the fixed stack or separator seam.
     */
    private fun enforceDragAgainstOpposingFlight() {
        if (!isDragging || inFlight.isEmpty()) return
        var iteration = 0
        while (iteration < 12) {
            val dir = dragDirection()
            if (dir == 0) break
            fillProbes(probes)
            val number = dragBeadNumber(dir)
            val pDrag = dragToGapProgress(dragProgress)
            val yDrag = movingBeadEngineYD(dir, number, pDrag, probes) ?: break
            val halfDrag = beadHalfHeightD(number)
            var clamped = false
            for (bead in inFlight) {
                if (bead.direction != -dir) continue
                val p = bead.progress.coerceIn(0f, 1f)
                val yBead = movingBeadEngineYD(bead.direction, bead.beadNumber, p, probes) ?: continue
                val required = halfDrag + beadHalfHeightD(bead.beadNumber)
                val distance = if (dir < 0) yDrag - yBead else yBead - yDrag
                if (distance < required - 1e-4f) {
                    val excess = required - distance
                    val deltaGap = excess / GAP_TO_DIAMETER_RATIO
                    val newGap = (pDrag - deltaGap).coerceAtLeast(0f)
                    if (newGap < pDrag - 1e-6f) {
                        val signedGap = if (dir > 0) newGap else -newGap
                        dragProgress = (signedGap * CONTACT_FRACTION).coerceIn(-MAX_DRAG, MAX_DRAG)
                        clamped = true
                    }
                }
            }
            if (!clamped) break
            iteration++
        }
        activeDirection = when {
            dragProgress > SETTLE_EPSILON -> 1
            dragProgress < -SETTLE_EPSILON -> -1
            else -> 0
        }
    }

    private fun handleCollision(
        bead: FlyingBead,
        events: MutableList<PhysicsEvent>,
        releaseDurakY: Float
    ): Int {
        val impact = impactSpeedNormalized(bead.speed)
        val amplitude = MIN_RECOIL_DP + (MAX_RECOIL_DP - MIN_RECOIL_DP) * impact
        // Local lateral rope recoil: a tiny micro-impulse on the 2-3 rope nodes
        // at the landing height instead of a visible sideways jitter. The
        // legacy vertical recoil fields stay populated for compatibility/tests,
        // but the canvas no longer shifts the fixed groups with them; the
        // landing weight comes from the vertical seating slide.
        val landingYD = if (bead.direction > 0) {
            DURAK_SLOT_LOWER_Y_D
        } else {
            DURAK_SLOT_UPPER_Y_D
        }
        val impulseSign = if ((bead.beadNumber and 1) == 0) 1f else -1f
        val impulseMagnitude = LOCAL_RECOIL_MIN_IMPULSE_D_PER_SEC +
            (LOCAL_RECOIL_MAX_IMPULSE_D_PER_SEC - LOCAL_RECOIL_MIN_IMPULSE_D_PER_SEC) * impact
        rope.addLateralImpulse(
            yFraction = ropeYFractionForEngineYD(landingYD),
            impulseDPerSec = impulseSign * impulseMagnitude,
        )
        if (bead.direction > 0) {
            lowerRecoilDp = amplitude
            lowerRecoilVelocity = 0f
        } else {
            upperRecoilDp = -amplitude
            upperRecoilVelocity = 0f
        }

        var landedOnDivider = false
        var layoutAdvanced = false
        if (bead.direction > 0) {
            val currentTarget = target
            if (currentTarget == null) {
                if (counter < Int.MAX_VALUE) {
                    counter += 1
                    layoutAdvanced = true
                }
                events.add(
                    PhysicsEvent(
                        kind = PhysicsEventKind.COUNT_CHANGED,
                        delta = 1,
                        isMilestone = false,
                        isRoundComplete = false,
                        impactSpeedNormalized = impact,
                        newCounter = counter,
                        newCompletedRounds = completedRounds
                    )
                )
            } else if (TesbihRoundModel.isImamePosition(currentTarget, bead.beadNumber)) {
                if (counter >= TesbihRoundModel.MAX_BEADS) {
                    // 100 mode counts the imame at position 100; 99 mode treats
                    // it as a non-counted separator (delta = 0). Both close the
                    // round only after the 99 counted beads are on the strand,
                    // so an overlapping undo cannot complete the round early.
                    val counted = TesbihRoundModel.isImameCounted(currentTarget)
                    counter = 0
                    completedRounds += 1
                    layoutAdvanced = true
                    landedOnDivider = true
                    events.add(
                        PhysicsEvent(
                            kind = PhysicsEventKind.COUNT_CHANGED,
                            delta = if (counted) 1 else 0,
                            isMilestone = true,
                            isRoundComplete = true,
                            impactSpeedNormalized = impact,
                            newCounter = counter,
                            newCompletedRounds = completedRounds
                        )
                    )
                } else {
                    // Defensive: imame landed out of sequence (e.g. a concurrent
                    // undo lowered the counter while it was flying); keep state
                    // stable and let the ViewModel discard the forward launch tag.
                    events.add(
                        PhysicsEvent(
                            kind = PhysicsEventKind.SNAPPED_BACK,
                            delta = 0,
                            isMilestone = false,
                            isRoundComplete = false,
                            impactSpeedNormalized = impact,
                            newCounter = counter,
                            newCompletedRounds = completedRounds,
                            isEliminatedForwardLaunch = true
                        )
                    )
                }
            } else if (counter >= currentTarget) {
                // 33 mode (and rounded custom targets without an imame): bead
                // target stays visible at target/target and the next ordinary
                // bead opens the new round as bead 1.
                completedRounds += 1
                counter = 1
                layoutAdvanced = true
                val milestone = counter % DURAK_INTERVAL == 0
                if (milestone) landedOnDivider = true
                events.add(
                    PhysicsEvent(
                        kind = PhysicsEventKind.COUNT_CHANGED,
                        delta = 1,
                        isMilestone = milestone,
                        isRoundComplete = true,
                        impactSpeedNormalized = impact,
                        newCounter = counter,
                        newCompletedRounds = completedRounds
                    )
                )
            } else {
                counter += 1
                layoutAdvanced = true
                val milestone = counter > 0 && counter % DURAK_INTERVAL == 0
                if (milestone) landedOnDivider = true
                events.add(
                    PhysicsEvent(
                        kind = PhysicsEventKind.COUNT_CHANGED,
                        delta = 1,
                        isMilestone = milestone,
                        isRoundComplete = false,
                        impactSpeedNormalized = impact,
                        newCounter = counter,
                        newCompletedRounds = completedRounds
                    )
                )
            }
        } else {
            val currentTarget = target
            if (
                counter == 1 && completedRounds > 0 &&
                currentTarget != null && !TesbihRoundModel.hasImameSlot(currentTarget)
            ) {
                // Plain-target modes (33/custom) keep the stopped state at
                // target/target; undoing the bead that opened a new round must
                // restore that previous stopped state instead of counter 0.
                completedRounds -= 1
                counter = currentTarget
                layoutAdvanced = true
                landedOnDivider = counter % DURAK_INTERVAL == 0
                events.add(
                    PhysicsEvent(
                        kind = PhysicsEventKind.COUNT_CHANGED,
                        delta = -1,
                        isMilestone = false,
                        isRoundComplete = false,
                        impactSpeedNormalized = impact,
                        newCounter = counter,
                        newCompletedRounds = completedRounds
                    )
                )
            } else if (counter > 0) {
                counter -= 1
                layoutAdvanced = true
                // Upward drags/flicks settle at the same 33/66/99/100 dividers.
                landedOnDivider = currentTarget != null &&
                    (counter == 0 || counter % DURAK_INTERVAL == 0)
                events.add(
                    PhysicsEvent(
                        kind = PhysicsEventKind.COUNT_CHANGED,
                        delta = -1,
                        isMilestone = false,
                        isRoundComplete = false,
                        impactSpeedNormalized = impact,
                        newCounter = counter,
                        newCompletedRounds = completedRounds
                    )
                )
            } else if (completedRounds > 0 && currentTarget != null) {
                completedRounds -= 1
                layoutAdvanced = true
                if (TesbihRoundModel.hasImameSlot(currentTarget)) {
                    // Undoing the imame restores the end-of-round bead count
                    // (99) in both 99 and 100 modes. In 99 mode the imame pass
                    // was non-counted (delta 0), so its undo is also delta 0
                    // and never adjusts daily/lifetime totals.
                    counter = TesbihRoundModel.IMAME_POSITION - 1
                    landedOnDivider = true
                    events.add(
                        PhysicsEvent(
                            kind = PhysicsEventKind.COUNT_CHANGED,
                            delta = if (TesbihRoundModel.isImameCounted(currentTarget)) -1 else 0,
                            isMilestone = false,
                            isRoundComplete = false,
                            impactSpeedNormalized = impact,
                            newCounter = counter,
                            newCompletedRounds = completedRounds
                        )
                    )
                } else {
                    counter = (currentTarget - 1).coerceAtLeast(0)
                    landedOnDivider = counter % DURAK_INTERVAL == 0
                    events.add(
                        PhysicsEvent(
                            kind = PhysicsEventKind.COUNT_CHANGED,
                            delta = -1,
                            isMilestone = false,
                            isRoundComplete = false,
                            impactSpeedNormalized = impact,
                            newCounter = counter,
                            newCompletedRounds = completedRounds
                        )
                    )
                }
            } else {
                // State changed while the bead was flying; never go negative.
                events.add(
                    PhysicsEvent(
                        kind = PhysicsEventKind.SNAPPED_BACK,
                        delta = 0,
                        isMilestone = false,
                        isRoundComplete = false,
                        impactSpeedNormalized = impact,
                        newCounter = counter,
                        newCompletedRounds = completedRounds
                    )
                )
            }
        }

        // A real landing reindexes both stacks by one slot; shifting the
        // shared slide offset by exactly one bead diameter keeps every world
        // position continuous on this frame. The spring then slides the
        // stacks (and the newly seated bead) 1.0D into their rest slots.
        if (layoutAdvanced) {
            if (bead.direction > 0) {
                landingSlideD -= 1f
            } else {
                landingSlideD += 1f
            }
        }

        // Weighted settle at divider stops (33, 66, 99/100):
        // always give a subtle snap, and kill any ongoing flick chain.
        if (landedOnDivider) {
            dividerSnap = max(dividerSnap, 0.55f + 0.45f * impact)
            dividerSnapVelocity = 0f
        }

        // Independent separator trigger: only after the durak bead has landed
        // on the lower stack does its separator start falling on its own.
        if (bead.direction > 0 && shouldShowDurakAfter(bead.beadNumber)) {
            fillProbes(probes)
            val seat = lowerSeatFor(bead.beadNumber, probes)
            val seatY = seat.yD
            val releaseY = if (releaseDurakY.isFinite()) releaseDurakY else seatY - 1f
            val initialHeight = max(seatY - releaseY, DURAK_MIN_DROP_HEIGHT_D)
            durakDrops[bead.beadNumber] = DurakDrop(
                beadNumber = bead.beadNumber,
                heightD = initialHeight,
                velocityUpD = 0f,
                initialHeightD = initialHeight,
                bounceCount = 0,
                landed = false,
                settled = false,
                seatYD = seatY,
                seatSlot = seat.slot,
                seatStack = seat.stack
            )
        } else if (bead.direction < 0 && shouldShowDurakAfter(bead.beadNumber)) {
            // Undo: the separator is pushed back up into the upper seam.
            durakDrops.remove(bead.beadNumber)
        }
        return if (layoutAdvanced) {
            if (bead.direction > 0) 1 else -1
        } else {
            0
        }
    }

    // ------------------------------------------------------------------
    // Independent durak (separator) layout, fall and bounce
    // ------------------------------------------------------------------

    private data class DurakSeat(
        val yD: Float,
        val stack: DurakStack,
        val slot: Int
    )

    private fun currentTarget(): Int? = target?.takeIf { it > 0 }

    private fun seamsExtraAfterD(number: Int): Float {
        val t = currentTarget() ?: return 0f
        return if (
            (TesbihRoundModel.hasImameSlot(t) &&
                (number == TesbihRoundModel.MAX_BEADS ||
                    number == TesbihRoundModel.IMAME_POSITION)) ||
            TesbihRoundModel.shouldShowDividerAfter(t, number)
        ) {
            DURAK_SEAM_EXTRA_D
        } else {
            0f
        }
    }

    private fun upperNumber(index: Int): Int {
        val cycle = TesbihRoundModel.strandCycleForTarget(currentTarget())
        return if (cycle != null) {
            Math.floorMod(counter + index, cycle) + 1
        } else {
            counter + 1 + index
        }
    }

    private fun lowerNumber(index: Int): Int {
        val cycle = TesbihRoundModel.strandCycleForTarget(currentTarget())
        return if (cycle != null) {
            Math.floorMod(counter - 1 - index, cycle) + 1
        } else {
            counter - index
        }
    }

    private fun fillProbes(out: ProbeBuffer) {
        out.clear()
        for (b in inFlight) {
            out.add(b.beadNumber, b.direction, b.progress.coerceIn(0f, 1f))
        }
        val dragDir = dragDirection()
        if (dragDir != 0) {
            val dragNumber = dragBeadNumber(dragDir)
            val dragIsInFlight = inFlight.any {
                it.direction == dragDir && it.beadNumber == dragNumber
            }
            if (!dragIsInFlight) {
                out.add(dragNumber, dragDir, dragToGapProgress(dragProgress))
            }
        }
    }

    /**
     * Upper-stack bead centre Y in bead-diameter units from the gap centre.
     * Delegates to [StrandLayoutMath] so the engine, separators and canvas
     * share one seam/slide layout.
     */
    private fun computeUpperSlotYD(
        slot: Int,
        probes: ProbeBuffer
    ): Float = StrandLayoutMath.upperSlotYD(
        target = currentTarget(),
        counter = counter,
        probeNumbers = probes.number,
        probeDirections = probes.direction,
        probeProgress = probes.progress,
        probeCount = probes.count,
        slot = slot,
        slideOffsetD = landingSlideD,
    )

    /** Lower-stack bead centre Y in bead-diameter units from the gap centre. */
    private fun computeLowerSlotYD(
        slot: Int,
        probes: ProbeBuffer
    ): Float = StrandLayoutMath.lowerSlotYD(
        target = currentTarget(),
        counter = counter,
        probeNumbers = probes.number,
        probeDirections = probes.direction,
        probeProgress = probes.progress,
        probeCount = probes.count,
        slot = slot,
        slideOffsetD = landingSlideD,
    )

    private fun durakOffsetD(number: Int): Float =
        DURAK_BEAD_HALF_D + seamsExtraAfterD(number) * 0.5f

    private fun choosingUpperSlot(beadNumber: Int): Int {
        val t = currentTarget() ?: return 0
        return Math.floorMod(beadNumber - 1 - counter, t)
    }

    private fun choosingLowerSlot(beadNumber: Int): Int {
        val t = currentTarget() ?: return 0
        return Math.floorMod(counter - beadNumber, t)
    }

    private fun lowestVisibleUpperSlot(probes: ProbeBuffer): Int {
        val limit = (currentTarget() ?: 64).coerceAtMost(128)
        var k = 0
        while (k < limit) {
            val candidate = upperNumber(k)
            var hidden = false
            for (i in 0 until probes.count) {
                if (probes.direction[i] > 0 && probes.number[i] == candidate) {
                    hidden = true
                    break
                }
            }
            if (!hidden) return k
            k++
        }
        return 0
    }

    /**
     * Waiting position of a separator whose own bead is travelling forward:
     * it hangs just below the bead above its seam. That bead may itself be a
     * queued in-flight bead (rapid multi-pulls), in which case the separator
     * follows its actual moving Y so it can never overlap it.
     */
    private fun waitingDurakYD(probes: ProbeBuffer, durakNumber: Int): Float {
        val cycle = TesbihRoundModel.strandCycleForTarget(currentTarget())
        val aboveNumber = if (cycle != null) {
            Math.floorMod(durakNumber, cycle) + 1
        } else {
            durakNumber + 1
        }
        val slot = StrandLayoutMath.upperSlotIndex(currentTarget(), counter, aboveNumber)
            .coerceAtLeast(0)
        var centerY = computeUpperSlotYD(slot, probes)
        var aboveProgress = 0f
        for (i in 0 until probes.count) {
            if (
                probes.direction[i] > 0 &&
                probes.number[i] == aboveNumber &&
                probes.progress[i] > aboveProgress
            ) {
                aboveProgress = probes.progress[i]
            }
        }
        centerY += aboveProgress.coerceIn(0f, 1f) * GAP_TO_DIAMETER_RATIO
        val halfHeight = if (isImameBead(aboveNumber)) DURAK_IMAME_HALF_D else DURAK_BEAD_HALF_D
        return centerY + halfHeight + DURAK_CLEARANCE_D
    }

    private fun chooseSeat(
        beadNumber: Int,
        probes: ProbeBuffer
    ): DurakSeat {
        val upSlot = choosingUpperSlot(beadNumber)
        val lowSlot = choosingLowerSlot(beadNumber)
        val offset = durakOffsetD(beadNumber)
        return if (lowSlot <= upSlot) {
            val beadY = computeLowerSlotYD(lowSlot, probes)
            DurakSeat(beadY - offset, DurakStack.LOWER, lowSlot)
        } else {
            val beadY = computeUpperSlotYD(upSlot, probes)
            DurakSeat(beadY - offset, DurakStack.UPPER, upSlot)
        }
    }

    private fun lowerSeatFor(
        beadNumber: Int,
        probes: ProbeBuffer
    ): DurakSeat {
        val lowSlot = choosingLowerSlot(beadNumber)
        val beadY = computeLowerSlotYD(lowSlot, probes)
        return DurakSeat(beadY - durakOffsetD(beadNumber), DurakStack.LOWER, lowSlot)
    }

    private fun lowerSeatYD(beadNumber: Int): Float {
        fillProbes(probes)
        return lowerSeatFor(beadNumber, probes).yD
    }

    private fun aboveNumberForDurak(durakNumber: Int): Int {
        val cycle = TesbihRoundModel.strandCycleForTarget(currentTarget())
        return if (cycle != null) {
            Math.floorMod(durakNumber, cycle) + 1
        } else {
            durakNumber + 1
        }
    }

    private fun beadHalfHeightD(beadNumber: Int): Float =
        if (isImameBead(beadNumber)) DURAK_IMAME_HALF_D else DURAK_BEAD_HALF_D

    /**
     * World Y of a bead in the current layout: its moving probe trajectory if
     * it is in flight / finger-held, otherwise its fixed stack slot. Used by
     * the falling separator constraint so a bead that has just landed is still
     * respected after it leaves the probe list.
     */
    private fun beadWorldYD(beadNumber: Int, probes: ProbeBuffer): Float? {
        var probeIdx = -1
        var bestProgress = -1f
        for (i in 0 until probes.count) {
            if (probes.number[i] == beadNumber) {
                val p = probes.progress[i].coerceIn(0f, 1f)
                if (p > bestProgress) {
                    bestProgress = p
                    probeIdx = i
                }
            }
        }
        if (probeIdx >= 0) {
            val dir = if (probes.direction[probeIdx] >= 0) 1 else -1
            return movingBeadEngineYD(dir, beadNumber, probes.progress[probeIdx], probes)
        }
        val cycle = TesbihRoundModel.strandCycleForTarget(currentTarget())
        return if (cycle != null) {
            val upSlot = StrandLayoutMath.upperSlotIndex(currentTarget(), counter, beadNumber)
            val lowSlot = StrandLayoutMath.lowerSlotIndex(currentTarget(), counter, beadNumber)
            if (lowSlot <= upSlot) {
                computeLowerSlotYD(lowSlot, probes)
            } else {
                computeUpperSlotYD(upSlot, probes)
            }
        } else {
            val upSlot = beadNumber - 1 - counter
            val lowSlot = counter - beadNumber
            when {
                lowSlot >= 0 && upSlot < 0 -> computeLowerSlotYD(lowSlot, probes)
                upSlot >= 0 && lowSlot < 0 -> computeUpperSlotYD(upSlot, probes)
                else -> null
            }
        }
    }

    private fun durakAboveMinYD(durakNumber: Int, probes: ProbeBuffer): Float {
        val aboveNumber = aboveNumberForDurak(durakNumber)
        val aboveYD = beadWorldYD(aboveNumber, probes) ?: return Float.NEGATIVE_INFINITY
        return aboveYD + beadHalfHeightD(aboveNumber) + DURAK_CLEARANCE_D
    }

    private fun dropDisplayYD(
        drop: DurakDrop,
        seat: DurakSeat,
        probes: ProbeBuffer
    ): Float {
        val minYD = durakAboveMinYD(drop.beadNumber, probes)
        return max(seat.yD - drop.heightD, minYD)
    }

    private fun movingProbeDividerYD(
        probeIndex: Int,
        probes: ProbeBuffer
    ): Float {
        val number = probes.number[probeIndex]
        val direction = probes.direction[probeIndex]
        val progress = probes.progress[probeIndex]
        val base = if (direction >= 0) {
            computeUpperSlotYD(choosingUpperSlot(number), probes)
        } else {
            computeLowerSlotYD(choosingLowerSlot(number), probes)
        }
        // Same own-progress trajectory as a moving bead in the canvas:
        // the bead crosses only the free open gap (1.4D) to contact; the 1.0D
        // seating slide is the shared landing slide, included in `base`.
        val beadY = base + direction * progress * GAP_TO_DIAMETER_RATIO
        return beadY - durakOffsetD(number)
    }

    private fun updateDurakDrops(subDt: Float, events: MutableList<PhysicsEvent>) {
        if (durakDrops.isEmpty()) return
        fillProbes(probes)
        val iterator = durakDrops.values.iterator()
        while (iterator.hasNext()) {
            val drop = iterator.next()
            if (drop.settled) continue
            val seat = lowerSeatFor(drop.beadNumber, probes)
            // A landing re-indexes the stacks and may move this separator's
            // seat to a new slot (e.g. the bead after the seam lands on the
            // lower stack). Re-anchor the drop height so the separator keeps
            // its world position across the seat jump instead of jumping
            // through the freshly landed bead.
            if (drop.seatSlot != seat.slot || drop.seatStack != seat.stack) {
                val worldYD = drop.seatYD - drop.heightD
                drop.heightD = (seat.yD - worldYD).coerceAtLeast(0f)
            }
            drop.seatYD = seat.yD
            drop.seatSlot = seat.slot
            drop.seatStack = seat.stack
            drop.velocityUpD -= DURAK_GRAVITY_D_PER_SEC2 * subDt
            drop.heightD += drop.velocityUpD * subDt
            // A bead above the separator (in flight, finger-held, or already
            // landed on the fixed stack) may descend faster than the
            // separator's free fall. The separator rides its underside
            // instead of letting the bead pass through the disk.
            val minYD = durakAboveMinYD(drop.beadNumber, probes)
            if (minYD.isFinite()) {
                val displayYD = seat.yD - drop.heightD
                if (displayYD < minYD) {
                    drop.heightD = (seat.yD - minYD).coerceAtLeast(0f)
                    drop.velocityUpD = 0f
                }
            }
            if (drop.heightD <= 0f) {
                drop.heightD = 0f
                val impactSpeed = abs(drop.velocityUpD)
                if (!drop.landed) {
                    drop.landed = true
                    drop.bounceCount = 1
                    val normalized =
                        (impactSpeed / DURAK_IMPACT_SPEED_NORM_D).coerceIn(0f, 1f)
                    events.add(
                        PhysicsEvent(
                            kind = PhysicsEventKind.DURAK_LANDED,
                            delta = 0,
                            isMilestone = false,
                            isRoundComplete = false,
                            impactSpeedNormalized = normalized,
                            newCounter = counter,
                            newCompletedRounds = completedRounds
                        )
                    )
                } else {
                    drop.bounceCount += 1
                }
                if (
                    impactSpeed >= DURAK_LANDED_MIN_BOUNCE_SPEED_D &&
                    drop.bounceCount <= DURAK_LANDED_MAX_BOUNCES
                ) {
                    drop.velocityUpD = impactSpeed * DURAK_RESTITUTION
                } else {
                    drop.velocityUpD = 0f
                    drop.settled = true
                }
            }
        }
    }

    private fun writeDurakStates(out: DrawDurakBuffer) {
        out.count = 0
        val t = currentTarget() ?: return
        fillProbes(probes)
        for (number in DURAK_MARKER_NUMBERS) {
            if (!shouldShowDurakAfter(number)) continue
            val hasVisual = TesbihRoundModel.shouldShowDividerAfter(t, number)
            var probeUp = -1
            var probeDown = -1
            for (i in 0 until probes.count) {
                if (probes.number[i] == number) {
                    if (probes.direction[i] < 0) probeUp = i
                    else if (probes.direction[i] > 0) probeDown = i
                }
            }
            val drop = durakDrops[number]
            when {
                probeUp >= 0 -> {
                    val y = movingProbeDividerYD(probeUp, probes)
                    out.add(
                        beadNumber = number,
                        phase = DurakPhase.LIFTING,
                        stack = DurakStack.FREE,
                        recoilSlot = 0,
                        yFromGapCenterD = y,
                        fallProgress = 0f,
                        velocityD = 0f,
                        bounceCount = 0,
                        landed = false,
                        hasVisual = hasVisual
                    )
                }
                probeDown >= 0 -> {
                    val slot = lowestVisibleUpperSlot(probes)
                    val y = waitingDurakYD(probes, number)
                    out.add(
                        beadNumber = number,
                        phase = DurakPhase.WAITING_UPPER,
                        stack = DurakStack.UPPER,
                        recoilSlot = slot,
                        yFromGapCenterD = y,
                        fallProgress = 0f,
                        velocityD = 0f,
                        bounceCount = 0,
                        landed = false,
                        hasVisual = hasVisual
                    )
                }
                drop != null && !drop.settled -> {
                    val seat = lowerSeatFor(number, probes)
                    val fallProgress = if (drop.initialHeightD > 0f) {
                        (1f - drop.heightD / drop.initialHeightD).coerceIn(0f, 1f)
                    } else {
                        1f
                    }
                    out.add(
                        beadNumber = number,
                        phase = if (drop.landed) DurakPhase.BOUNCING else DurakPhase.FALLING,
                        stack = DurakStack.FREE,
                        recoilSlot = seat.slot,
                        yFromGapCenterD = dropDisplayYD(drop, seat, probes),
                        fallProgress = fallProgress,
                        velocityD = -drop.velocityUpD,
                        bounceCount = drop.bounceCount,
                        landed = drop.landed,
                        hasVisual = hasVisual
                    )
                }
                drop != null && drop.settled -> {
                    // A settled separator fell onto and stayed on the lower
                    // stack; keep it there even when the cyclic seam wraps past
                    // the strand midpoint while forward counting.
                    val seat = lowerSeatFor(number, probes)
                    out.add(
                        beadNumber = number,
                        phase = DurakPhase.SEATED,
                        stack = DurakStack.LOWER,
                        recoilSlot = seat.slot,
                        yFromGapCenterD = seat.yD,
                        fallProgress = 1f,
                        velocityD = 0f,
                        bounceCount = drop.bounceCount,
                        landed = true,
                        hasVisual = hasVisual
                    )
                }
                else -> {
                    val seat = chooseSeat(number, probes)
                    out.add(
                        beadNumber = number,
                        phase = DurakPhase.SEATED,
                        stack = seat.stack,
                        recoilSlot = seat.slot,
                        yFromGapCenterD = seat.yD,
                        fallProgress = 1f,
                        velocityD = 0f,
                        bounceCount = 0,
                        landed = false,
                        hasVisual = hasVisual
                    )
                }
            }
        }
    }

    private fun buildDurakStates(): List<DurakState> {
        if (currentTarget() == null) return emptyList()
        writeDurakStates(snapshotDurakBuffer)
        val count = snapshotDurakBuffer.count
        if (count == 0) return emptyList()
        val markers = ArrayList<DurakState>(count)
        for (i in 0 until count) {
            markers.add(
                DurakState(
                    beadNumber = snapshotDurakBuffer.beadNumber[i],
                    phase = snapshotDurakBuffer.phaseAt(i),
                    stack = snapshotDurakBuffer.stackAt(i),
                    recoilSlot = snapshotDurakBuffer.recoilSlot[i],
                    yFromGapCenterD = snapshotDurakBuffer.yFromGapCenterD[i],
                    fallProgress = snapshotDurakBuffer.fallProgress[i],
                    velocityD = snapshotDurakBuffer.velocityD[i],
                    bounceCount = snapshotDurakBuffer.bounceCount[i],
                    landed = snapshotDurakBuffer.landed[i],
                    hasVisual = snapshotDurakBuffer.hasVisual[i]
                )
            )
        }
        return markers
    }

    private fun impactSpeedNormalized(speed: Float): Float {
        val span = MAX_IMPACT_VELOCITY - MIN_FLING_VELOCITY
        if (span <= 0f) return 0f
        return ((speed - MIN_FLING_VELOCITY) / span).coerceIn(0f, 1f)
    }
}
