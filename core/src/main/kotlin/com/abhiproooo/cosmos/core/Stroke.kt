package com.abhiproooo.cosmos.core

/** One sampled point of a stroke. Pressure is 0..1. */
data class StrokePoint(
    val position: Vec3,
    val pressure: Float = 1f,
)

/** Per-stroke appearance. Width is in world units (px at zoom 1). */
data class StrokeSettings(
    val width: Float = 8f,
    val colorArgb: Int = 0xFF1A1A1A.toInt(),
    /** Width multiplier at zero pressure (0..1). */
    val minPressureScale: Float = 0.2f,
)

/**
 * A stroke is the authoring unit. It is converted once into a GPU ribbon mesh
 * by [RibbonTessellator] and from then on only deformed, never rebuilt.
 */
data class Stroke(
    val id: Long,
    val points: List<StrokePoint>,
    val settings: StrokeSettings = StrokeSettings(),
)
