package com.abhiproooo.cosmos.app

/**
 * Blender Grease Pencil Edit Mode selection granularity.
 *
 * - [POINTS] picks individual control points and moves them together.
 * - [STROKES] picks whole strokes and moves/deletes/welds them as units.
 * - [SEGMENTS] picks adjacent point pairs and moves/deletes a whole segment.
 */
enum class EditSelectMode(val label: String) {
    POINTS("Pts"),
    STROKES("Strokes"),
    SEGMENTS("Segm"),
}
