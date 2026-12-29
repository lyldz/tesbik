package com.lyldz.tesbik.physics

import com.lyldz.tesbik.domain.TesbihRoundModel
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

enum class PhysicsEventKind { COUNT_CHANGED, SNAPPED_BACK }

data class PhysicsEvent(
    val kind: PhysicsEventKind,
    val delta: Int, // +1, -1 or 0
    val isMilestone: Boolean, // 33, 66, 99 durak gecisi
    val isRoundComplete: Boolean, // target tamamlandi (sifirlanip yeni tura gecildi)
    val impactSpeedNormalized: Float, // 0f..1f
    val newCounter: Int,
    val newCompletedRounds: Int
)

data class InFlightBead(
    val id: Long,
    val direction: Int, // +1 asagi, -1 yukari
    val progress: Float, // startProgress -> 1f (yonu `direction` verir)
    val velocity: Float, // gap/sn
    val beadNumber: Int, // gorsel damar/ton deterministik indeksi
    val hasDurakAfter: Boolean, // 33/66/99 durak halkasini bu tane tasir mi?
    val startProgress: Float = 0f, // tane ucusa basladigi ilerleme (0f..0.98f)
    val isGlide: Boolean = false // flick momentumu ile zincirlenen tane mi?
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
    val momentum: Float = 0f, // kalan flick momentumu (gap/s, 0..MAX)
    val dividerSnap: Float = 0f // 33/66/99/100 durak oturma geri yayini (0..1)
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
 *  - Strong releases carry flick momentum into following beads: each
 *    subsequent bead inherits a damped speed and decelerates in flight. The
 *    chain stops with a damped weighted snap when it lands on a 33/66/99/100
 *    divider stop.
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
        const val ACCEL_GAP_PER_SEC2 = 16.5f

        // Weighted flick momentum / heavy inertia tuning.
        const val GLIDE_MIN_RELEASE_VELOCITY = 6.5f
        const val GLIDE_CARRY_RATIO = 0.88f
        const val GLIDE_DAMPING_PER_BEAD = 0.935f
        const val GLIDE_MIN_SPEED = 2.0f
        const val GLIDE_DECEL_GAP_PER_SEC2 = 3.5f
        const val GLIDE_MIN_FLIGHT_SPEED = 1.6f

        private const val MAX_DRAG = 1f
        private const val ZERO_STATE_UPWARD_RESISTANCE = -0.18f
        private const val FIXED_SUBSTEP_SEC = 0.004f
        private const val MAX_SUBSTEPS = 8
        private const val BASE_SPAWN_VELOCITY = 5.0f
        private const val TAP_SPAWN_VELOCITY = 7.0f
        private const val MIN_SPAWN_VELOCITY = MIN_FLING_VELOCITY
        private const val MAX_SPAWN_VELOCITY = 24.0f
        private const val MAX_FLIGHT_VELOCITY = 36.0f
        private const val MAX_IMPACT_VELOCITY = 20.0f
        private const val BEAD_DIAMETER_PROGRESS = 1f / GAP_TO_DIAMETER_RATIO
        private const val MAX_START_PROGRESS = 0.98f

        private const val SNAP_SPRING_K = 260f
        private const val SNAP_SPRING_C = 32f
        private const val RECOIL_SPRING_K = 1200f
        private const val RECOIL_SPRING_C = 42f
        private const val DIVIDER_SNAP_SPRING_K = 160f
        private const val DIVIDER_SNAP_SPRING_C = 28f
        private const val SETTLE_EPSILON = 0.0005f
    }

    private var counter: Int = 0
    private var completedRounds: Int = 0
    private var target: Int? = null

    private var dragProgress: Float = 0f
    private var isDragging: Boolean = false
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

    private var nextBeadId: Long = 1L
    private val inFlight = ArrayList<FlyingBead>()
    private val pendingEvents = ArrayList<PhysicsEvent>()

    private class FlyingBead(
        val id: Long,
        val direction: Int,
        var progress: Float,
        var speed: Float,
        val beadNumber: Int,
        val hasDurakAfter: Boolean,
        val startProgress: Float,
        val isGlide: Boolean,
        val carryMomentum: Float // speed passed to the next bead of a flick chain
    )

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
        this.target = target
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
            val startProgress = absProgress.coerceIn(0f, MAX_START_PROGRESS)
            val flingInPullDirectionNow =
                velocityDir == pullDir && abs(velocity) >= GLIDE_MIN_RELEASE_VELOCITY
            val clampedSpeed = speed.coerceIn(MIN_SPAWN_VELOCITY, MAX_SPAWN_VELOCITY)
            spawnBead(
                direction = pullDir,
                speed = clampedSpeed,
                startProgress = startProgress,
                carryMomentum = if (flingInPullDirectionNow) {
                    clampedSpeed * GLIDE_CARRY_RATIO
                } else {
                    0f
                }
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
        spawnBead(direction = 1, speed = TAP_SPAWN_VELOCITY, startProgress = 0f)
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
        return events
    }

    fun shouldShowDurakAfter(beadNumber: Int): Boolean {
        return target != null && beadNumber > 0 && beadNumber % DURAK_INTERVAL == 0
    }

    /** Divider disks (pul / nisane) belong after bead 33 and bead 66 only. */
    fun shouldShowDividerAfter(beadNumber: Int): Boolean =
        TesbihRoundModel.shouldShowDividerAfter(target, beadNumber)

    /** True for position 100 of the maximum 99+1 mode (the imame). */
    fun isImameBead(beadNumber: Int): Boolean =
        TesbihRoundModel.isImamePosition(target, beadNumber)

    /** Current flick momentum magnitude carried by in-flight glide beads. */
    val momentum: Float
        get() {
            var best = 0f
            for (bead in inFlight) {
                if (bead.carryMomentum > best) best = bead.carryMomentum
            }
            return best.coerceAtLeast(0f)
        }

    val snapshot: PhysicsSnapshot
        get() = PhysicsSnapshot(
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
                    startProgress = bead.startProgress,
                    isGlide = bead.isGlide
                )
            },
            upperRecoilDp = upperRecoilDp,
            lowerRecoilDp = lowerRecoilDp,
            target = target,
            momentum = momentum,
            dividerSnap = dividerSnap.coerceIn(0f, 1f)
        )

    private fun clearMotion() {
        inFlight.clear()
        pendingEvents.clear()
        dragProgress = 0f
        isDragging = false
        activeDirection = 0
        springActive = false
        snapVelocity = 0f
        upperRecoilDp = 0f
        upperRecoilVelocity = 0f
        lowerRecoilDp = 0f
        lowerRecoilVelocity = 0f
        dividerSnap = 0f
        dividerSnapVelocity = 0f
    }

    private fun isAtZeroBoundary(): Boolean = counter <= 0 && completedRounds <= 0

    private fun spawnBead(
        direction: Int,
        speed: Float,
        startProgress: Float,
        isGlide: Boolean = false,
        carryMomentum: Float = 0f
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
                startProgress = start,
                isGlide = isGlide,
                carryMomentum = carryMomentum.coerceAtLeast(0f)
            )
        )
    }

    private fun computeBeadNumber(direction: Int): Int {
        return if (direction >= 0) {
            val pendingDown = inFlight.count { it.direction > 0 }
            val currentTarget = target
            if (currentTarget != null && currentTarget > 0) {
                ((counter + pendingDown) % currentTarget) + 1
            } else {
                counter + pendingDown + 1
            }
        } else {
            val pendingUp = inFlight.count { it.direction < 0 }
            if (counter > 0) {
                (counter - pendingUp).coerceAtLeast(1)
            } else {
                ((target ?: 0) - pendingUp).coerceAtLeast(0)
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

        // 3) In-flight beads accelerate from startProgress to 1 along their
        //    direction. Semi-implicit Euler: accelerate first, then advance.
        //    Glide beads (flick momentum) carry heavy inertia and decelerate.
        if (inFlight.isEmpty()) return
        var i = 0
        while (i < inFlight.size) {
            val bead = inFlight[i]
            bead.speed = if (bead.isGlide) {
                max(bead.speed - GLIDE_DECEL_GAP_PER_SEC2 * subDt, GLIDE_MIN_FLIGHT_SPEED)
            } else {
                min(bead.speed + ACCEL_GAP_PER_SEC2 * subDt, MAX_FLIGHT_VELOCITY)
            }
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

        // 5) Collisions at progress >= 1, processed oldest first so events keep
        //    the visual queue order.
        var index = 0
        while (index < inFlight.size) {
            val bead = inFlight[index]
            if (bead.progress >= 1f) {
                inFlight.removeAt(index)
                handleCollision(bead, events)
            } else {
                index++
            }
        }
    }

    private fun handleCollision(bead: FlyingBead, events: MutableList<PhysicsEvent>) {
        val impact = impactSpeedNormalized(bead.speed)
        val amplitude = MIN_RECOIL_DP + (MAX_RECOIL_DP - MIN_RECOIL_DP) * impact
        if (bead.direction > 0) {
            lowerRecoilDp = amplitude
            lowerRecoilVelocity = 0f
        } else {
            upperRecoilDp = -amplitude
            upperRecoilVelocity = 0f
        }

        var landedOnDivider = false
        if (bead.direction > 0) {
            val next = counter + 1
            val currentTarget = target
            if (currentTarget != null && next >= currentTarget) {
                counter = 0
                completedRounds += 1
                landedOnDivider = true
                events.add(
                    PhysicsEvent(
                        kind = PhysicsEventKind.COUNT_CHANGED,
                        delta = 1,
                        isMilestone = true,
                        isRoundComplete = true,
                        impactSpeedNormalized = impact,
                        newCounter = counter,
                        newCompletedRounds = completedRounds
                    )
                )
            } else {
                counter = next
                val milestone = currentTarget != null &&
                    counter > 0 &&
                    counter % DURAK_INTERVAL == 0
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
            if (counter > 0) {
                counter -= 1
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
                counter = (currentTarget - 1).coerceAtLeast(0)
                landedOnDivider = currentTarget != null &&
                    (counter % DURAK_INTERVAL == 0)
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

        // Weighted settle at divider stops (33, 66, 99/100):
        // always give a subtle snap, and kill any ongoing flick chain.
        if (landedOnDivider) {
            dividerSnap = max(dividerSnap, 0.55f + 0.45f * impact)
            dividerSnapVelocity = 0f
        }
        val carried = bead.carryMomentum
        if (carried > 0f) {
            if (!landedOnDivider && carried >= GLIDE_MIN_SPEED) {
                val nextCarry = (carried * GLIDE_DAMPING_PER_BEAD).coerceAtLeast(0f)
                spawnBead(
                    direction = bead.direction,
                    speed = carried,
                    startProgress = 0f,
                    isGlide = true,
                    carryMomentum = nextCarry
                )
            }
        }
    }

    private fun impactSpeedNormalized(speed: Float): Float {
        val span = MAX_IMPACT_VELOCITY - MIN_FLING_VELOCITY
        if (span <= 0f) return 0f
        return ((speed - MIN_FLING_VELOCITY) / span).coerceIn(0f, 1f)
    }
}
