package com.lyldz.tesbik.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomZikirIdDeduplicationTest {

    private fun custom(
        id: String,
        name: String,
        arabic: String = "",
        defaultTarget: Int? = null
    ) = ZikirItem(
        id = id,
        name = name,
        arabic = arabic,
        defaultTarget = defaultTarget,
        isCustom = true
    )

    @Test
    fun minimalPresetCollisionCounterexampleIsRenamed() {
        val stored = TesbihStoredState(
            customZikirs = listOf(custom(id = "estagfirullah", name = "Ali"))
        )

        val all = resolveStoredZikirs(stored)

        assertEquals(7, all.size)
        assertEquals(7, all.map { it.id }.toSet().size)
        assertEquals(TesbihPresets.PRESETS, all.take(6))

        val preset = all.single { it.id == "estagfirullah" }
        assertFalse(preset.isCustom)
        assertEquals("Estağfirullah", preset.name)

        val renamed = all.single { it.name == "Ali" }
        assertEquals("estagfirullah_1", renamed.id)
        assertEquals("", renamed.arabic)
        assertNull(renamed.defaultTarget)
        assertTrue(renamed.isCustom)
    }

    @Test
    fun multipleCollisionsProduceDeterministicUniqueIds() {
        val items = listOf(
            custom(id = "estagfirullah", name = "Birincil"),
            custom(id = "estagfirullah", name = "İkincil"),
            custom(id = "estagfirullah_1", name = "Önceden Sonlu")
        )

        val deduped = deduplicateCustomZikirs(items)

        assertEquals(
            listOf("estagfirullah_1", "estagfirullah_2", "estagfirullah_1_1"),
            deduped.map { it.id }
        )
        assertEquals(3, deduped.map { it.id }.toSet().size)

        val all = mergeZikirsWithPresets(items)
        assertEquals(9, all.size)
        assertEquals(9, all.map { it.id }.toSet().size)
        assertEquals(TesbihPresets.PRESETS, all.take(6))

        // Deduplication is idempotent once IDs are unique.
        assertEquals(deduped, deduplicateCustomZikirs(deduped))
    }

    @Test
    fun collisionsWithEveryPresetIdAreResolved() {
        val presetIds = TesbihPresets.PRESETS.map { it.id }
        assertEquals(6, presetIds.toSet().size)

        val customs = TesbihPresets.PRESETS.mapIndexed { index, preset ->
            custom(
                id = preset.id,
                name = "Özel ${preset.name}",
                arabic = "ذ ${preset.arabic}",
                defaultTarget = 10 + index
            )
        }

        val all = mergeZikirsWithPresets(customs)

        assertEquals(12, all.size)
        assertEquals(12, all.map { it.id }.toSet().size)
        assertEquals(TesbihPresets.PRESETS, all.take(6))
        for (preset in TesbihPresets.PRESETS) {
            val resolvedPreset = all.single { it.id == preset.id }
            assertFalse(resolvedPreset.isCustom)
            assertEquals(preset, resolvedPreset)
            val renamed = all.single { it.name == "Özel ${preset.name}" }
            assertEquals("${preset.id}_1", renamed.id)
            assertTrue(renamed.isCustom)
        }
    }

    @Test
    fun storedStateMergeIgnoresNonCustomContaminationAndPreservesFields() {
        val stored = TesbihStoredState(
            activeZikirId = "estagfirullah_1",
            customZikirs = listOf(
                ZikirItem(
                    id = "estagfirullah",
                    name = "Sahte hazır",
                    arabic = "",
                    defaultTarget = 99,
                    isCustom = false
                ),
                custom(
                    id = "estagfirullah",
                    name = "Özel Ali",
                    arabic = "علي",
                    defaultTarget = 33
                ),
                custom(
                    id = "ozel_ok",
                    name = "Normal",
                    arabic = "ذكر",
                    defaultTarget = null
                )
            )
        )

        val all = resolveStoredZikirs(stored)

        assertEquals(8, all.size)
        assertEquals(8, all.map { it.id }.toSet().size)
        assertEquals(TesbihPresets.PRESETS, all.take(6))
        assertFalse(all.any { it.name == "Sahte hazır" })

        val alias = all.single { it.name == "Özel Ali" }
        assertEquals("estagfirullah_1", alias.id)
        assertEquals("علي", alias.arabic)
        assertEquals(33, alias.defaultTarget)
        assertTrue(alias.isCustom)

        val normal = all.single { it.name == "Normal" }
        assertEquals("ozel_ok", normal.id)
        assertEquals("ذكر", normal.arabic)
        assertNull(normal.defaultTarget)
        assertTrue(normal.isCustom)

        // A stored active id resolves consistently in the merged list.
        val active = all.firstOrNull { it.id == stored.activeZikirId } ?: all.first()
        assertEquals("Özel Ali", active.name)
    }

    @Test
    fun blankIdsGetStableFallbacksAndNonCollidingIdsStayUnchanged() {
        val normal = custom(
            id = "ozel_anlamli_id",
            name = "Anlamlı",
            arabic = "معنى",
            defaultTarget = 40
        )
        val blank = custom(id = "", name = "Boş")
        val whitespace = custom(id = "   ", name = "Boşluk")

        val deduped = deduplicateCustomZikirs(listOf(normal, blank, whitespace))

        assertEquals(3, deduped.size)
        assertEquals(3, deduped.map { it.id }.toSet().size)
        assertEquals(normal, deduped[0])
        assertEquals("custom_${"Boş".hashCode()}_1", deduped[1].id)
        assertEquals("Boş", deduped[1].name)
        assertEquals("custom_${"Boşluk".hashCode()}_2", deduped[2].id)
        assertEquals("Boşluk", deduped[2].name)
        assertTrue(deduped.all { it.id.isNotBlank() })
        assertTrue(deduped.all { it.isCustom })
    }
}
