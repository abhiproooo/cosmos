package com.abhiproooo.cosmos.app

/**
 * Every tool exposed by the v0.3 rail. Each one is wired to real canvas
 * behaviour; nothing is a placeholder.
 *
 * The draw tools follow the Blender 5.3 manual's toolbar order:
 * Brush, Erase, Fill, Trim, Carver, Eyedropper, Line, Polyline, Arc, Curve,
 * Box, Circle, Interpolate.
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
    TRIM("Trim"),
    CARVER("Carver"),
    SHAPE_BOX("Box"),
    SHAPE_CIRCLE("Circle"),
    SHAPE_LINE("Line"),
    SHAPE_POLYLINE("Polyline"),
    SHAPE_ARC("Arc"),
    SHAPE_CURVE("Curve"),
    EYEDROPPER("Eyedropper"),
    INTERPOLATE("Interpolate"),
    ;

    val isSelect: Boolean
        get() = this == SELECT_TWEAK || this == SELECT_BOX || this == SELECT_CIRCLE || this == SELECT_LASSO

    val isShape: Boolean
        get() = this == SHAPE_BOX || this == SHAPE_CIRCLE || this == SHAPE_LINE ||
            this == SHAPE_POLYLINE || this == SHAPE_ARC || this == SHAPE_CURVE

    val isDragShape: Boolean
        get() = this == SHAPE_BOX || this == SHAPE_CIRCLE || this == SHAPE_LINE || this == SHAPE_ARC

    /** Tools with their own settings section in the Tool properties tab. */
    val hasToolSettings: Boolean
        get() = this == TRIM || this == CARVER || this == INTERPOLATE ||
            this == SHAPE_BOX || this == SHAPE_CIRCLE || this == SHAPE_LINE ||
            this == SHAPE_POLYLINE || this == SHAPE_ARC || this == SHAPE_CURVE

    companion object {
        val selectTools = listOf(SELECT_TWEAK, SELECT_BOX, SELECT_CIRCLE, SELECT_LASSO)
        val shapeTools = listOf(
            SHAPE_BOX, SHAPE_CIRCLE, SHAPE_LINE, SHAPE_POLYLINE, SHAPE_ARC, SHAPE_CURVE,
        )
        val drawTools = listOf(BRUSH, ERASE, FILL, TRIM, CARVER)
        val total = 18
    }
}

enum class PropertiesTab(val label: String) {
    LAYER("Layer"),
    MATERIAL("Material"),
    BRUSH("Brush"),
    TOOL("Tool"),
}

/**
 * Constraint applied while dragging a shape or placing polyline points,
 * standing in for Blender's Ctrl snap (there are no modifier keys on Android).
 */
enum class ShapeSnap(val label: String) {
    OFF("Off"),
    AXIS("Axis"),
    ANGLE45("45°"),
}

/** Viewport backdrop presets written straight into glClearColor. */
enum class CanvasBackground(val label: String, val r: Float, val g: Float, val b: Float) {
    BLACK("Black", 0.22f, 0.22f, 0.22f),
    WHITE("White", 0.93f, 0.93f, 0.91f),
    GREEN("Green", 0.14f, 0.29f, 0.19f),
}
