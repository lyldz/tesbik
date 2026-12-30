package com.lyldz.tesbik.physics

/**
 * Reusable, allocation-free view of one engine frame for the canvas draw pass.
 *
 * The engine owns one instance and refreshes it in
 * [TesbihPhysicsEngine.prepareDrawFrame]. The canvas reads it directly inside
 * its draw lambda, so the render path never allocates snapshots/lists/arrays
 * per frame. Array capacities only grow when the number of moving beads or
 * separators exceeds the current capacity.
 *
 * This view is valid only until the next [TesbihPhysicsEngine.prepareDrawFrame]
 * or [TesbihPhysicsEngine.snapshot] read.
 */
class PhysicsDrawFrame internal constructor(
    ropeNodeCount: Int,
    durakCapacity: Int,
) {
    var counter: Int = 0
        internal set
    var dragProgress: Float = 0f
        internal set
    var target: Int? = null
        internal set
    var dividerSnap: Float = 0f
        internal set
    /**
     * Uniform post-collision seating slide in bead-diameter units. Every
     * strand item (both stacks, moving beads and separator seats) is shifted
     * by this offset, which starts at ±1.0D on a landing and eases to zero so
     * the new bead seats and the stacks advance by exactly one diameter
     * without a visual jump or overlap.
     */
    var slideOffsetD: Float = 0f
        internal set

    var inFlightCount: Int = 0
        internal set
    var inFlightDirection: IntArray = IntArray(INITIAL_IN_FLIGHT_CAPACITY)
        private set
    var inFlightProgress: FloatArray = FloatArray(INITIAL_IN_FLIGHT_CAPACITY)
        private set
    var inFlightBeadNumber: IntArray = IntArray(INITIAL_IN_FLIGHT_CAPACITY)
        private set

    val rope: RopeCurveSample = RopeCurveSample(ropeNodeCount)
    val duraks: DrawDurakBuffer = DrawDurakBuffer(durakCapacity)

    internal fun ensureInFlightCapacity(needed: Int) {
        if (needed <= inFlightDirection.size) return
        var newCapacity = inFlightDirection.size
        while (newCapacity < needed) newCapacity *= 2
        inFlightDirection = inFlightDirection.copyOf(newCapacity)
        inFlightProgress = inFlightProgress.copyOf(newCapacity)
        inFlightBeadNumber = inFlightBeadNumber.copyOf(newCapacity)
    }

    companion object {
        private const val INITIAL_IN_FLIGHT_CAPACITY = 16
    }
}

/**
 * Reusable separator/durak draw buffer mirroring [DurakState] fields in
 * primitive arrays (no per-frame list or object allocation).
 */
class DrawDurakBuffer internal constructor(capacity: Int) {
    var count: Int = 0
        internal set
    val beadNumber = IntArray(capacity)
    val phaseOrdinal = IntArray(capacity)
    val stackOrdinal = IntArray(capacity)
    val recoilSlot = IntArray(capacity)
    val yFromGapCenterD = FloatArray(capacity)
    val fallProgress = FloatArray(capacity)
    val velocityD = FloatArray(capacity)
    val bounceCount = IntArray(capacity)
    val landed = BooleanArray(capacity)
    val hasVisual = BooleanArray(capacity)

    fun phaseAt(index: Int): DurakPhase = DurakPhase.values()[phaseOrdinal[index]]

    fun stackAt(index: Int): DurakStack = DurakStack.values()[stackOrdinal[index]]

    internal fun add(
        beadNumber: Int,
        phase: DurakPhase,
        stack: DurakStack,
        recoilSlot: Int,
        yFromGapCenterD: Float,
        fallProgress: Float,
        velocityD: Float,
        bounceCount: Int,
        landed: Boolean,
        hasVisual: Boolean,
    ) {
        if (count >= this.beadNumber.size) return
        val i = count
        this.beadNumber[i] = beadNumber
        phaseOrdinal[i] = phase.ordinal
        stackOrdinal[i] = stack.ordinal
        this.recoilSlot[i] = recoilSlot
        this.yFromGapCenterD[i] = yFromGapCenterD
        this.fallProgress[i] = fallProgress
        this.velocityD[i] = velocityD
        this.bounceCount[i] = bounceCount
        this.landed[i] = landed
        this.hasVisual[i] = hasVisual
        count = i + 1
    }
}
