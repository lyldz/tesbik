package com.lyldz.tesbik.ui.canvas

import com.lyldz.tesbik.data.BeadMaterial

/**
 * Craftsmanship / silhouette family of a 33/66 divider disk (durak). Each
 * material gets its own family so dividers stay distinguishable even in
 * grayscale, not only by their durak palette stops.
 */
enum class DividerCraftStyle {
    REEDED_COIN,
    STEPPED_COLLAR,
    TWIN_RING,
    BEADED_ROSETTE,
    FACETED_BAND,
    BRUSHED_FLAT,
    SCALLOPED_PUL,
    ENGRAVED_DIAMOND,
}

/**
 * Pure geometry and ornament spec for one material's divider disk. Ratios are
 * in bead diameters (`rxRatio` is the half-width, `ryRatio` the half-height).
 *
 * The engine opens `TesbihPhysicsEngine.DURAK_SEAM_EXTRA_D` (0.40 D) between
 * the two adjacent beads and seats the disk on the seam centre. Keeping
 * `ryRatio <= 0.13f` guarantees at least `(0.40 - 2 * 0.13) / 2 = 0.07 D`
 * clearance above and below every disk.
 */
data class DividerStyle(
    val material: BeadMaterial,
    val rxRatio: Float,
    val ryRatio: Float,
    val craft: DividerCraftStyle,
    val ornamentCount: Int,
) {
    /** Full visible disk width in bead diameters; always well below 1.0 D. */
    val widthRatio: Float get() = rxRatio * 2f

    /** Full visible disk height in bead diameters. */
    val heightRatio: Float get() = ryRatio * 2f
}

/**
 * Exhaustive per-material divider specs. Every material deliberately differs
 * in size and craftsmanship family while respecting the seam clearance budget.
 */
object DividerStyles {

    val KEHRIBAR = DividerStyle(
        material = BeadMaterial.KEHRIBAR,
        rxRatio = 0.42f,
        ryRatio = 0.110f,
        craft = DividerCraftStyle.REEDED_COIN,
        ornamentCount = 12,
    )
    val ATES_KEHRIBAR = DividerStyle(
        material = BeadMaterial.ATES_KEHRIBAR,
        rxRatio = 0.38f,
        ryRatio = 0.095f,
        craft = DividerCraftStyle.ENGRAVED_DIAMOND,
        ornamentCount = 8,
    )
    val INCI = DividerStyle(
        material = BeadMaterial.INCI,
        rxRatio = 0.40f,
        ryRatio = 0.125f,
        craft = DividerCraftStyle.BEADED_ROSETTE,
        ornamentCount = 14,
    )
    val OLTU = DividerStyle(
        material = BeadMaterial.OLTU,
        rxRatio = 0.36f,
        ryRatio = 0.105f,
        craft = DividerCraftStyle.FACETED_BAND,
        ornamentCount = 6,
    )
    val KUKA = DividerStyle(
        material = BeadMaterial.KUKA,
        rxRatio = 0.44f,
        ryRatio = 0.115f,
        craft = DividerCraftStyle.BRUSHED_FLAT,
        ornamentCount = 9,
    )
    val ABANOZ = DividerStyle(
        material = BeadMaterial.ABANOZ,
        rxRatio = 0.33f,
        ryRatio = 0.090f,
        craft = DividerCraftStyle.STEPPED_COLLAR,
        ornamentCount = 3,
    )
    val YESIM = DividerStyle(
        material = BeadMaterial.YESIM,
        rxRatio = 0.39f,
        ryRatio = 0.120f,
        craft = DividerCraftStyle.SCALLOPED_PUL,
        ornamentCount = 12,
    )
    val FIRUZE = DividerStyle(
        material = BeadMaterial.FIRUZE,
        rxRatio = 0.29f,
        ryRatio = 0.100f,
        craft = DividerCraftStyle.TWIN_RING,
        ornamentCount = 2,
    )

    private val ALL: List<DividerStyle> = listOf(
        KEHRIBAR,
        ATES_KEHRIBAR,
        INCI,
        OLTU,
        KUKA,
        ABANOZ,
        YESIM,
        FIRUZE,
    )

    /** Returns the immutable divider spec for [material] (exhaustive `when`). */
    fun styleFor(material: BeadMaterial): DividerStyle = when (material) {
        BeadMaterial.KEHRIBAR -> KEHRIBAR
        BeadMaterial.ATES_KEHRIBAR -> ATES_KEHRIBAR
        BeadMaterial.INCI -> INCI
        BeadMaterial.OLTU -> OLTU
        BeadMaterial.KUKA -> KUKA
        BeadMaterial.ABANOZ -> ABANOZ
        BeadMaterial.YESIM -> YESIM
        BeadMaterial.FIRUZE -> FIRUZE
    }

    /** All eight specs in material order (used by geometry invariant tests). */
    fun allStyles(): List<DividerStyle> = ALL
}
