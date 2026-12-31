package com.lyldz.tesbik.ui.theme

import android.animation.ValueAnimator
import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.lyldz.tesbik.data.BeadCut
import com.lyldz.tesbik.data.BeadMaterial
import com.lyldz.tesbik.domain.WearMarkWeights
import com.lyldz.tesbik.domain.WearMotif
import com.lyldz.tesbik.ui.canvas.BeadCutGeometry
import com.lyldz.tesbik.ui.canvas.buildBeadCutPath
import kotlin.math.min

/**
 * Material-specific palette for one tesbih theme. Every text colour has been
 * checked against its own surfaces for WCAG AA (>= 4.5:1); the weakest pair
 * in the app is 5.74:1 (KUKA accent on raised surface). No translucent grey
 * helper text is used anywhere.
 */
@Immutable
data class TesbihPalette(
    val material: BeadMaterial,
    // Backdrop
    val backgroundTop: Color,
    val background: Color,
    val backgroundBottom: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val outline: Color,
    val outlineStrong: Color,
    // Content
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val onAccent: Color,
    val danger: Color,
    // Bead (procedural 3D)
    val beadSpecular: Color,
    val beadHighlight: Color,
    val beadLight: Color,
    val beadMid: Color,
    val beadCore: Color,
    val beadDeep: Color,
    val beadRim: Color,
    val beadShadow: Color,
    val beadVein: Color,
    val beadVeinLight: Color,
    val beadToneWarm: Color,
    val beadToneCool: Color,
    val veinStrength: Float,
    val specularStrength: Float,
    // Silk thread
    val threadBase: Color,
    val threadHighlight: Color,
    val threadShadow: Color,
    // Metallic durak ring
    val durakDark: Color,
    val durakBase: Color,
    val durakLight: Color,
    val durakGroove: Color,
    // Bottom sheet scrim
    val scrim: Color = Color(0xFF000000),
    // Directional atmosphere: deep shadow on the control side, material-tinted
    // light bloom on the strand side. Never used behind body text directly.
    val atmosphereShadow: Color = Color(0xFF040302),
    val atmosphereGlow: Color = Color(0xFFFFC27A),
) {
    /** True only for the pure-black OLED variant produced by [withOledBlack]. */
    val oledBlack: Boolean
        get() = backgroundTop == Color.Black &&
            background == Color.Black &&
            backgroundBottom == Color.Black &&
            surface == Color.Black &&
            surfaceRaised == Color.Black &&
            scrim == Color.Black &&
            atmosphereShadow == Color.Black

    /**
     * Pure OLED transformation: every backdrop/surface/scrim becomes #000000
     * while text, accent, outlines, beads, thread, durak and strengths are
     * preserved exactly.
     */
    fun withOledBlack(): TesbihPalette = oledBlackPalette()
}

private fun TesbihPalette.oledBlackPalette(): TesbihPalette = copy(
    backgroundTop = Color.Black,
    background = Color.Black,
    backgroundBottom = Color.Black,
    surface = Color.Black,
    surfaceRaised = Color.Black,
    scrim = Color.Black,
    atmosphereShadow = Color.Black,
)

/** Top-level alias so callers can use either `palette.withOledBlack()` or import it. */
@Suppress("EXTENSION_SHADOWED_BY_MEMBER")
fun TesbihPalette.withOledBlack(): TesbihPalette = oledBlackPalette()

// 1) Sıkma Kehribar — warm honey/cognac amber on a deep walnut/anthracite backdrop.
private val KehribarPalette = TesbihPalette(
    material = BeadMaterial.KEHRIBAR,
    backgroundTop = Color(0xFF1E1712),
    background = Color(0xFF17120E),
    backgroundBottom = Color(0xFF0F0B08),
    surface = Color(0xFF241C15),
    surfaceRaised = Color(0xFF2D231A),
    outline = Color(0xFF5A4634),
    outlineStrong = Color(0xFF8A6F54),
    textPrimary = Color(0xFFF8EFE1),
    textSecondary = Color(0xFFDCC9AD),
    accent = Color(0xFFF2B44C),
    onAccent = Color(0xFF1B1206),
    danger = Color(0xFFFF9A85),
    beadSpecular = Color(0xFFFFF3D6),
    beadHighlight = Color(0xFFF7B85C),
    beadLight = Color(0xFFDE8A30),
    beadMid = Color(0xFFB65E18),
    beadCore = Color(0xFF843B0C),
    beadDeep = Color(0xFF4E1E05),
    beadRim = Color(0xFFF0A24A),
    beadShadow = Color(0xFF2A0F03),
    beadVein = Color(0xFF6E2C08),
    beadVeinLight = Color(0xFFF0B060),
    beadToneWarm = Color(0xFFFFC46E),
    beadToneCool = Color(0xFF5A2A10),
    veinStrength = 0.95f,
    specularStrength = 0.92f,
    threadBase = Color(0xFFD6A45A),
    threadHighlight = Color(0xFFFFEEC6),
    threadShadow = Color(0xFF6E4A1C),
    durakDark = Color(0xFF7C5218),
    durakBase = Color(0xFFD9A646),
    durakLight = Color(0xFFFFE3A6),
    durakGroove = Color(0xFF4A300B),
    scrim = Color(0xFF050302),
    atmosphereShadow = Color(0xFF040201),
    atmosphereGlow = Color(0xFFFFB65C),
)

