package com.abhiproooo.cosmos.app

/**
 * Every tool exposed by the v0.2 rail. Each one is wired to real canvas
 * behaviour; nothing is a placeholder.
 */
enum class Tool(val label: String) {
    CURSOR("Cursor"),
    SELECT_TWEAK("Tweak"),
    SELECT_BOX("Box Select"),
    SELECT_CIRCLE("Circle Select"),
    SELECT_LASSO("Lasso Select"),
    BRUSH("Brush"),
    ERASE("Erase"),
    FILL("Fill"),
    SHAPE_BOX("Box"),
    SHAPE_CIRCLE("Circle"),
    SHAPE_LINE("Line"),
    SHAPE_POLYLINE("Polyline"),
    SHAPE_ARC("Arc"),
    SHAPE_CURVE("Curve"),
    EYEDROPPER("Eyedropper"),
    ;

    val isSelect: Boolean
        get() = this == SELECT_TWEAK || this == SELECT_BOX || this == SELECT_CIRCLE || this == SELECT_LASSO

    val isShape: Boolean
        get() = this == SHAPE_BOX || this == SHAPE_CIRCLE || this == SHAPE_LINE ||
            this == SHAPE_POLYLINE || this == SHAPE_ARC || this == SHAPE_CURVE

    val isDragShape: Boolean
        get() = this == SHAPE_BOX || this == SHAPE_CIRCLE || this == SHAPE_LINE || this == SHAPE_ARC

    companion object {
        val selectTools = listOf(SELECT_TWEAK, SELECT_BOX, SELECT_CIRCLE, SELECT_LASSO)
        val shapeTools = listOf(
            SHAPE_BOX, SHAPE_CIRCLE, SHAPE_LINE, SHAPE_POLYLINE, SHAPE_ARC, SHAPE_CURVE,
        )
    }
}

enum class PropertiesTab(val label: String) { LAYER("Layer"), MATERIAL("Material"), BRUSH("Brush") }
