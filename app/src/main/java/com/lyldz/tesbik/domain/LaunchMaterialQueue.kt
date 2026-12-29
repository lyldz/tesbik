package com.lyldz.tesbik.domain

import com.lyldz.tesbik.data.BeadMaterial

/**
 * FIFO of material tags captured for forward (+1) bead launches. Negative
 * undo count events never consume a tag, so a backward bead cannot shift a
 * pending forward bead onto the wrong material.
 */
class LaunchMaterialQueue {
    private val materials = ArrayDeque<BeadMaterial>()

    val size: Int
        get() = materials.size

    fun enqueue(material: BeadMaterial) {
        materials.addLast(material)
    }

    fun clear() {
        materials.clear()
    }

    fun materialForDelta(delta: Int, fallback: BeadMaterial): BeadMaterial {
        if (delta > 0) {
            return materials.removeFirstOrNull() ?: fallback
        }
        return fallback
    }
}