// 2) Doğal İnci — warm ivory pearl on a deep ebony backdrop with warm gold durak.
private val InciPalette = TesbihPalette(
    material = BeadMaterial.INCI,
    backgroundTop = Color(0xFF1A1816),
    background = Color(0xFF121110),
    backgroundBottom = Color(0xFF0B0A09),
    surface = Color(0xFF23201D),
    surfaceRaised = Color(0xFF2C2824),
    outline = Color(0xFF5C554C),
    outlineStrong = Color(0xFF8A7F70),
    textPrimary = Color(0xFFFBF5E9),
    textSecondary = Color(0xFFE0D5C0),
    accent = Color(0xFFEBC57E),
    onAccent = Color(0xFF1C1507),
    danger = Color(0xFFFF9C8E),
    beadSpecular = Color(0xFFFFFFFF),
    beadHighlight = Color(0xFFFFF8EA),
    beadLight = Color(0xFFF0E6D2),
    beadMid = Color(0xFFD6C6AA),
    beadCore = Color(0xFFB3A184),
    beadDeep = Color(0xFF7D6D55),
    beadRim = Color(0xFFF7E7C6),
    beadShadow = Color(0xFF3B2F20),
    beadVein = Color(0xFFA8957A),
    beadVeinLight = Color(0xFFFFF8EC),
    beadToneWarm = Color(0xFFFFE0B8),
    beadToneCool = Color(0xFFB7C2CE),
    veinStrength = 0.6f,
    specularStrength = 1f,
    threadBase = Color(0xFFCDB790),
    threadHighlight = Color(0xFFFFF3D8),
    threadShadow = Color(0xFF63523A),
    durakDark = Color(0xFF77541C),
    durakBase = Color(0xFFD8AE58),
    durakLight = Color(0xFFFFE7B2),
    durakGroove = Color(0xFF47320D),
    scrim = Color(0xFF050403),
    atmosphereShadow = Color(0xFF050403),
    atmosphereGlow = Color(0xFFFFDFA0),
)

// 3) Oltu Taşı — glossy jet-black stone on a night-slate backdrop with silver durak.
private val OltuPalette = TesbihPalette(
    material = BeadMaterial.OLTU,
    backgroundTop = Color(0xFF141920),
    background = Color(0xFF0E1116),
    backgroundBottom = Color(0xFF080A0E),
    surface = Color(0xFF1B212A),
    surfaceRaised = Color(0xFF232B36),
    outline = Color(0xFF465262),
    outlineStrong = Color(0xFF6E7E93),
    textPrimary = Color(0xFFF5F8FC),
    textSecondary = Color(0xFFCBD5E2),
    accent = Color(0xFFD2DBE6),
    onAccent = Color(0xFF0E1116),
    danger = Color(0xFFFF9C98),
    beadSpecular = Color(0xFFEAF1FA),
    beadHighlight = Color(0xFF8E9DB4),
    beadLight = Color(0xFF4A5568),
    beadMid = Color(0xFF262D39),
    beadCore = Color(0xFF161A21),
    beadDeep = Color(0xFF0A0C10),
    beadRim = Color(0xFFA9B8CC),
    beadShadow = Color(0xFF000000),
    beadVein = Color(0xFF2B323E),
    beadVeinLight = Color(0xFF8C9CB4),
    beadToneWarm = Color(0xFF6E7787),
    beadToneCool = Color(0xFF28303D),
    veinStrength = 0.45f,
    specularStrength = 1f,
    threadBase = Color(0xFFAEBAC9),
    threadHighlight = Color(0xFFF2F6FB),
    threadShadow = Color(0xFF495363),
    durakDark = Color(0xFF5E6978),
    durakBase = Color(0xFFBCC6D3),
    durakLight = Color(0xFFF5F9FD),
    durakGroove = Color(0xFF343C47),
    scrim = Color(0xFF020305),
    atmosphereShadow = Color(0xFF020305),
    atmosphereGlow = Color(0xFFBED0E6),
)

