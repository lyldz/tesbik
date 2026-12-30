package com.lyldz.tesbik.physics

import com.lyldz.tesbik.domain.TesbihRoundModel
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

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
    val duraks: List<DurakState> = emptyList() // bagimsiz ayrac/durak fizigi konumlari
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
        const val ACCEL_GAP_PER_SEC2 = 16.5f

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
        private const val DRAG_EPSILON = 0.001f
        private const val MAX_TOTAL_SHIFT_D = 5f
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
    private val durakDrops = LinkedHashMap<Int, DurakDrop>()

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
        var settled: Boolean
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
        if (this.target != target) {
            durakDrops.clear()
        }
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
                    startProgress = bead.startProgress
                )
            },
            upperRecoilDp = upperRecoilDp,
            lowerRecoilDp = lowerRecoilDp,
            target = target,
            dividerSnap = dividerSnap.coerceIn(0f, 1f),
            duraks = buildDurakStates()
        )

    private fun clearMotion() {
        inFlight.clear()
        pendingEvents.clear()
        durakDrops.clear()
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

            // 5) Collisions at progress >= 1, processed oldest first so events keep
            //    the visual queue order.
            var index = 0
            while (index < inFlight.size) {
                val bead = inFlight[index]
                if (bead.progress >= 1f) {
                    // Capture the waiting durak anchor before the bead leaves the
                    // in-flight list; the separator stays under the upper stack.
                    val releaseDurakY = if (
                        bead.direction > 0 && shouldShowDurakAfter(bead.beadNumber)
                    ) {
                        waitingDurakYD()
                    } else {
                        Float.NaN
                    }
                    inFlight.removeAt(index)
                    handleCollision(bead, events, releaseDurakY)
                } else {
                    index++
                }
            }
        }

        // 6) Independent durak (separator) free-fall / damped bounce. Runs even
        //    when no bead is in flight so a separator always finishes its fall.
        updateDurakDrops(subDt, events)
    }

    private fun handleCollision(
        bead: FlyingBead,
        events: MutableList<PhysicsEvent>,
        releaseDurakY: Float
    ) {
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
            val currentTarget = target
            if (currentTarget == null) {
                if (counter < Int.MAX_VALUE) counter += 1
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

        // Weighted settle at divider stops (33, 66, 99/100):
        // always give a subtle snap, and kill any ongoing flick chain.
        if (landedOnDivider) {
            dividerSnap = max(dividerSnap, 0.55f + 0.45f * impact)
            dividerSnapVelocity = 0f
        }

        // Independent separator trigger: only after the durak bead has landed
        // on the lower stack does its separator start falling on its own.
        if (bead.direction > 0 && shouldShowDurakAfter(bead.beadNumber)) {
            val seatY = lowerSeatYD(bead.beadNumber)
            val releaseY = if (releaseDurakY.isFinite()) releaseDurakY else seatY - 1f
            val initialHeight = max(seatY - releaseY, DURAK_MIN_DROP_HEIGHT_D)
            durakDrops[bead.beadNumber] = DurakDrop(
                beadNumber = bead.beadNumber,
                heightD = initialHeight,
                velocityUpD = 0f,
                initialHeightD = initialHeight,
                bounceCount = 0,
                landed = false,
                settled = false
            )
        } else if (bead.direction < 0 && shouldShowDurakAfter(bead.beadNumber)) {
            // Undo: the separator is pushed back up into the upper seam.
            durakDrops.remove(bead.beadNumber)
        }
    }

    // ------------------------------------------------------------------
    // Independent durak (separator) layout, fall and bounce
    // ------------------------------------------------------------------

    private data class MovingProbe(
        val number: Int,
        val direction: Int,
        val progress: Float
    )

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

    private fun buildProbes(): List<MovingProbe> {
        val probes = ArrayList<MovingProbe>(inFlight.size + 1)
        for (b in inFlight) {
            probes.add(MovingProbe(b.beadNumber, b.direction, b.progress.coerceIn(0f, 1f)))
        }
        val dragDir = when {
            dragProgress > DRAG_EPSILON -> 1
            dragProgress < -DRAG_EPSILON -> -1
            else -> 0
        }
        if (dragDir != 0) {
            val cycle = TesbihRoundModel.strandCycleForTarget(currentTarget())
            val dragNumber = if (dragDir > 0) {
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
            val dragIsInFlight = inFlight.any {
                it.direction == dragDir && it.beadNumber == dragNumber
            }
            if (!dragIsInFlight) {
                probes.add(MovingProbe(dragNumber, dragDir, abs(dragProgress).coerceIn(0f, 1f)))
            }
        }
        return probes
    }

    private fun totalShiftD(probes: List<MovingProbe>): Float {
        var shift = 0f
        for (p in probes) shift += p.direction * p.progress
        return shift.coerceIn(-MAX_TOTAL_SHIFT_D, MAX_TOTAL_SHIFT_D)
    }

    private fun leavingProgress(
        probes: List<MovingProbe>,
        numberA: Int,
        numberB: Int,
        leavingDirection: Int
    ): Float {
        var progress = 0f
        for (p in probes) {
            if (
                p.direction == leavingDirection &&
                (p.number == numberA || p.number == numberB) &&
                p.progress > progress
            ) {
                progress = p.progress
            }
        }
        return progress.coerceIn(0f, 1f)
    }

    private fun nextLanding(probes: List<MovingProbe>, direction: Int): MovingProbe? {
        var best: MovingProbe? = null
        for (p in probes) {
            if (p.direction == direction && (best?.progress ?: -1f) < p.progress) best = p
        }
        return best
    }

    /** Upper-stack bead centre Y in bead-diameter units from the gap centre. */
    private fun computeUpperSlotYD(
        slot: Int,
        probes: List<MovingProbe>,
        totalShift: Float
    ): Float {
        var upperExtra = 0f
        val incomingUpper = nextLanding(probes, -1)
        if (incomingUpper != null) {
            upperExtra += seamsExtraAfterD(incomingUpper.number) *
                incomingUpper.progress.coerceIn(0f, 1f)
        }
        var y = 0f
        var i = 0
        while (i <= slot) {
            val number = upperNumber(i)
            y = DURAK_SLOT_UPPER_Y_D - i - upperExtra
            if (i == slot) break
            val seam = seamsExtraAfterD(number)
            if (seam > 0f) {
                val leave = leavingProgress(probes, number, upperNumber(i + 1), 1)
                upperExtra += seam * (1f - leave)
            }
            i++
        }
        return y + totalShift
    }

    /** Lower-stack bead centre Y in bead-diameter units from the gap centre. */
    private fun computeLowerSlotYD(
        slot: Int,
        probes: List<MovingProbe>,
        totalShift: Float
    ): Float {
        var lowerExtra = 0f
        val incomingDown = nextLanding(probes, 1)
        val slot0Number = lowerNumber(0)
        if (incomingDown != null) {
            val seam0 = seamsExtraAfterD(slot0Number)
            if (seam0 > 0f) lowerExtra += seam0 * incomingDown.progress.coerceIn(0f, 1f)
        }
        var y = 0f
        var j = 0
        while (j <= slot) {
            val number = lowerNumber(j)
            if (j > 0) {
                val seam = seamsExtraAfterD(number)
                if (seam > 0f) {
                    val leave = leavingProgress(probes, lowerNumber(j - 1), number, -1)
                    lowerExtra += seam * (1f - leave)
                }
            }
            y = DURAK_SLOT_LOWER_Y_D + j + lowerExtra
            j++
        }
        return y + totalShift
    }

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

    private fun lowestVisibleUpperSlot(probes: List<MovingProbe>): Int {
        val hiddenUpper = HashSet<Int>()
        for (p in probes) {
            if (p.direction > 0) hiddenUpper.add(p.number)
        }
        val limit = (currentTarget() ?: 64).coerceAtMost(128)
        var k = 0
        while (k < limit) {
            if (!hiddenUpper.contains(upperNumber(k))) return k
            k++
        }
        return 0
    }

    private fun waitingDurakYD(
        probes: List<MovingProbe> = buildProbes(),
        totalShift: Float = totalShiftD(probes)
    ): Float {
        val slot = lowestVisibleUpperSlot(probes)
        val number = upperNumber(slot)
        val centerY = computeUpperSlotYD(slot, probes, totalShift)
        val halfHeight = if (isImameBead(number)) DURAK_IMAME_HALF_D else DURAK_BEAD_HALF_D
        return centerY + halfHeight + DURAK_CLEARANCE_D
    }

    private fun chooseSeat(
        beadNumber: Int,
        probes: List<MovingProbe>,
        totalShift: Float
    ): DurakSeat {
        val upSlot = choosingUpperSlot(beadNumber)
        val lowSlot = choosingLowerSlot(beadNumber)
        val offset = durakOffsetD(beadNumber)
        return if (lowSlot <= upSlot) {
            val beadY = computeLowerSlotYD(lowSlot, probes, totalShift)
            DurakSeat(beadY - offset, DurakStack.LOWER, lowSlot)
        } else {
            val beadY = computeUpperSlotYD(upSlot, probes, totalShift)
            DurakSeat(beadY - offset, DurakStack.UPPER, upSlot)
        }
    }

    private fun lowerSeatFor(
        beadNumber: Int,
        probes: List<MovingProbe>,
        totalShift: Float
    ): DurakSeat {
        val lowSlot = choosingLowerSlot(beadNumber)
        val beadY = computeLowerSlotYD(lowSlot, probes, totalShift)
        return DurakSeat(beadY - durakOffsetD(beadNumber), DurakStack.LOWER, lowSlot)
    }

    private fun lowerSeatYD(beadNumber: Int): Float {
        val probes = buildProbes()
        return lowerSeatFor(beadNumber, probes, totalShiftD(probes)).yD
    }

    private fun movingProbeDividerYD(
        probe: MovingProbe,
        probes: List<MovingProbe>,
        totalShift: Float
    ): Float {
        val base = if (probe.direction >= 0) {
            computeUpperSlotYD(choosingUpperSlot(probe.number), probes, totalShift)
        } else {
            computeLowerSlotYD(choosingLowerSlot(probe.number), probes, totalShift)
        }
        val beadY = base + probe.direction * probe.progress * GAP_TO_DIAMETER_RATIO
        return beadY - durakOffsetD(probe.number)
    }

    private fun updateDurakDrops(subDt: Float, events: MutableList<PhysicsEvent>) {
        if (durakDrops.isEmpty()) return
        val iterator = durakDrops.values.iterator()
        while (iterator.hasNext()) {
            val drop = iterator.next()
            if (drop.settled) continue
            drop.velocityUpD -= DURAK_GRAVITY_D_PER_SEC2 * subDt
            drop.heightD += drop.velocityUpD * subDt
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

    private fun buildDurakStates(): List<DurakState> {
        val t = currentTarget() ?: return emptyList()
        val markers = ArrayList<DurakState>(3)
        val probes = buildProbes()
        val totalShift = totalShiftD(probes)
        for (number in DURAK_MARKER_NUMBERS) {
            if (!shouldShowDurakAfter(number)) continue
            val hasVisual = TesbihRoundModel.shouldShowDividerAfter(t, number)
            val probeUp = probes.firstOrNull { it.number == number && it.direction < 0 }
            val probeDown = probes.firstOrNull { it.number == number && it.direction > 0 }
            val drop = durakDrops[number]
            val state = when {
                probeUp != null -> {
                    val y = movingProbeDividerYD(probeUp, probes, totalShift)
                    DurakState(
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
                probeDown != null -> {
                    val slot = lowestVisibleUpperSlot(probes)
                    val y = waitingDurakYD(probes, totalShift)
                    DurakState(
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
                    val seat = lowerSeatFor(number, probes, totalShift)
                    val fallProgress = if (drop.initialHeightD > 0f) {
                        (1f - drop.heightD / drop.initialHeightD).coerceIn(0f, 1f)
                    } else {
                        1f
                    }
                    DurakState(
                        beadNumber = number,
                        phase = if (drop.landed) DurakPhase.BOUNCING else DurakPhase.FALLING,
                        stack = DurakStack.FREE,
                        recoilSlot = seat.slot,
                        yFromGapCenterD = seat.yD - drop.heightD,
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
                    val seat = lowerSeatFor(number, probes, totalShift)
                    DurakState(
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
                    val seat = chooseSeat(number, probes, totalShift)
                    DurakState(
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
            markers.add(state)
        }
        return markers
    }

    private fun impactSpeedNormalized(speed: Float): Float {
        val span = MAX_IMPACT_VELOCITY - MIN_FLING_VELOCITY
        if (span <= 0f) return 0f
        return ((speed - MIN_FLING_VELOCITY) / span).coerceIn(0f, 1f)
    }
}
