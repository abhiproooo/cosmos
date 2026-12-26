package com.abhiproooo.cosmos.core

/**
 * Edit Mode helpers for the tutorial's edit gestures: stroke duplicate,
 * stroke flip, mirror copies, and proportional-edit weights.
 *
 * These are clean-room implementations built from Blender's documented
 * behaviour (duplicate/flip operators, proportional falloff) and the
 * repo's existing geometry helpers; no Blender code is used.
 */

/**
 * Duplicates [stroke] as a new stroke with a fresh id. Point and hole weld
 * ids are cleared so the copy is independent of the original's weld groups.
 */
fun duplicateStroke(stroke: Stroke, newId: Long): Stroke {
    fun copyPoints(points: List<StrokePoint>): List<StrokePoint> =
        points.map { it.copy(weldId = null) }
    return stroke.copy(
        id = newId,
        points = copyPoints(stroke.points),
        holes = stroke.holes.map { copyPoints(it) },
        curve = stroke.curve?.copy(points = stroke.curve!!.points.map { it.copy(weldId = null) }),
    )
}

/**
 * Flips [stroke] across its X axis (horizontal = true negates x) or its Y
 * axis (horizontal = false negates y). Curve control points and handles are
 * mirrored the same way; z depth is unchanged.
 */
fun flipStroke(stroke: Stroke, horizontal: Boolean): Stroke {
    val scaleX = if (horizontal) -1f else 1f
    val scaleY = if (horizontal) 1f else -1f
    return stroke.transformed(Vec2.ZERO, scaleX, scaleY, 0f)
}

/**
 * Smoothstep falloff weight for proportional editing: points within
 * [radius] of the drag reference get weight `t*t*(3-2t)` where
 * `t = 1 - distance/radius`; points at or beyond the radius get 0.
 */
fun proportionalWeight(distance: Float, radius: Float): Float {
    if (radius <= 0f || distance >= radius) return 0f
    val t = 1f - distance / radius
    return t * t * (3f - 2f * t)
}

/**
 * Mirrors [stroke] across the vertical line `axisX`: x maps to
 * `2*axisX - x`. Curve control points and handles are mirrored the same way.
 */
fun mirrorStrokeX(stroke: Stroke, axisX: Float): Stroke {
    fun mapPoint(p: StrokePoint): StrokePoint =
        p.copy(position = Vec3(2f * axisX - p.position.x, p.position.y, p.position.z))
    fun mapCurvePoint(p: CurvePoint): CurvePoint =
        p.copy(
            position = Vec2(2f * axisX - p.position.x, p.position.y),
            left = Vec2(2f * axisX - p.left.x, p.left.y),
            right = Vec2(2f * axisX - p.right.x, p.right.y),
        )
    return stroke.copy(
        points = stroke.points.map(::mapPoint),
        holes = stroke.holes.map { hole -> hole.map(::mapPoint) },
        curve = stroke.curve?.copy(points = stroke.curve!!.points.map(::mapCurvePoint)),
    )
}
