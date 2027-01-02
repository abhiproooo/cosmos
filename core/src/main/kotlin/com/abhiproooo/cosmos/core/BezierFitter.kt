package com.abhiproooo.cosmos.core

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Fits editable cubic Bezier anchors/handles to a simplified freehand stroke.
 *
 * The fitted [Stroke] keeps its minimal anchor [Stroke.points] (including
 * pressure and corner metadata) and stores the matching handles in
 * [Stroke.curve]. Its dense render/eraser/fill geometry is produced by
 * [expandFitted], which samples the Bezier and interpolates anchor pressure.
 *
 * Very simple shapes get special minimal representations:
 * - an open straight line gets start/middle/end anchors,
 * - a closed circle/ellipse-like ring gets four Bezier anchors.
 *
 * General paths keep the corner-aware anchors already chosen by
 * [StrokeSimplifier]; sharp anchors receive independent incoming/outgoing
 * handles instead of one smooth tangent.
 */
object BezierFitter {

    const val DEFAULT_MAX_ERROR = 3f
    private const val CURVE_RESOLUTION = 10
    private const val EPS = 1e-4f

    /** True for freehand strokes whose sparse points are Bezier anchors. */
    fun isFitted(stroke: Stroke): Boolean = stroke.curve != null && stroke.smooth

    fun fit(stroke: Stroke, maxError: Float = DEFAULT_MAX_ERROR): Stroke {
        if (stroke.curve != null || stroke.fillOnly) return stroke
        val source = stroke.points
        if (source.size < 2) return stroke

        val closed = stroke.closed
        val ring = if (closed && source.size > 2 && samePosition(source.first(), source.last())) {
            source.dropLast(1)
        } else {
            source
        }
        if (ring.size < 2) return stroke

        fitStraightLine(stroke, ring, maxError)?.let { return it }
        if (closed) fitCircle(stroke, ring, maxError)?.let { return it }
        return fitGeneral(stroke, ring)
    }

    /**
     * Samples a fitted Bezier stroke into the dense points used by rendering,
     * erasing, trimming, filling and hit geometry. Pressure is interpolated
     * along each Bezier segment from its two anchor pressures.
     */
    fun expandFitted(stroke: Stroke): List<StrokePoint> {
        val curve = stroke.curve ?: return stroke.points
        val anchors = stroke.points
        if (curve.points.size < 2 || anchors.size < 2) return stroke.points

        val steps = curve.resolution.coerceIn(4, 24)
        val cyclic = curve.cyclic
        val segmentCount = if (cyclic) curve.points.size else curve.points.size - 1
        val out = ArrayList<StrokePoint>(segmentCount * steps + 1)

        for (i in 0 until segmentCount) {
            val a = curve.points[i]
            val b = curve.points[(i + 1) % curve.points.size]
            val pressureA = anchors.getOrNull(i)?.pressure ?: 1f
            val pressureB = anchors.getOrNull((i + 1) % anchors.size)?.pressure ?: pressureA

            for (s in 0 until steps) {
                val t = s.toFloat() / steps.toFloat()
                val p = CurveEvaluator.bezier(a.position, a.right, b.left, b.position, t)
                out.add(
                    StrokePoint(
                        position = Vec3(p.x, p.y, 0f),
                        pressure = pressureA + (pressureB - pressureA) * t,
                    ),
                )
            }
        }

        if (!cyclic) {
            val lastCurve = curve.points.last()
            val lastPressure = anchors.last().pressure
            out.add(
                StrokePoint(
                    position = Vec3(lastCurve.position.x, lastCurve.position.y, 0f),
                    pressure = lastPressure,
                ),
            )
        }
        return out
    }