// 4) Kuka Ağacı — warm chestnut wood grain on a deep juniper backdrop with bronze durak.
private val KukaPalette = TesbihPalette(
    material = BeadMaterial.KUKA,
    backgroundTop = Color(0xFF181F19),
    background = Color(0xFF111512),
    backgroundBottom = Color(0xFF0A0D0B),
    surface = Color(0xFF1E251F),
    surfaceRaised = Color(0xFF273029),
    outline = Color(0xFF4B5B4E),
    outlineStrong = Color(0xFF738574),
    textPrimary = Color(0xFFF5EFE2),
    textSecondary = Color(0xFFD5CCB8),
    accent = Color(0xFFD99C5A),
    onAccent = Color(0xFF1B1107),
    danger = Color(0xFFFF9C87),
    beadSpecular = Color(0xFFFBE3BC),
    beadHighlight = Color(0xFFE0A468),
    beadLight = Color(0xFFC08146),
    beadMid = Color(0xFF96602F),
    beadCore = Color(0xFF6A3F1E),
    beadDeep = Color(0xFF3B2110),
    beadRim = Color(0xFFD9A066),
    beadShadow = Color(0xFF1F1108),
    beadVein = Color(0xFF4A2912),
    beadVeinLight = Color(0xFFD9A268),
    beadToneWarm = Color(0xFFE8B070),
    beadToneCool = Color(0xFF3E2412),
    veinStrength = 1.15f,
    specularStrength = 0.68f,
    threadBase = Color(0xFFB78A57),
    threadHighlight = Color(0xFFF4D8AC),
    threadShadow = Color(0xFF5A3F21),
    durakDark = Color(0xFF69401A),
    durakBase = Color(0xFFB4773C),
    durakLight = Color(0xFFEDC088),
    durakGroove = Color(0xFF40260E),
    scrim = Color(0xFF040503),
    atmosphereShadow = Color(0xFF030402),
    atmosphereGlow = Color(0xFFF0B478),
)

// 5) Zümrüt Yeşim — deep jade green on a dark graphite backdrop with antique gold durak.
private val YesimPalette = TesbihPalette(
    material = BeadMaterial.YESIM,
    backgroundTop = Color(0xFF191D1B),
    background = Color(0xFF121413),
    backgroundBottom = Color(0xFF0A0C0B),
    surface = Color(0xFF202522),
    surfaceRaised = Color(0xFF29302C),
    outline = Color(0xFF46554D),
    outlineStrong = Color(0xFF6F857A),
    textPrimary = Color(0xFFF2F5EE),
    textSecondary = Color(0xFFCFD9CE),
    accent = Color(0xFFD9B46C),
    onAccent = Color(0xFF1A1408),
    danger = Color(0xFFFF9B8A),
    beadSpecular = Color(0xFFD8F7E8),
    beadHighlight = Color(0xFF79D0AA),
    beadLight = Color(0xFF3E9C74),
    beadMid = Color(0xFF1F7152),
    beadCore = Color(0xFF11503A),
    beadDeep = Color(0xFF082E21),
    beadRim = Color(0xFF8FE0B8),
    beadShadow = Color(0xFF03160F),
    beadVein = Color(0xFF0C3C2C),
    beadVeinLight = Color(0xFF5BBE95),
    beadToneWarm = Color(0xFF8AD8B4),
    beadToneCool = Color(0xFF0C3A2B),
    veinStrength = 1.0f,
    specularStrength = 0.86f,
    threadBase = Color(0xFFC2A468),
    threadHighlight = Color(0xFFF6E6BE),
    threadShadow = Color(0xFF60502A),
    durakDark = Color(0xFF735E2C),
    durakBase = Color(0xFFC6A35E),
    durakLight = Color(0xFFF2DCA4),
    durakGroove = Color(0xFF463716),
    scrim = Color(0xFF030403),
    atmosphereShadow = Color(0xFF020403),
    atmosphereGlow = Color(0xFFB8E6C9),
)

// 6) Ateş Kehribar — deep translucent burgundy/red amber on a wine-dark backdrop.
private val AtesKehribarPalette = TesbihPalette(
    material = BeadMaterial.ATES_KEHRIBAR,
    backgroundTop = Color(0xFF221013),
    background = Color(0xFF180B0D),
    backgroundBottom = Color(0xFF0E0507),
    surface = Color(0xFF261416),
    surfaceRaised = Color(0xFF331B1E),
    outline = Color(0xFF623A3C),
    outlineStrong = Color(0xFF956466),
    textPrimary = Color(0xFFFCEEE8),
    textSecondary = Color(0xFFE5C9C0),
    accent = Color(0xFFF6A46F),
    onAccent = Color(0xFF1F0C04),
    danger = Color(0xFFFFA08F),
    beadSpecular = Color(0xFFFFF1E0),
    beadHighlight = Color(0xFFF06A46),
    beadLight = Color(0xFFCC3A30),
    beadMid = Color(0xFF982126),
    beadCore = Color(0xFF64131B),
    beadDeep = Color(0xFF380911),
    beadRim = Color(0xFFF78366),
    beadShadow = Color(0xFF1C0409),
    beadVein = Color(0xFF3C0A11),
    beadVeinLight = Color(0xFFE57A64),
    beadToneWarm = Color(0xFFF49C75),
    beadToneCool = Color(0xFF4B131B),
    veinStrength = 0.86f,
    specularStrength = 1f,
    threadBase = Color(0xFFD0905F),
    threadHighlight = Color(0xFFFFE3C2),
    threadShadow = Color(0xFF64331F),
    durakDark = Color(0xFF713F1B),
    durakBase = Color(0xFFC48A4C),
    durakLight = Color(0xFFF7D3A0),
    durakGroove = Color(0xFF40230D),
    scrim = Color(0xFF060203),
    atmosphereShadow = Color(0xFF050202),
    atmosphereGlow = Color(0xFFFF7750),
)

