package com.abhiproooo.cosmos.core

/** One sampled point of a stroke. Pressure is 0..1. */
data class StrokePoint(
    val position: Vec3,
    val pressure: Float = 1f,
)

/**
 * Per-stroke appearance. Width is in world units (px at zoom 1).
 *
 * Colour is normally resolved from the stroke's [Material]; [colorArgb] is the
 * base colour used for in-progress strokes and as a fallback.
 */
data class StrokeSettings(
    val width: Float = 8f,
    val colorArgb: Int = 0xFF141414.toInt(),
    /** Width multiplier at zero pressure (0..1). */
    val minPressureScale: Float = 0.2f,
    /** Overall alpha multiplier, used by the brush Strength control. */
    val opacity: Float = 1f,
)

/**
 * A stroke is the authoring unit. It is converted once into a GPU mesh and from
 * then on only deformed, never rebuilt.
 *
 * [closed] is set when a freehand stroke ends near its start, or when a shape
 * tool creates a closed loop. A closed stroke with a fill-enabled material is
 * drawn filled, which is the materials-first colouring path.
 *
 * [fillOnly] marks a fill object created by the Fill tool: it has no outline.
 */
data class Stroke(
    val id: Long,
    val points: List<StrokePoint>,
    val settings: StrokeSettings = StrokeSettings(),
    val materialId: Long = 1L,
    val closed: Boolean = false,
    val fillOnly: Boolean = false,
)
