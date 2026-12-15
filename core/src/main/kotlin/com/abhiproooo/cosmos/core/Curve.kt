package com.abhiproooo.cosmos.core

/** How a curve's control points are connected. */
enum class CurveKind(val label: String) {
    BEZIER("Bezier"),
    NURBS("NURBS"),
    POLY("Poly"),
}

/** How a Bezier point's two handles relate to each other. */
enum class HandleType(val label: String) {
    FREE("Free"),
    ALIGNED("Aligned"),
    VECTOR("Vector"),
    AUTO("Auto"),
}

/** What happens to the fill of a curve when it is committed. */
enum class CurveFill(val label: String) {
    NONE("None"),
    FRONT("Front"),
    BACK("Back"),
    BOTH("Both"),
}

/**
 * One control point of a curve.
 *
 * [left] and [right] are absolute world-space handle positions and only
 * matter for Bezier curves. [weight] is the NURBS rational weight.
 */
data class CurvePoint(
    val position: Vec2,
    val left: Vec2 = position,
    val right: Vec2 = position,
    val handleType: HandleType = HandleType.AUTO,
    val weight: Float = 1f,
)

/**
 * An editable curve.
 *
 * [resolution] is the number of samples per segment, [order] the NURBS
 * order, and [fill] decides whether the curve is treated as closed when it
 * is committed.
 */
data class CurveData(
    val kind: CurveKind = CurveKind.BEZIER,
    val points: List<CurvePoint> = emptyList(),
    val cyclic: Boolean = false,
    val resolution: Int = 24,
    val order: Int = 4,
    val fill: CurveFill = CurveFill.NONE,
) {
    val isClosed: Boolean get() = cyclic || fill != CurveFill.NONE
}

/**
 * Turns [CurveData] into a sampled polyline.
 *
 * Bezier segments are cubic, NURBS is a rational B-spline evaluated with
 * De Boor, and Poly is straight segments. Auto and Vector handles are
 * resolved from neighbouring points before sampling, so callers only edit
 * stored handle positions.
 */
object CurveEvaluator {

    /** Samples [curve] into world-space points. */
    fun sample(curve: CurveData): List<Vec2> = when (curve.kind) {
        CurveKind.BEZIER -> sampleBezier(resolved(curve))
        CurveKind.NURBS -> sampleNurbs(curve)
        CurveKind.POLY -> samplePoly(curve)
    }

    /** Recomputes Auto and Vector handles from neighbouring points. */
    fun resolved(curve: CurveData): CurveData {
        val points = curve.points
        if (curve.kind != CurveKind.BEZIER || points.isEmpty()) return curve
        val n = points.size
        val out = points.toMutableList()
        for (i in 0 until n) {
            val p = out[i]
            val prev = out.getOrNull(if (curve.cyclic) (i - 1 + n) % n else i - 1)?.position
            val next = out.getOrNull(if (curve.cyclic) (i + 1) % n else i + 1)?.position
            when (p.handleType) {
                HandleType.AUTO -> {
                    val from = prev ?: p.position
                    val to = next ?: p.position
                    val direction = to - from
                    if (direction.length() > 1e-4f) {
                        val unit = direction.normalized()
                        val leftLength = (p.position - from).length() / 3f
                        val rightLength = (to - p.position).length() / 3f
                        out[i] = p.copy(
                            left = p.position - unit * leftLength,
                            right = p.position + unit * rightLength,
                        )
                    }
                }
                HandleType.VECTOR -> {
                    out[i] = p.copy(
                        left = prev?.let { p.position + (it - p.position) * (1f / 3f) } ?: p.left,
                        right = next?.let { p.position + (it - p.position) * (1f / 3f) } ?: p.right,
                    )
                }
                else -> Unit
            }
        }
        return curve.copy(points = out)
    }

    /** One cubic Bezier sample at [t]. */
    fun bezier(p0: Vec2, p1: Vec2, p2: Vec2, p3: Vec2, t: Float): Vec2 {
        val u = 1f - t
        val a = u * u * u
        val b = 3f * u * u * t
        val c = 3f * u * t * t
        val d = t * t * t
        return Vec2(
            a * p0.x + b * p1.x + c * p2.x + d * p3.x,
            a * p0.y + b * p1.y + c * p2.y + d * p3.y,
        )
    }