// 7) Firuze — matte-semi-gloss veined turquoise on a deep teal-slate backdrop.
private val FiruzePalette = TesbihPalette(
    material = BeadMaterial.FIRUZE,
    backgroundTop = Color(0xFF0E1D1F),
    background = Color(0xFF091315),
    backgroundBottom = Color(0xFF050C0E),
    surface = Color(0xFF102123),
    surfaceRaised = Color(0xFF172D2F),
    outline = Color(0xFF396062),
    outlineStrong = Color(0xFF5F9192),
    textPrimary = Color(0xFFF1FBFA),
    textSecondary = Color(0xFFC8E3E0),
    accent = Color(0xFF72E1D4),
    onAccent = Color(0xFF06211E),
    danger = Color(0xFFFFA3A0),
    beadSpecular = Color(0xFFE7FFF9),
    beadHighlight = Color(0xFF66DAD0),
    beadLight = Color(0xFF31ABA5),
    beadMid = Color(0xFF1B7E80),
    beadCore = Color(0xFF10575D),
    beadDeep = Color(0xFF07323A),
    beadRim = Color(0xFF86E7DE),
    beadShadow = Color(0xFF021A1F),
    beadVein = Color(0xFF0B3B41),
    beadVeinLight = Color(0xFFA1EDE5),
    beadToneWarm = Color(0xFF8FD9CC),
    beadToneCool = Color(0xFF0C3E45),
    veinStrength = 1.12f,
    specularStrength = 0.56f,
    threadBase = Color(0xFF8FB8B3),
    threadHighlight = Color(0xFFE8FFFC),
    threadShadow = Color(0xFF3C5F5C),
    durakDark = Color(0xFF4C5E60),
    durakBase = Color(0xFFA2BCBC),
    durakLight = Color(0xFFEAFBF9),
    durakGroove = Color(0xFF2B3C3E),
    scrim = Color(0xFF020607),
    atmosphereShadow = Color(0xFF020607),
    atmosphereGlow = Color(0xFF80E3D8),
)

// 8) Abanoz Ağacı — near-black matte ebony wood on a warm charcoal backdrop;
//    clearly darker and less glossy than Kuka.
private val AbanozPalette = TesbihPalette(
    material = BeadMaterial.ABANOZ,
    backgroundTop = Color(0xFF171413),
    background = Color(0xFF100E0D),
    backgroundBottom = Color(0xFF080706),
    surface = Color(0xFF1B1715),
    surfaceRaised = Color(0xFF25201D),
    outline = Color(0xFF4E453F),
    outlineStrong = Color(0xFF7E7065),
    textPrimary = Color(0xFFF5F0EA),
    textSecondary = Color(0xFFD8CEC4),
    accent = Color(0xFFC9A36D),
    onAccent = Color(0xFF171007),
    danger = Color(0xFFFFA08E),
    beadSpecular = Color(0xFFCBBFAE),
    beadHighlight = Color(0xFF6E5A49),
    beadLight = Color(0xFF4B3A2E),
    beadMid = Color(0xFF30251E),
    beadCore = Color(0xFF1E1713),
    beadDeep = Color(0xFF100C0A),
    beadRim = Color(0xFF7D6855),
    beadShadow = Color(0xFF050403),
    beadVein = Color(0xFF140F0C),
    beadVeinLight = Color(0xFF6E5645),
    beadToneWarm = Color(0xFF6D5441),
    beadToneCool = Color(0xFF1B1411),
    veinStrength = 1.38f,
    specularStrength = 0.28f,
    threadBase = Color(0xFFA88B6A),
    threadHighlight = Color(0xFFEBD9BD),
    threadShadow = Color(0xFF4A3A2A),
    durakDark = Color(0xFF5C482F),
    durakBase = Color(0xFFAA8D60),
    durakLight = Color(0xFFE6D1A8),
    durakGroove = Color(0xFF362817),
    scrim = Color(0xFF030202),
    atmosphereShadow = Color(0xFF030202),
    atmosphereGlow = Color(0xFFC8A87D),
)