    /**
     * Moves Bezier handles with their anchor after a point-edit drag. Point
     * edits translate anchors; handles use the same delta so the curve shape
     * follows the edited anchor instead of remaining at its old position.
     */
    fun syncEditedAnchors(stroke: Stroke): Stroke {
        val curve = stroke.curve ?: return stroke
        if (!stroke.smooth || curve.points.size != stroke.points.size) return stroke

        var changed = false
        val updated = curve.points.mapIndexed { i, cp ->
            val p = stroke.points[i].position
            val dx = p.x - cp.position.x
            val dy = p.y - cp.position.y
            if (abs(dx) <= EPS && abs(dy) <= EPS) {
                cp
            } else {
                changed = true
                cp.copy(
                    position = Vec2(p.x, p.y),
                    left = Vec2(cp.left.x + dx, cp.left.y + dy),
                    right = Vec2(cp.right.x + dx, cp.right.y + dy),
                )
            }
        }
        return if (changed) stroke.copy(curve = curve.copy(points = updated)) else stroke
    }

    private fun fitStraightLine(stroke: Stroke, ring: List<StrokePoint>, maxError: Float): Stroke? {
        if (stroke.closed || ring.size < 2) return null
        val first = ring.first()
        val last = ring.last()
        val a = first.xy()
        val c = last.xy()
        val length = distance(a, c)
        if (length <= EPS) return null

        val tolerance = maxOf(0.75f, maxError * 0.75f)
        for (p in ring) {
            if (distanceToSegment(p.xy(), a, c) > tolerance) return null
        }

        val middleSource = ring[ring.size / 2]
        val b = Vec2((a.x + c.x) * 0.5f, (a.y + c.y) * 0.5f)
        val anchorPoints = listOf(
            anchorStrokePoint(first, a, first.pressure),
            anchorStrokePoint(middleSource, b, middleSource.pressure),
            anchorStrokePoint(last, c, last.pressure),
        )
        val curvePoints = listOf(
            CurvePoint(
                position = a,
                left = a,
                right = lerp(a, b, 1f / 3f),
                handleType = HandleType.FREE,
            ),
            CurvePoint(
                position = b,
                left = lerp(a, b, 2f / 3f),
                right = lerp(b, c, 1f / 3f),
                handleType = HandleType.FREE,
            ),
            CurvePoint(
                position = c,
                left = lerp(b, c, 2f / 3f),
                right = c,
                handleType = HandleType.FREE,
            ),
        )
        return stroke.copy(
            points = anchorPoints,
            curve = CurveData(
                kind = CurveKind.BEZIER,
                points = curvePoints,
                cyclic = false,
                resolution = CURVE_RESOLUTION,
            ),
            smooth = true,
            closed = false,
        )
    }

    private fun fitCircle(stroke: Stroke, ring: List<StrokePoint>, maxError: Float): Stroke? {
        if (!stroke.closed || ring.size < 8) return null

        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var sumX = 0f
        var sumY = 0f
        for (p in ring) {
            val x = p.position.x
            val y = p.position.y
            minX = minOf(minX, x)
            maxX = maxOf(maxX, x)
            minY = minOf(minY, y)
            maxY = maxOf(maxY, y)
            sumX += x
            sumY += y
        }

        val centerX = (minX + maxX) * 0.5f
        val centerY = (minY + maxY) * 0.5f
        val radiusX = (maxX - minX) * 0.5f
        val radiusY = (maxY - minY) * 0.5f
        if (radiusX <= EPS || radiusY <= EPS) return null

        val axisRatio = minOf(radiusX, radiusY) / maxOf(radiusX, radiusY)
        if (axisRatio < 0.92f) return null

        val meanRadius = (radiusX + radiusY) * 0.5f
        val radialTolerance = maxOf(maxError, meanRadius * 0.04f)
        for (p in ring) {
            val nx = (p.position.x - centerX) / radiusX
            val ny = (p.position.y - centerY) / radiusY
            val radial = sqrt(nx * nx + ny * ny) * meanRadius
            if (abs(radial - meanRadius) > radialTolerance) return null
        }

        val center = Vec2(centerX, centerY)
        val curve = CurvePrimitives.bezierEllipse(center, radiusX, radiusY).copy(
            resolution = CURVE_RESOLUTION,
        )
        val anchors = curve.points.map { cp ->
            anchorStrokePoint(nearestPoint(cp.position, ring), cp.position, nearestPressure(cp.position, ring))
        }
        return stroke.copy(
            points = anchors,
            curve = curve,
            smooth = true,
            closed = true,
        )
    }

