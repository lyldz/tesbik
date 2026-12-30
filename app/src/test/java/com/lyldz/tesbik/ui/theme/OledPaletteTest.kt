package com.lyldz.tesbik.ui.theme

import androidx.compose.ui.graphics.Color
import com.lyldz.tesbik.data.BeadMaterial
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class OledPaletteTest {

    private fun relativeLuminance(color: Color): Double {
        fun linear(channel: Float): Double {
            val value = channel.toDouble()
            return if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linear(color.red) +
            0.7152 * linear(color.green) +
            0.0722 * linear(color.blue)
    }

    private fun contrastRatio(a: Color, b: Color): Double {
        val la = relativeLuminance(a)
        val lb = relativeLuminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    @Test
    fun oledTransformTurnsBackdropsAndSurfacesPureBlackForEveryMaterial() {
        for (material in BeadMaterial.values()) {
            val base = paletteFor(material, oledBlack = false)
            val oled = paletteFor(material, oledBlack = true)
            assertFalse("base palette must not be flagged OLED for $material", base.oledBlack)
            assertTrue("OLED palette must be flagged OLED for $material", oled.oledBlack)
            val blackFields = listOf(
                "backgroundTop" to oled.backgroundTop,
                "background" to oled.background,
                "backgroundBottom" to oled.backgroundBottom,
                "surface" to oled.surface,
                "surfaceRaised" to oled.surfaceRaised,
                "scrim" to oled.scrim,
                "atmosphereShadow" to oled.atmosphereShadow,
            )
            for ((name, color) in blackFields) {
                assertEquals("$material.$name must be #000000", Color.Black, color)
                assertEquals("$material.$name alpha must be opaque", 1f, color.alpha, 0f)
                assertEquals("$material.$name red must be 0", 0f, color.red, 0f)
                assertEquals("$material.$name green must be 0", 0f, color.green, 0f)
                assertEquals("$material.$name blue must be 0", 0f, color.blue, 0f)
            }
            assertEquals(oled, base.withOledBlack())
            assertEquals(
                oled,
                base.copy(
                    backgroundTop = Color.Black,
                    background = Color.Black,
                    backgroundBottom = Color.Black,
                    surface = Color.Black,
                    surfaceRaised = Color.Black,
                    scrim = Color.Black,
                    atmosphereShadow = Color.Black,
                )
            )
        }
    }

    @Test
    fun oledPreservesAllContentBeadThreadDurakAndStrengthValues() {
        for (material in BeadMaterial.values()) {
            val base = paletteFor(material, oledBlack = false)
            val oled = paletteFor(material, oledBlack = true)
            val preservedColors = listOf(
                "textPrimary" to (base.textPrimary to oled.textPrimary),
                "textSecondary" to (base.textSecondary to oled.textSecondary),
                "accent" to (base.accent to oled.accent),
                "onAccent" to (base.onAccent to oled.onAccent),
                "danger" to (base.danger to oled.danger),
                "outline" to (base.outline to oled.outline),
                "outlineStrong" to (base.outlineStrong to oled.outlineStrong),
                "atmosphereGlow" to (base.atmosphereGlow to oled.atmosphereGlow),
                "beadSpecular" to (base.beadSpecular to oled.beadSpecular),
                "beadHighlight" to (base.beadHighlight to oled.beadHighlight),
                "beadLight" to (base.beadLight to oled.beadLight),
                "beadMid" to (base.beadMid to oled.beadMid),
                "beadCore" to (base.beadCore to oled.beadCore),
                "beadDeep" to (base.beadDeep to oled.beadDeep),
                "beadRim" to (base.beadRim to oled.beadRim),
                "beadShadow" to (base.beadShadow to oled.beadShadow),
                "beadVein" to (base.beadVein to oled.beadVein),
                "beadVeinLight" to (base.beadVeinLight to oled.beadVeinLight),
                "beadToneWarm" to (base.beadToneWarm to oled.beadToneWarm),
                "beadToneCool" to (base.beadToneCool to oled.beadToneCool),
                "threadBase" to (base.threadBase to oled.threadBase),
                "threadHighlight" to (base.threadHighlight to oled.threadHighlight),
                "threadShadow" to (base.threadShadow to oled.threadShadow),
                "durakDark" to (base.durakDark to oled.durakDark),
                "durakBase" to (base.durakBase to oled.durakBase),
                "durakLight" to (base.durakLight to oled.durakLight),
                "durakGroove" to (base.durakGroove to oled.durakGroove),
            )
            for ((name, pair) in preservedColors) {
                assertEquals("$material.$name must be preserved", pair.first, pair.second)
            }
            assertEquals(material, oled.material)
            assertEquals(base.veinStrength, oled.veinStrength, 0f)
            assertEquals(base.specularStrength, oled.specularStrength, 0f)
        }
    }

    @Test
    fun oledTextMeetsWcagAaContrastOnPureBlack() {
        for (material in BeadMaterial.values()) {
            val oled = paletteFor(material, oledBlack = true)
            val primaryContrast = contrastRatio(oled.textPrimary, oled.background)
            val secondaryContrast = contrastRatio(oled.textSecondary, oled.background)
            assertTrue(
                "$material textPrimary contrast $primaryContrast must be >= 4.5",
                primaryContrast >= 4.5
            )
            assertTrue(
                "$material textSecondary contrast $secondaryContrast must be >= 4.5",
                secondaryContrast >= 4.5
            )
            assertTrue(contrastRatio(oled.accent, oled.surface) >= 4.5)
            assertTrue(contrastRatio(oled.outlineStrong, oled.surface) >= 1.5)
        }
    }

    @Test
    fun withOledBlackIsIdempotentAndDefaultsToNonOled() {
        val base = paletteFor(BeadMaterial.KEHRIBAR)
        assertFalse(base.oledBlack)
        val oled = base.withOledBlack()
        assertEquals(oled, oled.withOledBlack())
        assertEquals(paletteFor(BeadMaterial.KEHRIBAR, oledBlack = true), oled)
    }
}
