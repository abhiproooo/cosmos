package com.abhiproooo.cosmos.core

/**
 * Closes an open stroke without requiring its ends to be dragged together.
 *
 * This is the explicit topology action behind the Edit bar's **Close** button:
 *
 * - A plain stroke keeps all of its points and gets `closed = true`, so the
 *   last point connects to the first. If the two ends are already within the
 *   snap tolerance, they are merged into one point at their midpoint first.
 * - A curve is made cyclic. If its ends are within tolerance, the last anchor
 *   is folded into the first, keeping the incoming tangent, like the automatic
 *   self-closure in [WeldTopology]. NURBS curves only toggle cyclic, because
 *   folding a control point would reshape the spline.
 *
 * Closing never invents a new shape: when the ends are far apart the closing
 * segment is simply the straight connection (or the curve segment defined by
 * the end handles).
 */
object StrokeClose {

    /** Returns the closed stroke, or null when it cannot be closed. */
    fun close(stroke: Stroke, tolerance: Float): Stroke? {
        if (stroke.closed) return null
        return if (stroke.curve != null) {
            closeCurveStroke(stroke, tolerance)
        } else {
            closePlain(stroke, tolerance)
        }
    }

    /**
     * Returns [curve] made cyclic, or null when it has fewer than three
     * anchors or is already cyclic. Used directly by the Curve tool so closing
     * an unsaved curve stays on the curve editor's undo stack.
     */
    fun closeCurveData(curve: CurveData, tolerance: Float): CurveData? {
        if (curve.cyclic) return null
        val points = curve.points
        if (points.size < 3) return null
        val first = points.first()
        val last = points.last()
        val near = within(first.position, last.position, tolerance)
        if (!near || curve.kind == CurveKind.NURBS) {
            return CurveEvaluator.resolved(curve.copy(cyclic = true))
        }
        val source = if (curve.kind == CurveKind.BEZIER) {
            CurveEvaluator.resolved(curve)
        } else {
            curve
        }
        val folded = source.points.toMutableList()
        val start = folded.first()
        val end = folded.last()
        if (source.kind == CurveKind.BEZIER) {
            // Keep the incoming tangent: the removed last anchor's left handle
            // moves to the first anchor with it. Both anchors around the new
            // closing segment become Aligned with their current handles so
            // resolving the cyclic curve does not reshape the join.
            folded[folded.size - 2] = materialize(folded[folded.size - 2])
            folded[0] = materialize(
                start.copy(
                    left = Vec2(
                        end.left.x + (start.position.x - end.position.x),
                        end.left.y + (start.position.y - end.position.y),
                    ),
                ),
            )
        } else {
            folded[0] = start.copy(left = start.position, right = start.position)
        }
        folded.removeAt(folded.size - 1)
        return source.copy(points = folded, cyclic = true)
    }

    private fun materialize(p: CurvePoint): CurvePoint =
        if (p.handleType == HandleType.AUTO ||
            p.handleType == HandleType.AUTO_CLAMPED ||
            p.handleType == HandleType.VECTOR
        ) {
            p.copy(handleType = HandleType.ALIGNED)
        } else {
            p
        }

    private fun closePlain(stroke: Stroke, tolerance: Float): Stroke? {
        val points = stroke.points
        if (points.size < 3) return null
        val first = points.first()
        val last = points.last()
        if (!within(first.position, last.position, tolerance)) {
            return stroke.copy(closed = true)
        }
        val merged = points.dropLast(1).toMutableList()
        merged[0] = first.copy(
            position = Vec3(
                (first.position.x + last.position.x) * 0.5f,
                (first.position.y + last.position.y) * 0.5f,
                (first.position.z + last.position.z) * 0.5f,
            ),
            corner = first.corner || last.corner,
        )
        return stroke.copy(points = merged, closed = true)
    }

    private fun closeCurveStroke(stroke: Stroke, tolerance: Float): Stroke? {
        val curve = stroke.curve ?: return null
        if (curve.cyclic) return null
        val closedCurve = closeCurveData(curve, tolerance) ?: return null
        val base = stroke.settings.copy(
            width = (stroke.settings.width / CurveStroke.MAX_RADIUS).coerceAtLeast(1e-4f),
        )
        val built = CurveStroke.of(CurveEvaluator.samples(closedCurve), base)
        return stroke.copy(
            points = built.points,
            settings = built.settings,
            closed = true,
            curve = closedCurve,
        )
    }

    private fun within(a: Vec2, b: Vec2, tolerance: Float): Boolean {
        if (tolerance <= 0f) return false
        val dx = a.x - b.x
        val dy = a.y - b.y
        return dx * dx + dy * dy <= tolerance * tolerance
    }

    private fun within(a: Vec3, b: Vec3, tolerance: Float): Boolean {
        if (tolerance <= 0f) return false
        val dx = a.x - b.x
        val dy = a.y - b.y
        return dx * dx + dy * dy <= tolerance * tolerance
    }
}