/** Returns the immutable palette for [material], optionally transformed to pure OLED black. */
fun paletteFor(material: BeadMaterial, oledBlack: Boolean = false): TesbihPalette {
    val base = when (material) {
        BeadMaterial.KEHRIBAR -> KehribarPalette
        BeadMaterial.INCI -> InciPalette
        BeadMaterial.OLTU -> OltuPalette
        BeadMaterial.KUKA -> KukaPalette
        BeadMaterial.YESIM -> YesimPalette
        BeadMaterial.ATES_KEHRIBAR -> AtesKehribarPalette
        BeadMaterial.FIRUZE -> FiruzePalette
        BeadMaterial.ABANOZ -> AbanozPalette
    }
    return if (oledBlack) base.withOledBlack() else base
}

/**
 * Explicit material wear recipe used by the bead canvas. Every surface has
 * its own dullness, colour deepening/shift, edge wear emphasis, mark-family
 * weights and grayscale-distinct [motif].
 */
@Immutable
data class WearProfile(
    val material: BeadMaterial,
    val motif: WearMotif,
    val dullness: Float,
    val darken: Float,
    val colorShift: Float,
    val edgeWear: Float,
    val scratchWeight: Float,
    val chipWeight: Float,
    val flakeWeight: Float,
    val peelWeight: Float,
    val crackWeight: Float,
    val stainWeight: Float,
    val matteColor: Color,
    val patinaColor: Color,
    val deepenColor: Color,
    val edgeTint: Color,
    val scratchColor: Color,
    val crackColor: Color,
    val chipColor: Color,
    val flakeColor: Color,
    val peelColor: Color,
    val stainColor: Color,
    val summary: String,
) {
    val markWeights: WearMarkWeights
        get() = WearMarkWeights(
            scratch = scratchWeight,
            chip = chipWeight,
            flake = flakeWeight,
            peel = peelWeight,
            crack = crackWeight,
            stain = stainWeight,
        )
}

// 1) Sıkma Kehribar: polish loss -> matte, fine curved scratch web, rounded
//    darkened edges, deepening cognac colour and sparse hairline cracks.
//    Deliberately no chipping/flaking/peeling weights.
private val KehribarWearProfile = WearProfile(
    material = BeadMaterial.KEHRIBAR,
    motif = WearMotif.AMBER_SCRATCH_HAZE,
    dullness = 0.85f,
    darken = 0.65f,
    colorShift = 0.45f,
    edgeWear = 0.55f,
    scratchWeight = 0.52f,
    chipWeight = 0f,
    flakeWeight = 0f,
    peelWeight = 0f,
    crackWeight = 0.16f,
    stainWeight = 0.32f,
    matteColor = Color(0xFFB58A55),
    patinaColor = Color(0xFF8A4A16),
    deepenColor = Color(0xFF3E1905),
    edgeTint = Color(0xFF6E3C12),
    scratchColor = Color(0xFFF3C987),
    crackColor = Color(0xFF2A1002),
    chipColor = Color(0xFF4E2408),
    flakeColor = Color(0xFFE8C48F),
    peelColor = Color(0xFF7A4A20),
    stainColor = Color(0xFF5A2A0C),
    summary = "Cila kaybı, matlaşma, ince çizik ağı, kenarlarda yuvarlanma, koyulaşma, ince çatlaklar; dökülme yok.",
)

// 2) Doğal İnci: gloss loss, nacre flakes peeling off, whitish edge abrasion
//    and matte yellowish staining.
private val InciWearProfile = WearProfile(
    material = BeadMaterial.INCI,
    motif = WearMotif.NACRE_FLAKE,
    dullness = 0.72f,
    darken = 0.18f,
    colorShift = 0.72f,
    edgeWear = 0.82f,
    scratchWeight = 0.12f,
    chipWeight = 0.10f,
    flakeWeight = 0.56f,
    peelWeight = 0f,
    crackWeight = 0f,
    stainWeight = 0.22f,
    matteColor = Color(0xFFD8CBB2),
    patinaColor = Color(0xFFE3D2A4),
    deepenColor = Color(0xFFB8A57C),
    edgeTint = Color(0xFFFFFDF4),
    scratchColor = Color(0xFF8E816C),
    crackColor = Color(0xFF8C7A5C),
    chipColor = Color(0xFFC9B993),
    flakeColor = Color(0xFFFFFCF2),
    peelColor = Color(0xFFE8D9B4),
    stainColor = Color(0xFFD8BE79),
    summary = "Parlaklık azalması, sedef pul pul kalkması/dökülmesi, kenarlarda beyazımsı aşınma, mat sarımtırak lekeler.",
)

