package com.lyldz.tesbik.ui.canvas

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import com.lyldz.tesbik.data.BeadCut
import kotlin.math.cos
import kotlin.math.sin

/**
 * Writes the silhouette of [cut] into [path], centred at ([cx], [cy]) with
 * radius [r]. Non-sphere cuts are rotated locally around the bead centre by
 * the rope tilt so their long axis follows the silk; lighting is deliberately
 * not rotated, so all body gradients keep the global key-light direction.
 */
internal fun buildBeadCutPath(
    path: Path,
    cx: Float,
    cy: Float,
    r: Float,
    cut: BeadCut,
    tiltDeg: Float,
): Path {
    path.reset()
    val segments = BeadCutGeometry.normalizedCubics(cut)
    if (cut == BeadCut.KURE || segments.isEmpty()) {
        path.addOval(Rect(cx - r, cy - r, cx + r, cy + r))
        return path
    }
    val rad = Math.toRadians(BeadCutGeometry.rotationDegrees(tiltDeg).toDouble())
    val cosR = cos(rad).toFloat()
    val sinR = sin(rad).toFloat()

    fun mapX(xNorm: Float, yNorm: Float): Float {
        val lx = xNorm * r
        val ly = yNorm * r
        return cx + lx * cosR - ly * sinR
    }

    fun mapY(xNorm: Float, yNorm: Float): Float {
        val lx = xNorm * r
        val ly = yNorm * r
        return cy + lx * sinR + ly * cosR
    }

    val first = segments.first()
    path.moveTo(mapX(first.startX, first.startY), mapY(first.startX, first.startY))
    for (segment in segments) {
        path.cubicTo(
            mapX(segment.control1X, segment.control1Y),
            mapY(segment.control1X, segment.control1Y),
            mapX(segment.control2X, segment.control2Y),
            mapY(segment.control2X, segment.control2Y),
            mapX(segment.endX, segment.endY),
            mapY(segment.endX, segment.endY),
        )
    }
    path.close()
    return path
}
