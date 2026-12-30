package com.lyldz.tesbik.physics

import kotlin.math.sqrt

/**
 * Pure mathematics for the sampled rope centre curve.
 *
 * The canvas draws the cord as a chain of cubic Bezier segments through the
 * rope nodes, using a Catmull-Rom style horizontal handle
 * (`c1 = p1 + (p2 - p0) / 6`, `c2 = p2 - (p3 - p1) / 6`) and a uniform
 * vertical handle so the Bezier parameter `t` is exactly the linear height
 * fraction inside the segment. [xAtY] and [dxDsAtY] evaluate that exact same
 * cubic, so every bead, divider disk and thread hole sampled at its own `y`
 * sits precisely on the drawn cord (never on an approximating straight chord).
 *
 * All functions are allocation-free and have no Android dependencies.
 */
object RopeCurveMath {

    /** Returns the curve X at [yFraction] (0 = top edge, 1 = bottom edge). */
    fun xAtY(xNodes: FloatArray, nodeCount: Int, yFraction: Float): Float {
        if (nodeCount <= 1) return if (nodeCount == 1) xNodes[0] else 0f
        val u = clampedNodeCoordinate(yFraction, nodeCount)
        val segment = segmentIndex(u, nodeCount)
        val t = (u - segment).coerceIn(0f, 1f)
        val p1 = xNodes[segment]
        val p2 = xNodes[segment + 1]
        val p0 = xNodes[(segment - 1).coerceAtLeast(0)]
        val p3 = xNodes[(segment + 2).coerceAtMost(nodeCount - 1)]
        val c1 = p1 + (p2 - p0) * ONE_SIXTH
        val c2 = p2 - (p3 - p1) * ONE_SIXTH
        return cubicBezier(p1, c1, c2, p2, t)
    }

    /**
     * Returns `d(x)/d(yFraction)` at [yFraction]. Multiply by `diameterPx`
     * and divide by screen height to get the screen-space slope `dx/dy`.
     */
    fun dxDsAtY(xNodes: FloatArray, nodeCount: Int, yFraction: Float): Float {
        if (nodeCount <= 1) return 0f
        val u = clampedNodeCoordinate(yFraction, nodeCount)
        val segment = segmentIndex(u, nodeCount)
        val t = (u - segment).coerceIn(0f, 1f)
        val p1 = xNodes[segment]
        val p2 = xNodes[segment + 1]
        val p0 = xNodes[(segment - 1).coerceAtLeast(0)]
        val p3 = xNodes[(segment + 2).coerceAtMost(nodeCount - 1)]
        val c1 = p1 + (p2 - p0) * ONE_SIXTH
        val c2 = p2 - (p3 - p1) * ONE_SIXTH
        val derivativeT = cubicBezierDerivative(p1, c1, c2, p2, t)
        return derivativeT * (nodeCount - 1).toFloat()
    }

    /** Screen-space X of the cord at screen height [y] on a canvas of [height]. */
    fun screenXAtY(xNodesScreen: FloatArray, nodeCount: Int, height: Float, y: Float): Float {
        if (!height.isFinite() || height <= 0f) return xNodesScreen.firstOrNull() ?: 0f
        return xAtY(xNodesScreen, nodeCount, y / height)
    }

    /** Screen-space slope `dx/dy` of the cord at screen height [y]. */
    fun screenSlopeDxDyAtY(
        xNodesScreen: FloatArray,
        nodeCount: Int,
        height: Float,
        y: Float,
    ): Float {
        if (!height.isFinite() || height <= 0f) return 0f
        return dxDsAtY(xNodesScreen, nodeCount, y / height) / height
    }

    /**
     * X displacement from a bead centre to the rope exit/entry pole on the
     * bead surface: the pole lies along the local tangent `(slope, 1)` at
     * exactly [radius] from the centre ([top] selects the upper pole).
     */
    fun tangentPoleDeltaX(slopeDxDy: Float, radius: Float, top: Boolean): Float {
        val s = if (slopeDxDy.isFinite()) slopeDxDy else 0f
        val len = sqrt(1f + s * s)
        val sign = if (top) -1f else 1f
        return sign * (s / len) * radius
    }

    /** Y displacement from a bead centre to its tangent-aligned thread pole. */
    fun tangentPoleDeltaY(slopeDxDy: Float, radius: Float, top: Boolean): Float {
        val s = if (slopeDxDy.isFinite()) slopeDxDy else 0f
        val len = sqrt(1f + s * s)
        val sign = if (top) -1f else 1f
        return sign * (1f / len) * radius
    }

    private fun clampedNodeCoordinate(yFraction: Float, nodeCount: Int): Float {
        val s = if (yFraction.isFinite()) yFraction.coerceIn(0f, 1f) else 0f
        return s * (nodeCount - 1).toFloat()
    }

    private fun segmentIndex(u: Float, nodeCount: Int): Int =
        u.toInt().coerceIn(0, nodeCount - 2)

    private fun cubicBezier(p0: Float, p1: Float, p2: Float, p3: Float, t: Float): Float {
        val mt = 1f - t
        val mt2 = mt * mt
        val t2 = t * t
        return mt2 * mt * p0 +
            3f * mt2 * t * p1 +
            3f * mt * t2 * p2 +
            t2 * t * p3
    }

    private fun cubicBezierDerivative(
        p0: Float,
        p1: Float,
        p2: Float,
        p3: Float,
        t: Float,
    ): Float {
        val mt = 1f - t
        return 3f * mt * mt * (p1 - p0) +
            6f * mt * t * (p2 - p1) +
            3f * t * t * (p3 - p2)
    }

    private const val ONE_SIXTH = 1f / 6f
}
