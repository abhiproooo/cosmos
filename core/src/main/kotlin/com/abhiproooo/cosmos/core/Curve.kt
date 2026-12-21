package com.abhiproooo.cosmos.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** How a curve's control points are connected. */
enum class CurveKind(val label: String) {
    BEZIER("Bezier"),
    NURBS("NURBS"),
    POLY("Poly"),
}

/**
 * How a Bezier point's two handles relate to each other.
 *
 * The order matches Blender's handle menu, so cycling follows the same path:
 * Free, Vector, Aligned, Auto, Auto Clamped.
 */
enum class HandleType(val label: String) {
    FREE("Free"),
    VECTOR("Vector"),
    ALIGNED("Aligned"),
    AUTO("Auto"),
    AUTO_CLAMPED("Auto Clamped"),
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
 *
 * [radius] scales the stroke width at this point, the way Blender's curve
 * radius scales the bevel; 1 is the brush width. [tilt] rotates the profile
 * around the curve and is stored for the future bevel work — a flat ribbon has
 * no profile to rotate, so the editor does not expose it yet.
 */
data class CurvePoint(
    val position: Vec2,
    val left: Vec2 = position,
    val right: Vec2 = position,
    val handleType: HandleType = HandleType.AUTO_CLAMPED,
    val weight: Float = 1f,
    val radius: Float = 1f,
    val tilt: Float = 0f,
    /**
     * Shared weld point id. Non-null when this anchor is welded to anchors of
     * other curves on the same drawing at the exact same position; see
     * [WeldTopology]. All anchors with the same id move together.
     */
    val weldId: Long? = null,
)

/** One sampled point of a curve: where it is, and how thick it is there. */
data class CurveSample(val position: Vec2, val radius: Float = 1f)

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
    val resolution: Int = 12,
    val order: Int = 4,
    val fill: CurveFill = CurveFill.NONE,
) {
    val isClosed: Boolean get() = cyclic || fill != CurveFill.NONE

    /** Moves every control point and handle by [dx], [dy]. */
    fun translated(dx: Float, dy: Float): CurveData = copy(
        points = points.map { p ->
            p.copy(
                position = Vec2(p.position.x + dx, p.position.y + dy),
                left = Vec2(p.left.x + dx, p.left.y + dy),
                right = Vec2(p.right.x + dx, p.right.y + dy),
            )
        }
    )

    /**
     * Scales then rotates every point and handle around [origin]. Rotation is
     * in degrees, positive counter-clockwise in drawing space.
     */
    fun transformed(
        origin: Vec2,
        scaleX: Float,
        scaleY: Float,
        rotationDegrees: Float,
    ): CurveData {
        fun map(p: Vec2): Vec2 = transformPoint(p, origin, scaleX, scaleY, rotationDegrees)
        return copy(
            points = points.map { p ->
                p.copy(
                    position = map(p.position),
                    left = map(p.left),
                    right = map(p.right),
                )
            }
        )
    }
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
    fun sample(curve: CurveData): List<Vec2> = samples(curve).map { it.position }

    /** Samples [curve] into positions and their blended per-point radius. */
    fun samples(curve: CurveData): List<CurveSample> = when (curve.kind) {
        CurveKind.BEZIER -> samplesBezier(resolved(curve))
        CurveKind.NURBS -> samplesNurbs(curve)
        CurveKind.POLY -> samplesPoly(curve)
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
                HandleType.AUTO -> out[i] = autoHandles(p, prev, next, clamp = false)
                HandleType.AUTO_CLAMPED -> out[i] = autoHandles(p, prev, next, clamp = true)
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

    /**
     * Blender's auto handle rule: the handles follow the chord between the
     * neighbours, each a third of its own side long.
     *
     * With [clamp] (Auto Clamped), a point that is a local minimum or maximum on
     * an axis gets that axis removed from the handle direction, so the segment
     * cannot overshoot the point. That is what stops sharp turns from looping.
     */
    private fun autoHandles(
        p: CurvePoint,
        prev: Vec2?,
        next: Vec2?,
        clamp: Boolean,
    ): CurvePoint {
        val from = prev ?: p.position
        val to = next ?: p.position
        var direction = to - from
        if (direction.length() <= 1e-4f) return p

        if (clamp && prev != null && next != null) {
            var dx = direction.x
            var dy = direction.y
            if ((p.position.y - prev.y) * (p.position.y - next.y) > 0f) dy = 0f
            if ((p.position.x - prev.x) * (p.position.x - next.x) > 0f) dx = 0f
            if (dx != 0f || dy != 0f) direction = Vec2(dx, dy)
        }

        val unit = direction.normalized()
        val leftLength = (p.position - from).length() / 3f
        val rightLength = (to - p.position).length() / 3f
        return p.copy(
            left = p.position - unit * leftLength,
            right = p.position + unit * rightLength,
        )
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

    private fun samplesBezier(curve: CurveData): List<CurveSample> {
        val points = curve.points
        if (points.size < 2) return points.map { CurveSample(it.position, it.radius) }
        val steps = curve.resolution.coerceIn(2, 128)
        val out = ArrayList<CurveSample>(points.size * steps)
        val segments = if (curve.cyclic) points.size else points.size - 1
        for (i in 0 until segments) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            for (s in 0..steps) {
                if (i > 0 && s == 0) continue
                val t = s.toFloat() / steps
                out.add(
                    CurveSample(
                        bezier(a.position, a.right, b.left, b.position, t),
                        a.radius + (b.radius - a.radius) * t,
                    )
                )
            }
        }
        return out
    }

    private fun samplesPoly(curve: CurveData): List<CurveSample> {
        val points = curve.points
        if (points.isEmpty()) return emptyList()
        val out = points.map { CurveSample(it.position, it.radius) }.toMutableList()
        if (curve.cyclic) out.add(CurveSample(points.first().position, points.first().radius))
        return out
    }

    private fun samplesNurbs(curve: CurveData): List<CurveSample> {
        val points = curve.points
        if (points.size < 2) return points.map { CurveSample(it.position, it.radius) }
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
        if (last - first < 1e-6f) return listOf(CurveSample(points.first().position, points.first().radius))

        val segments = (points.size - 1).coerceAtLeast(1) * steps
        val out = ArrayList<CurveSample>(segments + 1)
        for (s in 0..segments) {
            val u = first + (last - first) * s.toFloat() / segments
            out.add(deBoor(u, controls, knots, degree))
        }
        return out
    }

    /** Weighted point used inside De Boor; [r] is the weighted radius. */
    private data class WPoint(val x: Float, val y: Float, val w: Float, val r: Float)

    private fun deBoor(
        u: Float,
        points: List<CurvePoint>,
        knots: FloatArray,
        degree: Int,
    ): CurveSample {
        val lastSpan = points.size - 1
        var span = degree
        while (span < lastSpan && knots[span + 1] <= u) span++

        val work = Array(degree + 1) { j ->
            val p = points[span - degree + j]
            WPoint(
                p.position.x * p.weight,
                p.position.y * p.weight,
                p.weight,
                p.radius * p.weight,
            )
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
                    a.r + (b.r - a.r) * alpha,
                )
            }
        }
        val result = work[degree]
        return if (result.w > 1e-6f) {
            CurveSample(Vec2(result.x / result.w, result.y / result.w), result.r / result.w)
        } else {
            CurveSample(Vec2(result.x, result.y), result.r)
        }
    }
}

