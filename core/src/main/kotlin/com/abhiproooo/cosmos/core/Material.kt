package com.abhiproooo.cosmos.core

/**
 * How a stroke's line is rasterised.
 *
 * Mirrors Grease Pencil's material line types, without reusing any of its
 * implementation: a continuous ribbon, a chain of dots, or a chain of squares.
 */
enum class LineType { LINE, DOTS, SQUARES }

/**
 * A material owns the appearance of every stroke that references it.
 *
 * Stroke and fill are independent halves, exactly as in the reference: a
 * material may draw an outline, a fill, both, or neither. Closed strokes are
 * filled with [fillColorArgb] when [fillEnabled] is true.
 */
data class Material(
    val id: Long,
    val name: String,
    val strokeColorArgb: Int,
    val fillColorArgb: Int,
    val strokeEnabled: Boolean = true,
    val fillEnabled: Boolean = false,
    val lineType: LineType = LineType.LINE,
    val visible: Boolean = true,
    val locked: Boolean = false,
)

/**
 * The four materials the reference 2D Animation template starts with.
 * Colours are Cosmos defaults, not copied assets.
 */
val DefaultMaterials: List<Material> = listOf(
    Material(
        id = 1L,
        name = "Solid Stroke",
        strokeColorArgb = 0xFF141414.toInt(),
        fillColorArgb = 0xFFC9CCD2.toInt(),
        strokeEnabled = true,
        fillEnabled = false,
        lineType = LineType.LINE,
    ),
    Material(
        id = 2L,
        name = "Squares Stroke",
        strokeColorArgb = 0xFF9E2B2B.toInt(),
        fillColorArgb = 0xFFC9CCD2.toInt(),
        strokeEnabled = true,
        fillEnabled = false,
        lineType = LineType.SQUARES,
    ),
    Material(
        id = 3L,
        name = "Solid Fill",
        strokeColorArgb = 0xFF141414.toInt(),
        fillColorArgb = 0xFFB9BEC6.toInt(),
        strokeEnabled = false,
        fillEnabled = true,
        lineType = LineType.LINE,
    ),
    Material(
        id = 4L,
        name = "Dots Stroke",
        strokeColorArgb = 0xFF141414.toInt(),
        fillColorArgb = 0xFFC9CCD2.toInt(),
        strokeEnabled = true,
        fillEnabled = false,
        lineType = LineType.DOTS,
    ),
)