    private fun fitGeneral(stroke: Stroke, ring: List<StrokePoint>): Stroke {
        val n = ring.size
        val curvePoints = ArrayList<CurvePoint>(n)

        for (i in ring.indices) {
            val p = ring[i]
            val pos = p.xy()
            val prevIndex = if (stroke.closed) (i - 1 + n) % n else i - 1
            val nextIndex = if (stroke.closed) (i + 1) % n else i + 1
            val prev = ring.getOrNull(prevIndex)?.xy()
            val next = ring.getOrNull(nextIndex)?.xy()

            val (left, right) = when {
                !stroke.closed && i == 0 && next != null -> {
                    pos to lerp(pos, next, 1f / 3f)
                }
                !stroke.closed && i == n - 1 && prev != null -> {
                    lerp(prev, pos, 2f / 3f) to pos
                }
                p.corner && prev != null && next != null -> {
                    val incoming = pos - prev
                    val outgoing = next - pos
                    val inLength = incoming.length().coerceAtLeast(EPS)
                    val outLength = outgoing.length().coerceAtLeast(EPS)
                    val inUnit = incoming.normalized()
                    val outUnit = outgoing.normalized()
                    val leftHandle = pos - inUnit * (inLength / 3f)
                    val rightHandle = pos + outUnit * (outLength / 3f)
                    leftHandle to rightHandle
                }
                prev != null && next != null -> {
                    val tangent = (next - prev) * (1f / 6f)
                    (pos - tangent) to (pos + tangent)
                }
                prev != null -> {
                    val left = lerp(prev, pos, 2f / 3f)
                    left to pos
                }
                next != null -> {
                    pos to lerp(pos, next, 1f / 3f)
                }
                else -> pos to pos
            }

            curvePoints.add(
                CurvePoint(
                    position = pos,
                    left = left,
                    right = right,
                    handleType = HandleType.FREE,
                ),
            )
        }

        return stroke.copy(
            points = ring,
            curve = CurveData(
                kind = CurveKind.BEZIER,
                points = curvePoints,
                cyclic = stroke.closed,
                resolution = CURVE_RESOLUTION,
            ),
            smooth = true,
        )
    }

    private fun anchorStrokePoint(source: StrokePoint, position: Vec2, pressure: Float): StrokePoint =
        source.copy(
            position = Vec3(position.x, position.y, source.position.z),
            pressure = pressure,
            corner = source.corner,
        )

    private fun nearestPoint(position: Vec2, points: List<StrokePoint>): StrokePoint =
        points.minByOrNull { distanceSq(it.xy(), position) } ?: points.first()

    private fun nearestPressure(position: Vec2, points: List<StrokePoint>): Float =
        nearestPoint(position, points).pressure

    private fun distanceToSegment(p: Vec2, a: Vec2, b: Vec2): Float {
        val abx = b.x - a.x
        val aby = b.y - a.y
        val len2 = abx * abx + aby * aby
        if (len2 <= EPS) return distance(p, a)
        val t = (((p.x - a.x) * abx + (p.y - a.y) * aby) / len2).coerceIn(0f, 1f)
        return distance(p, Vec2(a.x + abx * t, a.y + aby * t))
    }

    private fun samePosition(a: StrokePoint, b: StrokePoint): Boolean =
        distanceSq(a.xy(), b.xy()) <= 1e-8f

    private fun distance(a: Vec2, b: Vec2): Float = sqrt(distanceSq(a, b))

    private fun distanceSq(a: Vec2, b: Vec2): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return dx * dx + dy * dy
    }

    private fun lerp(a: Vec2, b: Vec2, t: Float): Vec2 =
        Vec2(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
}