// 3) Oltu Taşı: soft stone with the strongest edge damage — dust/matte grey-
//    green patches, rim nicks/chips and patchy gloss loss.
private val OltuWearProfile = WearProfile(
    material = BeadMaterial.OLTU,
    motif = WearMotif.STONE_CHIP,
    dullness = 0.78f,
    darken = 0.25f,
    colorShift = 0.70f,
    edgeWear = 1.0f,
    scratchWeight = 0.10f,
    chipWeight = 0.55f,
    flakeWeight = 0f,
    peelWeight = 0f,
    crackWeight = 0.07f,
    stainWeight = 0.28f,
    matteColor = Color(0xFF7E8A80),
    patinaColor = Color(0xFF5E6B60),
    deepenColor = Color(0xFF202824),
    edgeTint = Color(0xFF9BA79C),
    scratchColor = Color(0xFFB9C4BC),
    crackColor = Color(0xFF0B100E),
    chipColor = Color(0xFF323D36),
    flakeColor = Color(0xFF8E9A91),
    peelColor = Color(0xFF4A554E),
    stainColor = Color(0xFF6F7C70),
    summary = "Tozlanma, mat gri-yeşil lekeler, kenarlarda çentik ve küçük kırılmalar, yer yer parlaklık kaybı.",
)

// 4) Kuka Ağacı: opened grain, long longitudinal splits/fibres, mat brown
//    peeling patches and friction grooves.
private val KukaWearProfile = WearProfile(
    material = BeadMaterial.KUKA,
    motif = WearMotif.WOOD_GRAIN_SPLIT,
    dullness = 0.88f,
    darken = 0.35f,
    colorShift = 0.50f,
    edgeWear = 0.58f,
    scratchWeight = 0.18f,
    chipWeight = 0f,
    flakeWeight = 0f,
    peelWeight = 0.28f,
    crackWeight = 0.42f,
    stainWeight = 0.12f,
    matteColor = Color(0xFF9A7A58),
    patinaColor = Color(0xFF7A5534),
    deepenColor = Color(0xFF3A2210),
    edgeTint = Color(0xFFC49563),
    scratchColor = Color(0xFF3A1F0C),
    crackColor = Color(0xFF1E0F05),
    chipColor = Color(0xFF3E2412),
    flakeColor = Color(0xFFB4875A),
    peelColor = Color(0xFF8C633E),
    stainColor = Color(0xFF5E3D20),
    summary = "Damarların açılması, lif lif ayrılma ve ince çatlaklar, mat kahverengi soyulma/dökülme, oyuk ve sürtünme izleri.",
)

// 5) Zümrüt Yeşim: loss of the greasy shine, straight needle/network scratches,
//    small nicks and light edge whitening.
private val YesimWearProfile = WearProfile(
    material = BeadMaterial.YESIM,
    motif = WearMotif.JADE_NEEDLE,
    dullness = 0.70f,
    darken = 0.15f,
    colorShift = 0.22f,
    edgeWear = 0.72f,
    scratchWeight = 0.58f,
    chipWeight = 0.22f,
    flakeWeight = 0f,
    peelWeight = 0f,
    crackWeight = 0.13f,
    stainWeight = 0.07f,
    matteColor = Color(0xFF6FA98E),
    patinaColor = Color(0xFF4E8B72),
    deepenColor = Color(0xFF0A3527),
    edgeTint = Color(0xFFD9EFE2),
    scratchColor = Color(0xFFDDF4E8),
    crackColor = Color(0xFF072A1E),
    chipColor = Color(0xFF0E4634),
    flakeColor = Color(0xFFBFE6D3),
    peelColor = Color(0xFF2C6A51),
    stainColor = Color(0xFF8AB49F),
    summary = "İğne çizikler ve ağsı çizik deseni, küçük çentikler, yağlı-parlak görüntü kaybı, kenarlarda hafif beyazlama.",
)

// 6) Ateş Kehribar: deep fracture cracks and gloss loss, matte dark-red dust
//    patches and darkened rim; no chipping, flaking or peeling.
private val AtesKehribarWearProfile = WearProfile(
    material = BeadMaterial.ATES_KEHRIBAR,
    motif = WearMotif.FIRED_AMBER_FRACTURE,
    dullness = 0.94f,
    darken = 0.58f,
    colorShift = 0.55f,
    edgeWear = 0.64f,
    scratchWeight = 0.20f,
    chipWeight = 0f,
    flakeWeight = 0f,
    peelWeight = 0f,
    crackWeight = 0.62f,
    stainWeight = 0.18f,
    matteColor = Color(0xFFA85A4C),
    patinaColor = Color(0xFF7A2428),
    deepenColor = Color(0xFF3A0A10),
    edgeTint = Color(0xFF9A3A32),
    scratchColor = Color(0xFFF2A789),
    crackColor = Color(0xFF1A0408),
    chipColor = Color(0xFF4E1418),
    flakeColor = Color(0xFFE0A08A),
    peelColor = Color(0xFF7A2A2A),
    stainColor = Color(0xFF5A1518),
    summary = "Derin çatlaklar ve parlaklık kaybı, yüzeyde mat kırmızı-kahve lekeler ve kenarlarda koyulaşma; dökülme ve çentik yok.",
)

