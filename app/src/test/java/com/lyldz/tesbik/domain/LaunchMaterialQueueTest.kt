package com.lyldz.tesbik.domain

import com.lyldz.tesbik.data.BeadMaterial
import org.junit.Assert.assertEquals
import org.junit.Test

class LaunchMaterialQueueTest {

    @Test
    fun undoAndZeroEventsNeverConsumeForwardLaunchTags() {
        val queue = LaunchMaterialQueue()
        queue.enqueue(BeadMaterial.KEHRIBAR)
        queue.enqueue(BeadMaterial.KUKA)

        // An undo/backward count must not steal the first forward tag.
        assertEquals(
            BeadMaterial.YESIM,
            queue.materialForDelta(-1, BeadMaterial.YESIM)
        )
        assertEquals(2, queue.size)
        assertEquals(
            BeadMaterial.OLTU,
            queue.materialForDelta(0, BeadMaterial.OLTU)
        )
        assertEquals(2, queue.size)

        // Forward counts consume tags in launch order.
        assertEquals(
            BeadMaterial.KEHRIBAR,
            queue.materialForDelta(1, BeadMaterial.YESIM)
        )
        assertEquals(1, queue.size)
        assertEquals(
            BeadMaterial.KUKA,
            queue.materialForDelta(1, BeadMaterial.YESIM)
        )
        assertEquals(0, queue.size)

        // Empty queue falls back to the current material.
        assertEquals(
            BeadMaterial.INCI,
            queue.materialForDelta(1, BeadMaterial.INCI)
        )
        assertEquals(
            BeadMaterial.INCI,
            queue.materialForDelta(-1, BeadMaterial.INCI)
        )
    }

    @Test
    fun clearDropsQueuedTagsOnStateReset() {
        val queue = LaunchMaterialQueue()
        queue.enqueue(BeadMaterial.KEHRIBAR)
        queue.enqueue(BeadMaterial.INCI)
        assertEquals(2, queue.size)
        queue.clear()
        assertEquals(0, queue.size)
        assertEquals(
            BeadMaterial.YESIM,
            queue.materialForDelta(1, BeadMaterial.YESIM)
        )
    }

    @Test
    fun discardFirstConsumesNonCountedImameLaunchTag() {
        val queue = LaunchMaterialQueue()
        queue.enqueue(BeadMaterial.KEHRIBAR)
        queue.enqueue(BeadMaterial.KUKA)
        // The 99 mode imame pass is a forward launch but has delta 0; its tag
        // is dropped so the next real bead still gets its own material.
        queue.discardFirst()
        assertEquals(1, queue.size)
        assertEquals(
            BeadMaterial.KUKA,
            queue.materialForDelta(1, BeadMaterial.YESIM)
        )
        assertEquals(0, queue.size)
        queue.discardFirst()
        assertEquals(0, queue.size)
    }
}