/** Curves that can be inserted from the primitive menu. */
enum class CurvePrimitive(val label: String) {
    BEZIER_CIRCLE("Bezier Circle"),
    BEZIER_PATH("Bezier Path"),
    NURBS_CIRCLE("NURBS Circle"),
    NURBS_PATH("NURBS Path"),
}

/**
 * The curve primitives.
 *
 * The Bezier circle is the standard four-arc cubic approximation: controls on
 * the axes, each handle [ARC_HANDLE]·r long along the tangent. Four 90° arcs
 * meet with matching tangents, and the maximum radial error is about 0.03 %,
 * so it is a circle for every practical purpose. Each handle pair is collinear
 * through its point ([HandleType.ALIGNED]).
 *
 * A NURBS circle puts its control points on the circle; like every NURBS it
 * passes inside its control polygon, so it reads slightly smaller than the
 * Bezier circle of the same radius. That is expected NURBS behaviour, not an
 * artefact.
 */
object CurvePrimitives {

    /** Handle length of one 90° cubic arc, as a fraction of the radius. */
    const val ARC_HANDLE = 0.55228475f

    /** Builds [primitive] centred on [center] at [radius] world units. */
    fun of(primitive: CurvePrimitive, center: Vec2, radius: Float): CurveData =
        when (primitive) {
            CurvePrimitive.BEZIER_CIRCLE -> bezierCircle(center, radius)
            CurvePrimitive.BEZIER_PATH -> bezierPath(center, radius)
            CurvePrimitive.NURBS_CIRCLE -> nurbsCircle(center, radius)
            CurvePrimitive.NURBS_PATH -> nurbsPath(center, radius)
        }

    /** Four Bezier anchors, handles along the tangent, closed. */
    fun bezierCircle(center: Vec2, radius: Float): CurveData =
        bezierEllipse(center, radius, radius)

