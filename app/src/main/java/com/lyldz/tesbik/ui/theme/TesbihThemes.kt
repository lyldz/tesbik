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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.lyldz.tesbik.data.BeadMaterial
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
)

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
)

/** Returns the immutable palette for [material]. */
fun paletteFor(material: BeadMaterial): TesbihPalette = when (material) {
    BeadMaterial.KEHRIBAR -> KehribarPalette
    BeadMaterial.INCI -> InciPalette
    BeadMaterial.OLTU -> OltuPalette
    BeadMaterial.KUKA -> KukaPalette
    BeadMaterial.YESIM -> YesimPalette
}

/** Ordered material list used by the settings sheet. */
val TesbihMaterialOrder: List<BeadMaterial> = listOf(
    BeadMaterial.KEHRIBAR,
    BeadMaterial.INCI,
    BeadMaterial.OLTU,
    BeadMaterial.KUKA,
    BeadMaterial.YESIM,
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
fun TesbihTheme(material: BeadMaterial, content: @Composable () -> Unit) {
    val palette = remember(material) { paletteFor(material) }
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
) {
    val palette = remember(material) { paletteFor(material) }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val r = min(w, h) * 0.42f
        if (r <= 0f) return@Canvas
        val cx = w * 0.5f
        val cy = h * 0.5f
        // soft drop shadow
        drawCircle(
            brush = Brush.radialGradient(
                0f to Color.Black.copy(alpha = 0.55f),
                0.6f to Color.Black.copy(alpha = 0.24f),
                1f to Color.Transparent,
                center = Offset(cx + r * 0.12f, cy + r * 0.20f),
                radius = r * 1.28f,
            ),
            radius = r * 1.28f,
            center = Offset(cx + r * 0.12f, cy + r * 0.20f),
        )
        val oval = Path().apply { addOval(Rect(cx - r, cy - r, cx + r, cy + r)) }
        clipPath(oval) {
            drawCircle(
                brush = Brush.radialGradient(
                    0.00f to palette.beadHighlight,
                    0.22f to palette.beadLight,
                    0.50f to palette.beadMid,
                    0.80f to palette.beadCore,
                    1.00f to palette.beadDeep,
                    center = Offset(cx - r * 0.36f, cy - r * 0.42f),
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
                    center = Offset(cx - r * 0.34f, cy - r * 0.44f),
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
                    center = Offset(cx + r * 0.48f, cy + r * 0.50f),
                    radius = r * 0.66f,
                ),
                radius = r * 0.66f,
                center = Offset(cx + r * 0.48f, cy + r * 0.50f),
            )
        }
    }
}