    /**
     * Splits the cubic segment a-b at [t] with De Casteljau. Returns the
     * inserted point's handles and the replaced neighbour handles:
     * (newPoint, newLeftHandle, newRightHandle, a.right, b.left).
     */
    fun splitBezier(
        a: CurvePoint,
        b: CurvePoint,
        t: Float,
    ): SplitBezier {
        val p0 = a.position
        val p1 = a.right
        val p2 = b.left
        val p3 = b.position

        val p01 = lerp(p0, p1, t)
        val p12 = lerp(p1, p2, t)
        val p23 = lerp(p2, p3, t)
        val p012 = lerp(p01, p12, t)
        val p123 = lerp(p12, p23, t)
        val p = lerp(p012, p123, t)
        return SplitBezier(
            position = p,
            left = p012,
            right = p123,
            previousRight = p01,
            nextLeft = p23,
        )
    }

    /** Result of [splitBezier]. */
    data class SplitBezier(
        val position: Vec2,
        val left: Vec2,
        val right: Vec2,
        val previousRight: Vec2,
        val nextLeft: Vec2,
    )

    private fun lerp(a: Vec2, b: Vec2, t: Float): Vec2 =
        Vec2(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)

    private fun sampleBezier(curve: CurveData): List<Vec2> {
        val points = curve.points
        if (points.size < 2) return points.map { it.position }
        val steps = curve.resolution.coerceIn(2, 128)
        val out = ArrayList<Vec2>(points.size * steps)
        val segments = if (curve.cyclic) points.size else points.size - 1
        for (i in 0 until segments) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            for (s in 0..steps) {
                if (i > 0 && s == 0) continue
                out.add(bezier(a.position, a.right, b.left, b.position, s.toFloat() / steps))
            }
        }
        return out
    }

    private fun samplePoly(curve: CurveData): List<Vec2> {
        val points = curve.points
        if (points.isEmpty()) return emptyList()
        val out = points.map { it.position }.toMutableList()
        if (curve.cyclic) out.add(points.first().position)
        return out
    }

    private fun sampleNurbs(curve: CurveData): List<Vec2> {
        val points = curve.points
        if (points.size < 2) return points.map { it.position }
        val degree = (curve.order - 1).coerceIn(1, points.size - 1)
        val steps = curve.resolution.coerceIn(2, 128)

        // A cyclic NURBS wraps by repeating the first points; an open one is
        // clamped so it starts and ends on its first and last control point.
        val controls = if (curve.cyclic) points + points.take(degree) else points
        val knots = FloatArray(controls.size + degree + 1)
        if (curve.cyclic) {
            for (i in knots.indices) knots[i] = i.toFloat()
        } else {
            val end = (controls.size - degree).toFloat()
            for (i in knots.indices) {
                knots[i] = when {
                    i <= degree -> 0f
                    i >= controls.size -> end
                    else -> (i - degree).toFloat()
                }
            }
        }

        val first = knots[degree]
        val last = knots[controls.size]
        if (last - first < 1e-6f) return listOf(points.first().position)

        val segments = (points.size - 1).coerceAtLeast(1) * steps
        val out = ArrayList<Vec2>(segments + 1)
        for (s in 0..segments) {
            val u = first + (last - first) * s.toFloat() / segments
            out.add(deBoor(u, controls, knots, degree))
        }
        return out
    }

    /** Weighted point used inside De Boor. */
    private data class WPoint(val x: Float, val y: Float, val w: Float)

    private fun deBoor(
        u: Float,
        points: List<CurvePoint>,
        knots: FloatArray,
        degree: Int,
    ): Vec2 {
        val lastSpan = points.size - 1
        var span = degree
        while (span < lastSpan && knots[span + 1] <= u) span++

        val work = Array(degree + 1) { j ->
            val p = points[span - degree + j]
            WPoint(p.position.x * p.weight, p.position.y * p.weight, p.weight)
        }
        for (r in 1..degree) {
            for (j in degree downTo r) {
                val i = span - degree + j
                val denominator = knots[i + degree - r + 1] - knots[i]
                val alpha = if (denominator > 1e-6f) (u - knots[i]) / denominator else 0f
                val a = work[j - 1]
                val b = work[j]
                work[j] = WPoint(
                    a.x + (b.x - a.x) * alpha,
                    a.y + (b.y - a.y) * alpha,
                    a.w + (b.w - a.w) * alpha,
                )
            }
        }
        val result = work[degree]
        return if (result.w > 1e-6f) {
            Vec2(result.x / result.w, result.y / result.w)
        } else {
            Vec2(result.x, result.y)
        }
    }
}
