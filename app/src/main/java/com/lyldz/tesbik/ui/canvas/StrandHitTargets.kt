package com.lyldz.tesbik.ui.canvas

/**
 * Allocation-free primitive hit-target buffer populated by the canvas draw pass
 * and queried by `tesbihGestures` on touch-down.
 *
 * Storing the exact rendered bead/imame positions (including rope sway, cut
 * width ratio, moving beads and imame height) ensures thumb grabs match what
 * the user sees pixel-for-pixel without duplicating strand layout logic.
 */
class StrandHitTargets(private val capacity: Int = DEFAULT_CAPACITY) {
    private val centerX = FloatArray(capacity)
    private val centerY = FloatArray(capacity)
    private val halfW = FloatArray(capacity)
    private val halfH = FloatArray(capacity)
    private val beadNumber = IntArray(capacity)

    var count: Int = 0
        private set

    fun clear() {
        count = 0
    }

    fun add(
        cx: Float,
        cy: Float,
        hitHalfW: Float,
        hitHalfH: Float,
        number: Int,
    ) {
        if (count >= capacity) return
        if (!cx.isFinite() || !cy.isFinite() || !hitHalfW.isFinite() || !hitHalfH.isFinite()) return
        if (hitHalfW <= 0f || hitHalfH <= 0f || number <= 0) return
        val i = count
        centerX[i] = cx
        centerY[i] = cy
        halfW[i] = hitHalfW
        halfH[i] = hitHalfH
        beadNumber[i] = number
        count = i + 1
    }

    /**
     * Returns the bead/imame number under ([x], [y]), or `-1` when the touch
     * lands in the open gap or outside every strand item's grab box.
     */
    fun hitTest(x: Float, y: Float): Int {
        if (!x.isFinite() || !y.isFinite()) return -1
        var bestNumber = -1
        var bestNormDistSq = Float.POSITIVE_INFINITY
        for (i in 0 until count) {
            val dx = (x - centerX[i]) / halfW[i]
            val dy = (y - centerY[i]) / halfH[i]
            if (dx * dx <= 1f && dy * dy <= 1f) {
                // Slightly elliptical hit check so corners of neighbouring
                // rectangles don't steal taps meant for the gap.
                val normDistSq = dx * dx + dy * dy
                if (normDistSq <= 1.25f && normDistSq < bestNormDistSq) {
                    bestNormDistSq = normDistSq
                    bestNumber = beadNumber[i]
                }
            }
        }
        return bestNumber
    }

    companion object {
        const val DEFAULT_CAPACITY = 160
        const val NO_HIT = -1
    }
}
