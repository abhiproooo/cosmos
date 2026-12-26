package com.abhiproooo.cosmos.core

/** Which side of a detected boundary the Fill tool fills (Direction). */
enum class FillDirection(val label: String) {
    NORMAL("Normal"),
    INVERTED("Inverted"),
}

/** Boundary detection method used by the Fill tool. */
enum class FillSolver(val label: String) {
    DELAUNAY("Delaunay"),
    PIXEL("Pixel"),
}

/** Unit of the Delaunay brush Size setting. */
enum class FillUnit(val label: String) {
    VIEW("View"),
    SCENE("Scene"),
}

/** Which strokes supply boundaries for the Fill tool. */
enum class FillBoundary(val label: String) {
    ALL("All"),
    STROKES("Strokes"),
    EDIT_LINES("Edit Lines"),
}

/** Which layers contribute to Fill boundary detection. */
enum class FillLayers(val label: String) {
    VISIBLE("Visible"),
    ACTIVE("Active"),
    ABOVE("Layer Above"),
    BELOW("Layer Below"),
    ALL_ABOVE("All Above"),
    ALL_BELOW("All Below"),
}

/** Gap closure helper line generation mode. */
enum class GapClosureMode(val label: String) {
    RADIUS("Radius"),
    EXTEND("Extend"),
}

/**
 * All Blender 5.3 Fill tool settings, with safe defaults.
 *
 * The tool is stateless in core; EditorState holds the live instance and
 * forwards it to [RegionFill] / boundary collection. Every range is clamped in
 * the with* helpers so callers and UI share one validation source.
 */
data class FillToolSettings(
    val direction: FillDirection = FillDirection.NORMAL,
    /** Delaunay brush size (View pixels or Scene units). */
    val size: Float = 40f,
    val sizeUnit: FillUnit = FillUnit.VIEW,
    /** Pixel solver accuracy: cells across the drawing extent. */
    val precision: Int = 320,
    /** Pixel Dilate/Contract, in pixels (positive grows the fill). */
    val dilateContract: Int = 0,
    /** Pixel boundary thickness multiplier. */
    val thickness: Float = 1f,
    val simplify: Float = 0f,
    val solver: FillSolver = FillSolver.PIXEL,
    val boundary: FillBoundary = FillBoundary.ALL,
    val showLines: Boolean = false,
    val layers: FillLayers = FillLayers.ACTIVE,
    val ignoreTransparent: Boolean = false,
    val ignoreTransparentThreshold: Float = 0.05f,
    val limitToViewport: Boolean = false,
    val autoRemoveFillGuides: Boolean = false,
    val internalGaps: Boolean = false,
    val detectionFactor: Float = 1f,
    val gapSize: Float = 10f,
    val gapMode: GapClosureMode = GapClosureMode.RADIUS,
    val showGapAids: Boolean = false,
    val strokesCollision: Boolean = true,
) {
    fun withDirection(value: FillDirection) = copy(direction = value)
    fun withSolver(value: FillSolver) = copy(solver = value)
    fun withSize(value: Float) = copy(size = value.coerceIn(1f, 2000f))
    fun withPrecision(value: Int) = copy(precision = value.coerceIn(64, 1024))
    fun withDilateContract(value: Int) = copy(dilateContract = value.coerceIn(-20, 20))
    fun withThickness(value: Float) = copy(thickness = value.coerceIn(0.1f, 10f))
    fun withSimplify(value: Float) = copy(simplify = value.coerceIn(0f, 1f))
    fun withGapSize(value: Float) = copy(gapSize = value.coerceIn(0f, 500f))
    fun withDetectionFactor(value: Float) = copy(detectionFactor = value.coerceIn(0.1f, 4f))
    fun withIgnoreTransparentThreshold(value: Float) =
        copy(ignoreTransparentThreshold = value.coerceIn(0f, 1f))
}

/** Options consumed by [RegionFill] region solving. */
data class RegionFillOptions(
    val precision: Int = 320,
    val gap: Float = 0f,
    val inverted: Boolean = false,
    val thickness: Float = 1f,
    val dilateContract: Int = 0,
    val gapMode: GapClosureMode = GapClosureMode.RADIUS,
    val detectionFactor: Float = 1f,
    val internalGaps: Boolean = false,
    val strokesCollision: Boolean = true,
    val simplify: Float = 0f,
    /** Selected solver. Pixel rasterises; Delaunay uses geometric planar faces. */
    val solver: FillSolver = FillSolver.PIXEL,
    /** Remove internal boundaries between adjacent flooded regions so drag fill is one shape. */
    val mergeSeeds: Boolean = false,
    /** Inverted fills start from the raster border; set false for Delaunay-style seed fill. */
    val borderFloodForInverted: Boolean = true,
) {
    companion object {
        fun from(settings: FillToolSettings) = RegionFillOptions(
            precision = settings.precision,
            gap = settings.gapSize,
            inverted = settings.direction == FillDirection.INVERTED,
            thickness = settings.thickness,
            dilateContract = settings.dilateContract,
            gapMode = settings.gapMode,
            detectionFactor = settings.detectionFactor,
            internalGaps = settings.internalGaps,
            strokesCollision = settings.strokesCollision,
            simplify = settings.simplify,
            solver = settings.solver,
        )
    }
}