// 7) Firuze: matte dust/stain build-up and the strongest edge abrasion with
//    small rim nicks and faint surface scuffs, losing its semi-gloss sheen.
private val FiruzeWearProfile = WearProfile(
    material = BeadMaterial.FIRUZE,
    motif = WearMotif.TURQUOISE_DUST_EDGE,
    dullness = 0.90f,
    darken = 0.20f,
    colorShift = 0.55f,
    edgeWear = 1.0f,
    scratchWeight = 0.28f,
    chipWeight = 0.10f,
    flakeWeight = 0f,
    peelWeight = 0f,
    crackWeight = 0.08f,
    stainWeight = 0.54f,
    matteColor = Color(0xFF7FA8A0),
    patinaColor = Color(0xFF4E827E),
    deepenColor = Color(0xFF0A343A),
    edgeTint = Color(0xFFB8DCD5),
    scratchColor = Color(0xFFD8F5EF),
    crackColor = Color(0xFF062B31),
    chipColor = Color(0xFF124E54),
    flakeColor = Color(0xFFA8D9D2),
    peelColor = Color(0xFF2A6A6C),
    stainColor = Color(0xFF6E9A92),
    summary = "Mat-toz birikimi, kenarlarda aşınma ve küçük çentikler, yüzeyde soluk turkuaz lekeler, hafif parlaklık kaybı.",
)

// 8) Abanoz Ağacı: tight longitudinal splits/opened grain, mat dark peeling
//    patches and friction marks; no chipping or flaking.
private val AbanozWearProfile = WearProfile(
    material = BeadMaterial.ABANOZ,
    motif = WearMotif.EBONY_TIGHT_SPLIT,
    dullness = 0.96f,
    darken = 0.42f,
    colorShift = 0.38f,
    edgeWear = 0.46f,
    scratchWeight = 0.16f,
    chipWeight = 0f,
    flakeWeight = 0f,
    peelWeight = 0.20f,
    crackWeight = 0.56f,
    stainWeight = 0.08f,
    matteColor = Color(0xFF77665A),
    patinaColor = Color(0xFF4D3B2F),
    deepenColor = Color(0xFF17110D),
    edgeTint = Color(0xFF8A735E),
    scratchColor = Color(0xFF2A1D14),
    crackColor = Color(0xFF0C0705),
    chipColor = Color(0xFF2E2118),
    flakeColor = Color(0xFF9E846A),
    peelColor = Color(0xFF5E4938),
    stainColor = Color(0xFF3E2D21),
    summary = "Sıkı ahşap yarılmaları, ince damar açılmaları, mat koyu soyulma ve sürtünme izleri; çentik ve dökülme yok.",
)

/** Returns the explicit wear recipe for [material]. */
fun wearProfileFor(material: BeadMaterial): WearProfile = when (material) {
    BeadMaterial.KEHRIBAR -> KehribarWearProfile
    BeadMaterial.INCI -> InciWearProfile
    BeadMaterial.OLTU -> OltuWearProfile
    BeadMaterial.KUKA -> KukaWearProfile
    BeadMaterial.YESIM -> YesimWearProfile
    BeadMaterial.ATES_KEHRIBAR -> AtesKehribarWearProfile
    BeadMaterial.FIRUZE -> FiruzeWearProfile
    BeadMaterial.ABANOZ -> AbanozWearProfile
}

/** Ordered material list used by the settings sheet. */
val TesbihMaterialOrder: List<BeadMaterial> = listOf(
    BeadMaterial.KEHRIBAR,
    BeadMaterial.INCI,
    BeadMaterial.OLTU,
    BeadMaterial.KUKA,
    BeadMaterial.YESIM,
    BeadMaterial.ATES_KEHRIBAR,
    BeadMaterial.FIRUZE,
    BeadMaterial.ABANOZ,
)

val LocalTesbihPalette = compositionLocalOf { KehribarPalette }

object TesbihTheme {
    val palette: TesbihPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalTesbihPalette.current
}

/**
 * Minimum type floor for the whole app is 15sp: even the smallest helper text
 * stays legible at arm's length in dim ambient light.
 */
val TesbihTypography: Typography = Typography(
    displayLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 56.sp, lineHeight = 62.sp, letterSpacing = (-1).sp),
    displayMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 44.sp, lineHeight = 50.sp, letterSpacing = (-0.5).sp),
    displaySmall = TextStyle(fontWeight = FontWeight.Bold, fontSize = 36.sp, lineHeight = 42.sp),
    headlineLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 38.sp),
    headlineMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp),
    headlineSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 30.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 19.sp, lineHeight = 26.sp),
    titleSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 24.sp),
    bodyLarge = TextStyle(fontWeight = FontWeight.Normal, fontSize = 18.sp, lineHeight = 26.sp),
    bodyMedium = TextStyle(fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodySmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 21.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp),
)