    /**
     * The four-arc Bezier ellipse used by both the Curve circle primitive and
     * the Circle shape tool. Handles are scaled independently on each axis, so
     * a non-uniform drag stays a true ellipse rather than becoming a circle.
     */
    fun bezierEllipse(center: Vec2, radiusX: Float, radiusY: Float): CurveData {
        val rx = abs(radiusX)
        val ry = abs(radiusY)
        val kx = rx * ARC_HANDLE
        val ky = ry * ARC_HANDLE
        val points = (0 until 4).map { i ->
            val angle = i * (PI / 2).toFloat()
            val cosA = cos(angle)
            val sinA = sin(angle)
            val position = Vec2(center.x + cosA * rx, center.y + sinA * ry)
            // Counter-clockwise tangent (-sin, cos), scaled per axis. "right"
            // leaves the point towards the next one, "left" arrives from the
            // previous one, so the two handles carry opposite tangent signs.
            val tangent = Vec2(-sinA * kx, cosA * ky)
            CurvePoint(
                position = position,
                left = position - tangent,
                right = position + tangent,
                handleType = HandleType.ALIGNED,
            )
        }
        return CurveData(points = points, cyclic = true)
    }

    /**
     * A quadratic arc as one exact cubic segment: the control point [control]
     * is folded into the two cubic handles at 2/3 of each end's span. The
     * unused outer handles mirror the tangent, so the arc stays smooth when it
     * is later edited in the Curve tool.
     */
    fun bezierArc(start: Vec2, end: Vec2, control: Vec2): CurveData {
        val c1 = start + (control - start) * (2f / 3f)
        val c2 = end + (control - end) * (2f / 3f)
        val startMirror = start - (c1 - start)
        val endMirror = end - (c2 - end)
        return CurveData(
            points = listOf(
                CurvePoint(start, left = startMirror, right = c1, handleType = HandleType.ALIGNED),
                CurvePoint(end, left = c2, right = endMirror, handleType = HandleType.ALIGNED),
            ),
            cyclic = false,
        )
    }

    /** Five open Bezier anchors in a smooth S, auto handles. */
    fun bezierPath(center: Vec2, radius: Float): CurveData {
        val points = pathControls(center, radius).map { position ->
            CurvePoint(position = position, handleType = HandleType.AUTO)
        }
        return CurveData(points = points, cyclic = false)
    }

    /** Eight NURBS controls around the circle, order 4, closed. */
    fun nurbsCircle(center: Vec2, radius: Float): CurveData {
        val points = (0 until 8).map { i ->
            val angle = i * (PI / 4).toFloat()
            CurvePoint(
                Vec2(
                    center.x + cos(angle) * radius,
                    center.y + sin(angle) * radius,
                )
            )
        }
        return CurveData(
            kind = CurveKind.NURBS,
            points = points,
            cyclic = true,
            order = 4,
        )
    }

    /** The path controls as an open cubic NURBS. */
    fun nurbsPath(center: Vec2, radius: Float): CurveData = CurveData(
        kind = CurveKind.NURBS,
        points = pathControls(center, radius).map { CurvePoint(it) },
        cyclic = false,
        order = 4,
    )

    /** Five anchor positions: a horizontal S through [center]. */
    private fun pathControls(center: Vec2, radius: Float): List<Vec2> {
        val step = radius * 0.8f
        val wave = radius * 0.7f
        return listOf(
            Vec2(center.x - 2f * step, center.y),
            Vec2(center.x - step, center.y + wave),
            Vec2(center.x, center.y),
            Vec2(center.x + step, center.y - wave),
            Vec2(center.x + 2f * step, center.y),
        )
    }
}

/**
 * Maps sampled curve points onto a [Stroke].
 *
 * A curve point's radius scales thickness the way Blender's curve radius
 * scales the bevel: proportional to the point. The ribbon already tapers by
 * point pressure, so the widest sample carries the full brush width and every
 * other sample becomes the matching pressure fraction — no new vertex data and
 * no second width path through the renderer.
 */
object CurveStroke {

    data class Result(val points: List<StrokePoint>, val settings: StrokeSettings)

    /** Largest radius the editor allows; pressure is radius / MAX_RADIUS. */
    const val MAX_RADIUS = 8f

    fun of(samples: List<CurveSample>, settings: StrokeSettings): Result {
        if (samples.isEmpty()) return Result(emptyList(), settings)
        // Pressure is radius / MAX_RADIUS and width is MAX_RADIUS times the
        // brush width, so the mapping is independent of the other points:
        // editing one radius never resizes the rest of the stroke. Half width
        // ends up at baseWidth / 2 * radius, i.e. radius 1 is the brush width.
        val points = samples.map { sample ->
            StrokePoint(
                Vec3(sample.position.x, sample.position.y, 0f),
                (sample.radius / MAX_RADIUS).coerceIn(0f, 1f),
            )
        }
        return Result(
            points = points,
            settings = settings.copy(
                width = settings.width * MAX_RADIUS,
                minPressureScale = 0f,
            ),
        )
    }
}