@Composable
fun TesbihTheme(
    material: BeadMaterial,
    oledBlack: Boolean = false,
    content: @Composable () -> Unit,
) {
    val palette = remember(material, oledBlack) { paletteFor(material, oledBlack) }
    val colorScheme = remember(palette) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            primaryContainer = palette.surfaceRaised,
            onPrimaryContainer = palette.accent,
            secondary = palette.accent,
            onSecondary = palette.onAccent,
            secondaryContainer = palette.surfaceRaised,
            onSecondaryContainer = palette.accent,
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceRaised,
            onSurfaceVariant = palette.textSecondary,
            surfaceContainerLowest = palette.backgroundBottom,
            surfaceContainerLow = palette.background,
            surfaceContainer = palette.surface,
            surfaceContainerHigh = palette.surfaceRaised,
            surfaceContainerHighest = palette.surfaceRaised,
            outline = palette.outlineStrong,
            outlineVariant = palette.outline,
            error = palette.danger,
            onError = palette.onAccent,
            scrim = palette.scrim,
        )
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalTesbihPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = TesbihTypography,
            content = content,
        )
    }
}

/**
 * Reads the system animator duration scale once per composition. Compose's own
 * animate* APIs already honour the scale; this flag lets hand-written GPU
 * effects (counter pulse, press scale) collapse to instant state changes.
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) { readReducedMotion(context) }
}

private fun readReducedMotion(context: Context): Boolean {
    val scale = Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    )
    if (scale == 0f) return true
    return !ValueAnimator.areAnimatorsEnabled()
}

/**
 * Small 3D bead preview used in the material/series chip and the settings
 * material list. Same layered lighting recipe as the main Canvas strand.
 */
@Composable
fun TesbihBeadSwatch(
    material: BeadMaterial,
    modifier: Modifier = Modifier,
    beadCut: BeadCut = BeadCut.KURE,
) {
    val oledBlack = TesbihTheme.palette.oledBlack
    val palette = remember(material, oledBlack) { paletteFor(material, oledBlack) }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val r = min(w, h) * 0.42f
        if (r <= 0f) return@Canvas
        val cx = w * 0.5f
        val cy = h * 0.5f
        val cutScaleX = 0.60f + 0.40f * BeadCutGeometry.widthRatio(beadCut)
        // soft drop shadow
        val shadowRx = r * 1.28f * cutScaleX
        val shadowCenter = Offset(cx + r * 0.12f * cutScaleX, cy + r * 0.20f)
        drawOval(
            brush = Brush.radialGradient(
                0f to Color.Black.copy(alpha = 0.55f),
                0.6f to Color.Black.copy(alpha = 0.24f),
                1f to Color.Transparent,
                center = shadowCenter,
                radius = r * 1.28f,
            ),
            topLeft = Offset(shadowCenter.x - shadowRx, shadowCenter.y - r * 1.28f),
            size = Size(shadowRx * 2f, r * 2.56f),
        )
        val shape = buildBeadCutPath(
            path = Path(),
            cx = cx,
            cy = cy,
            r = r,
            cut = beadCut,
            tiltDeg = 0f,
        )
        clipPath(shape) {
            drawCircle(
                brush = Brush.radialGradient(
                    0.00f to palette.beadHighlight,
                    0.22f to palette.beadLight,
                    0.50f to palette.beadMid,
                    0.80f to palette.beadCore,
                    1.00f to palette.beadDeep,
                    center = Offset(cx - r * 0.36f * cutScaleX, cy - r * 0.42f),
                    radius = r * 1.6f,
                ),
                radius = r,
                center = Offset(cx, cy),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    0f to palette.beadSpecular.copy(alpha = 0.72f * palette.specularStrength),
                    0.4f to palette.beadSpecular.copy(alpha = 0.28f * palette.specularStrength),
                    1f to Color.Transparent,
                    center = Offset(cx - r * 0.34f * cutScaleX, cy - r * 0.44f),
                    radius = r * 0.62f,
                ),
                radius = r,
                center = Offset(cx, cy),
            )
            // soft reflected rim glow on the shadow side (no hard arc)
            drawCircle(
                brush = Brush.radialGradient(
                    0f to palette.beadRim.copy(alpha = 0.32f * palette.specularStrength),
                    0.4f to palette.beadRim.copy(alpha = 0.16f * palette.specularStrength),
                    0.72f to palette.beadRim.copy(alpha = 0.05f * palette.specularStrength),
                    1f to Color.Transparent,
                    center = Offset(cx + r * 0.48f * cutScaleX, cy + r * 0.50f),
                    radius = r * 0.66f,
                ),
                radius = r * 0.66f,
                center = Offset(cx + r * 0.48f, cy + r * 0.50f),
            )
        }
    }
}
