package com.abhiproooo.cosmos.core

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Evaluates a simplified [Stroke] as the smooth curve its sparse control points
 * describe.
 *
 * [Stroke.smooth] is only set by [StrokeSimplifier]. Every other stroke keeps
 * its stored polyline exactly as before, so primitives, curves and previously
 * saved shapes are unaffected.
 *
 * Smooth strokes use a centripetal Catmull-Rom spline through the control
 * points. A control point with [StrokePoint.corner] set breaks the curve into
 * separate spans, so a sharp tip is always exactly one anchor and is never
 * rounded. Endpoints are natural breaks; closed strokes wrap around the ring.
 */
object StrokeSmoothing {

    /** Samples generated between two adjacent control points. */
    const val SUBDIVISIONS = 8

    private const val EPS = 1e-4f

    /**
     * Expands [points] into renderable samples. When [closed] is true the ring
     * wraps and the result has no duplicated closing point, matching the
     * ribbon tessellator's closed-ring convention.
     */
    fun expand(points: List<StrokePoint>, closed: Boolean): List<StrokePoint> {
        if (points.size < 3) return points
        val ring = if (closed && samePoint(points.first(), points.last())) {
            points.subList(0, points.size - 1)
        } else {
            points
        }
        if (closed) {
            if (ring.size < 3) return points
            val corners = ring.indices.filter { ring[it].corner }
            if (corners.isEmpty()) return expandCyclicSamples(ring).map { it.point }
            val out = ArrayList<StrokePoint>()
            for (ci in corners.indices) {
                val start = corners[ci]
                val next = corners[(ci + 1) % corners.size]
                val count = if (corners.size == 1) {
                    ring.size + 1
                } else {
                    ((next - start + ring.size) % ring.size) + 1
                }
                val span = List(count) { ring[(start + it) % ring.size] }
                out.addAll(openSpanSamples(span).dropLast(1))
            }
            return out
        }

        val n = points.size
        val breaks = ArrayList<Int>()
        breaks.add(0)
        for (i in 1 until n - 1) {
            if (points[i].corner) breaks.add(i)
        }
        breaks.add(n - 1)
        val out = ArrayList<StrokePoint>()
        for (bi in 0 until breaks.size - 1) {
            val span = points.subList(breaks[bi], breaks[bi + 1] + 1)
            out.addAll(openSpanSamples(span).dropLast(1))
        }
        out.add(points.last())
        return out
    }

    /** Positions of one open Catmull-Rom span, including both endpoints. */
    fun openSpanPositions(ctrl: List<Vec2>, steps: Int = SUBDIVISIONS): List<Vec2> {
        if (ctrl.isEmpty()) return emptyList()
        if (ctrl.size == 1) return ctrl
        if (ctrl.size == 2) {
            return List(steps + 1) { k ->
                lerpVec(ctrl[0], ctrl[1], k.toFloat() / steps)
            }
        }
        val ext = ArrayList<Vec2>(ctrl.size + 2)
        ext.add(Vec2(2f * ctrl[0].x - ctrl[1].x, 2f * ctrl[0].y - ctrl[1].y))
        ext.addAll(ctrl)
        val last = ctrl[ctrl.size - 1]
        val prev = ctrl[ctrl.size - 2]
        ext.add(Vec2(2f * last.x - prev.x, 2f * last.y - prev.y))
        val out = ArrayList<Vec2>((ctrl.size - 1) * steps + 1)
        for (i in 0 until ctrl.size - 1) {
            val p0 = ext[i]
            val p1 = ext[i + 1]
            val p2 = ext[i + 2]
            val p3 = ext[i + 3]
            for (k in 0 until steps) {
                out.add(
                    if (k == 0) p1 else catmull(p0, p1, p2, p3, k.toFloat() / steps)
                )
            }
        }
        out.add(last)
        return out
    }

    /**
     * Positions of a cyclic smooth ring. [corners] are indices into [ctrl] that
     * break the spline. The result is a ring without a duplicated first point.
     */
    fun cyclicPositions(
        ctrl: List<Vec2>,
        corners: List<Int>,
        steps: Int = SUBDIVISIONS,
    ): List<Vec2> {
        val n = ctrl.size
        if (n < 2) return ctrl
        val out = ArrayList<Vec2>()
        if (corners.isEmpty()) {
            for (i in 0 until n) {
                val p0 = ctrl[(i - 1 + n) % n]
                val p1 = ctrl[i]
                val p2 = ctrl[(i + 1) % n]
                val p3 = ctrl[(i + 2) % n]
                for (k in 0 until steps) {
                    out.add(
                        if (k == 0) p1 else catmull(p0, p1, p2, p3, k.toFloat() / steps)
                    )
                }
            }
            return out
        }
        for (ci in corners.indices) {
            val start = corners[ci]
            val next = corners[(ci + 1) % corners.size]
            val count = if (corners.size == 1) {
                n + 1
            } else {
                ((next - start + n) % n) + 1
            }
            val span = List(count) { ctrl[(start + it) % n] }
            val sampled = openSpanPositions(span, steps)
            out.addAll(sampled.dropLast(1))
        }
        return out
    }

    /** Catmull-Rom evaluation used by both the expander and the simplifier. */
    fun catmull(p0: Vec2, p1: Vec2, p2: Vec2, p3: Vec2, u: Float): Vec2 {
        val d01 = sqrt(max(dist(p0, p1), EPS))
        val d12 = sqrt(max(dist(p1, p2), EPS))
        val d23 = sqrt(max(dist(p2, p3), EPS))
        val t0 = 0f
        val t1 = t0 + d01
        val t2 = t1 + d12
        val t3 = t2 + d23
        val t = t1 + (t2 - t1) * u
        val a1 = lerpAt(p0, p1, t0, t1, t)
        val a2 = lerpAt(p1, p2, t1, t2, t)
        val a3 = lerpAt(p2, p3, t2, t3, t)
        val b1 = lerpAt(a1, a2, t0, t2, t)
        val b2 = lerpAt(a2, a3, t1, t3, t)
        return lerpAt(b1, b2, t1, t2, t)
    }

    fun dist(a: Vec2, b: Vec2): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return sqrt(dx * dx + dy * dy)
    }

    private fun lerpVec(a: Vec2, b: Vec2, t: Float): Vec2 =
        Vec2(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)

    private fun lerpAt(a: Vec2, b: Vec2, ta: Float, tb: Float, t: Float): Vec2 {
        val span = tb - ta
        val w = if (span > 1e-9f) (t - ta) / span else 0f
        return Vec2(a.x + (b.x - a.x) * w, a.y + (b.y - a.y) * w)
    }

    /** One expanded sample plus the control segment (anchor i to i+1) it belongs to. */
    data class AnchorSample(val point: StrokePoint, val anchorSegment: Int)

    private fun expandCyclicSamples(ring: List<StrokePoint>): List<AnchorSample> {
        val n = ring.size
        val out = ArrayList<AnchorSample>(n * SUBDIVISIONS)
        for (i in 0 until n) {
            val a = ring[(i - 1 + n) % n]
            val b = ring[i]
            val c = ring[(i + 1) % n]
            val d = ring[(i + 2) % n]
            for (k in 0 until SUBDIVISIONS) {
                val sample = if (k == 0) {
                    b
                } else {
                    val u = k.toFloat() / SUBDIVISIONS
                    val pos = catmull(a.xy(), b.xy(), c.xy(), d.xy(), u)
                    StrokePoint(
                        position = Vec3(
                            pos.x,
                            pos.y,
                            b.position.z + (c.position.z - b.position.z) * u,
                        ),
                        pressure = b.pressure + (c.pressure - b.pressure) * u,
                    )
                }
                out.add(AnchorSample(sample, i))
            }
        }
        return out
    }

    /**
     * Same geometry as [expand], but each sample remembers which control
     * segment it came from. Used by hit-testing and the edit overlay to map a
     * tap on the smooth rendered curve back to an editable anchor pair.
     */
    fun expandSmoothAnchored(points: List<StrokePoint>, closed: Boolean): List<AnchorSample> {
        if (points.isEmpty()) return emptyList()
        if (points.size < 3) {
            return points.mapIndexed { i, p ->
                AnchorSample(p, if (points.size <= 2) 0 else i.coerceAtMost(points.size - 2))
            }
        }
        val ring = if (closed && samePoint(points.first(), points.last())) {
            points.subList(0, points.size - 1)
        } else {
            points
        }
        if (closed) {
            if (ring.size < 3) return points.map { AnchorSample(it, 0) }
            val corners = ring.indices.filter { ring[it].corner }
            if (corners.isEmpty()) return expandCyclicSamples(ring)
            val out = ArrayList<AnchorSample>()
            for (ci in corners.indices) {
                val start = corners[ci]
                val next = corners[(ci + 1) % corners.size]
                val count = if (corners.size == 1) {
                    ring.size + 1
                } else {
                    ((next - start + ring.size) % ring.size) + 1
                }
                val span = List(count) { ring[(start + it) % ring.size] }
                for (sample in openSpanAnchored(span, start).dropLast(1)) {
                    out.add(
                        AnchorSample(
                            sample.point,
                            (sample.anchorSegment % ring.size + ring.size) % ring.size,
                        )
                    )
                }
            }
            return out
        }

        val n = points.size
        val breaks = ArrayList<Int>()
        breaks.add(0)
        for (i in 1 until n - 1) {
            if (points[i].corner) breaks.add(i)
        }
        breaks.add(n - 1)
        val out = ArrayList<AnchorSample>()
        for (bi in 0 until breaks.size - 1) {
            val start = breaks[bi]
            val span = points.subList(start, breaks[bi + 1] + 1)
            out.addAll(openSpanAnchored(span, start).dropLast(1))
        }
        out.add(AnchorSample(points.last(), n - 2))
        return out
    }

    private fun openSpanAnchored(span: List<StrokePoint>, baseSegment: Int): List<AnchorSample> {
        val m = span.size
        if (m <= 1) return listOf(AnchorSample(span[0], baseSegment))
        val out = ArrayList<AnchorSample>((m - 1) * SUBDIVISIONS + 1)
        if (m == 2) {
            val a = span[0]
            val b = span[1]
            for (k in 0..SUBDIVISIONS) {
                val sample = if (k == 0) {
                    a
                } else if (k == SUBDIVISIONS) {
                    b
                } else {
                    val u = k.toFloat() / SUBDIVISIONS
                    StrokePoint(
                        position = Vec3(
                            a.position.x + (b.position.x - a.position.x) * u,
                            a.position.y + (b.position.y - a.position.y) * u,
                            a.position.z + (b.position.z - a.position.z) * u,
                        ),
                        pressure = a.pressure + (b.pressure - a.pressure) * u,
                    )
                }
                out.add(AnchorSample(sample, baseSegment))
            }
            return out
        }

        val pos = span.map { it.xy() }
        val ext = ArrayList<Vec2>(m + 2)
        ext.add(Vec2(2f * pos[0].x - pos[1].x, 2f * pos[0].y - pos[1].y))
        ext.addAll(pos)
        ext.add(Vec2(2f * pos[m - 1].x - pos[m - 2].x, 2f * pos[m - 1].y - pos[m - 2].y))
        for (i in 0 until m - 1) {
            val a = span[i]
            val b = span[i + 1]
            for (k in 0 until SUBDIVISIONS) {
                val sample = if (k == 0) {
                    a
                } else {
                    val u = k.toFloat() / SUBDIVISIONS
                    val p = catmull(ext[i], ext[i + 1], ext[i + 2], ext[i + 3], u)
                    StrokePoint(
                        position = Vec3(
                            p.x,
                            p.y,
                            a.position.z + (b.position.z - a.position.z) * u,
                        ),
                        pressure = a.pressure + (b.pressure - a.pressure) * u,
                    )
                }
                out.add(AnchorSample(sample, baseSegment + i))
            }
        }
        out.add(AnchorSample(span[m - 1], baseSegment + m - 2))
        return out
    }

    private fun openSpanSamples(span: List<StrokePoint>): List<StrokePoint> =
        openSpanAnchored(span, 0).map { it.point }

    private fun samePoint(a: StrokePoint, b: StrokePoint): Boolean {
        val dx = a.position.x - b.position.x
        val dy = a.position.y - b.position.y
        val dz = a.position.z - b.position.z
        return dx * dx + dy * dy + dz * dz <= 1e-6f
    }
}

/**
 * The renderable samples of this stroke. Simplified strokes are expanded from
 * their sparse control points; every other stroke keeps its stored points.
 */
fun Stroke.expandedPoints(): List<StrokePoint> = when {
    BezierFitter.isFitted(this) -> BezierFitter.expandFitted(this)
    smooth && curve == null -> StrokeSmoothing.expand(points, closed)
    else -> points
}

/**
 * Expanded geometry paired with the control segment each sample belongs to.
 * For plain strokes this is the stored polyline (without a duplicated closing
 * point); for smooth strokes it is the same curve as [expandedPoints].
 */
fun Stroke.expandedAnchored(): List<StrokeSmoothing.AnchorSample> {
    if (smooth && curve == null) return StrokeSmoothing.expandSmoothAnchored(points, closed)
    val pts = points
    if (pts.isEmpty()) return emptyList()
    val last = if (closed && pts.size > 1 && samePosition(pts.first(), pts.last())) pts.size - 1 else pts.size
    val closedRing = closed && last == pts.size && pts.size > 1
    val out = ArrayList<StrokeSmoothing.AnchorSample>(last)
    for (i in 0 until last) {
        val anchor = when {
            i < pts.size - 1 -> i
            closedRing -> i
            else -> (pts.size - 2).coerceAtLeast(0)
        }
        out.add(StrokeSmoothing.AnchorSample(pts[i], anchor))
    }
    return out
}

private fun samePosition(a: StrokePoint, b: StrokePoint): Boolean {
    val dx = a.position.x - b.position.x
    val dy = a.position.y - b.position.y
    val dz = a.position.z - b.position.z
    return dx * dx + dy * dy + dz * dz <= 1e-6f
}

/**
 * Automatic adaptive point simplification for freehand strokes.
 *
 * The goal is a small editable point set that still looks like what was drawn:
 * - a straight line keeps 3–5 evenly spaced points (never fewer than 3);
 * - a smooth curve keeps the anchors needed to stay within [tolerance];
 * - a sharp tip is detected as a corner and kept as exactly one anchor, with
 *   the smooth interpolation broken there so it is never rounded away;
 * - isolated wobble is smoothed out before fitting.
 *
 * Closed loops are simplified as rings; dots stay single points. Curve-backed
 * strokes and fill-only objects are never modified.
 */
object StrokeSimplifier {

    const val MIN_STRAIGHT_POINTS = 3
    const val MAX_STRAIGHT_POINTS = 5

    private const val CORNER_ANGLE_DEGREES = 55f
    private const val SMOOTH_PASSES = 2
    private const val SUBDIVISIONS = StrokeSmoothing.SUBDIVISIONS

    private fun dist(a: Vec2, b: Vec2): Float = StrokeSmoothing.dist(a, b)

    /**
     * Simplifies [stroke] using a screen-space tolerance in world units.
     *
     * Returns a copy with [Stroke.smooth] set when the stroke was simplified;
     * an untouched curve, fill or dot is returned unchanged.
     */
    fun simplify(stroke: Stroke, tolerance: Float): Stroke {
        if (stroke.curve != null || stroke.fillOnly) return stroke
        val width = stroke.settings.width.coerceAtLeast(0.5f)
        val tol = tolerance.coerceAtLeast(0.1f)
        val raw = dedupe(stroke.points, maxOf(0.12f, width * 0.02f))
        if (raw.isEmpty()) return stroke
        if (raw.size == 1) {
            return stroke.copy(points = raw, closed = false, smooth = false)
        }
        if (stroke.closed) {
            var ring = raw
            if (ring.size > 1 && dist(ring.first().xy(), ring.last().xy()) <= maxOf(0.5f, width * 0.05f)) {
                ring = ring.dropLast(1)
            }
            if (ring.size >= 3) return simplifyClosed(ring, tol, width, stroke)
            return simplifyOpen(ring, tol, width, stroke.copy(closed = false))
        }
        return simplifyOpen(raw, tol, width, stroke)
    }

    private fun simplifyOpen(
        raw: List<StrokePoint>,
        tolerance: Float,
        width: Float,
        stroke: Stroke,
    ): Stroke {
        val n = raw.size
        if (n <= 1) return stroke.copy(points = raw, closed = false, smooth = false)
        if (n == 2) return resampleStraight(raw, stroke)
        val rawPos = raw.map { it.xy() }
        val corners = detectCorners(rawPos, closed = false, width = width)
        val cornerSet = corners.toSet()
        val smooth = presmooth(raw, closed = false, pinned = cornerSet)
        val pos = smooth.mapIndexed { i, p -> if (i in cornerSet) rawPos[i] else p }

        val selected = BooleanArray(n)
        selected[0] = true
        selected[n - 1] = true
        for (c in corners) selected[c] = true

        val bounds = ArrayList<Int>(corners.size + 2)
        bounds.add(0)
        bounds.addAll(corners)
        bounds.add(n - 1)
        for (bi in 0 until bounds.size - 1) {
            val a = bounds[bi]
            val b = bounds[bi + 1]
            val m = b - a + 1
            if (m < 3) continue
            val sub = pos.subList(a, b + 1)
            val local = mutableListOf(0, m - 1)
            fitOpenSpan(sub, local, tolerance)
            if (local.size == 2) {
                addCoherenceApex(sub, local, tolerance)
                if (local.size > 2) fitOpenSpan(sub, local, tolerance)
            }
            for (j in local) selected[a + j] = true
        }

        val indices = (0 until n).filter { selected[it] }
        if (indices.size == 2 && corners.isEmpty()) {
            return resampleStraight(raw, stroke)
        }
        val out = indices.map { i ->
            val base = raw[i]
            val p = if (i in cornerSet || i == 0 || i == n - 1) {
                base.position
            } else {
                Vec3(smooth[i].x, smooth[i].y, base.position.z)
            }
            base.copy(position = p, corner = i in cornerSet)
        }
        return stroke.copy(points = out, closed = false, smooth = true)
    }

    private fun simplifyClosed(
        raw: List<StrokePoint>,
        tolerance: Float,
        width: Float,
        stroke: Stroke,
    ): Stroke {
        val n = raw.size
        if (n < 3) return stroke.copy(points = raw, closed = false, smooth = false)
        val rawPos = raw.map { it.xy() }
        val corners = detectCorners(rawPos, closed = true, width = width)
        val cornerSet = corners.toSet()
        val smooth = presmooth(raw, closed = true, pinned = cornerSet)
        val pos = smooth.mapIndexed { i, p -> if (i in cornerSet) rawPos[i] else p }

        val chosen = sortedSetOf<Int>()
        chosen.addAll(corners)
        if (chosen.size < 3) {
            for (k in 0 until 3) {
                chosen.add(((k.toFloat() / 3f) * n).roundToInt() % n)
            }
        }
        val selected = chosen.toMutableList()
        while (true) {
            val ctrl = selected.map { pos[it] }
            val localCorners = selected.indices.filter { selected[it] in cornerSet }
            val ring = StrokeSmoothing.cyclicPositions(ctrl, localCorners, SUBDIVISIONS)
            if (ring.isEmpty()) break
            var maxDist = -1f
            var addIndex = -1
            for (i in 0 until n) {
                if (i in selected) continue
                val d = distanceToPolyline(pos[i], ring, closed = true)
                if (d > maxDist) {
                    maxDist = d
                    addIndex = i
                }
            }
            if (maxDist <= tolerance || addIndex < 0) break
            selected.add(addIndex)
            selected.sort()
            if (selected.size == n) break
        }

        val out = selected.map { i ->
            val base = raw[i]
            val p = if (i in cornerSet) {
                base.position
            } else {
                Vec3(smooth[i].x, smooth[i].y, base.position.z)
            }
            base.copy(position = p, corner = i in cornerSet)
        }
        return stroke.copy(points = out, closed = true, smooth = true)
    }

    private fun resampleStraight(raw: List<StrokePoint>, stroke: Stroke): Stroke {
        val first = raw.first()
        val last = raw.last()
        val chord = dist(first.xy(), last.xy())
        if (chord < 1e-3f) {
            return stroke.copy(points = listOf(first), closed = false, smooth = false)
        }
        val count = when {
            chord > 240f -> 5
            chord > 90f -> 4
            else -> 3
        }.coerceIn(MIN_STRAIGHT_POINTS, MAX_STRAIGHT_POINTS)
        val out = ArrayList<StrokePoint>(count)
        for (i in 0 until count) {
            val t = i.toFloat() / (count - 1).toFloat()
            val pos = Vec3(
                first.position.x + (last.position.x - first.position.x) * t,
                first.position.y + (last.position.y - first.position.y) * t,
                first.position.z + (last.position.z - first.position.z) * t,
            )
            val pressure = first.pressure + (last.pressure - first.pressure) * t
            out.add(
                StrokePoint(
                    position = pos,
                    pressure = pressure,
                    weldId = when (i) {
                        0 -> first.weldId
                        count - 1 -> last.weldId
                        else -> null
                    },
                    corner = false,
                )
            )
        }
        return stroke.copy(points = out, closed = false, smooth = true)
    }

    private fun fitOpenSpan(sub: List<Vec2>, local: MutableList<Int>, tolerance: Float) {
        while (true) {
            if (sub.size <= 2 || local.size >= sub.size) return
            val ctrl = local.map { sub[it] }
            val curve = StrokeSmoothing.openSpanPositions(ctrl, SUBDIVISIONS)
            var maxDist = -1f
            var addIndex = -1
            for (j in 1 until sub.size - 1) {
                if (j in local) continue
                val d = distanceToPolyline(sub[j], curve, closed = false)
                if (d > maxDist) {
                    maxDist = d
                    addIndex = j
                }
            }
            if (maxDist <= tolerance || addIndex < 0) return
            local.add(addIndex)
            local.sort()
        }
    }

    /** Keeps one interior anchor on a small one-sided bow even when under tolerance. */
    private fun addCoherenceApex(
        sub: List<Vec2>,
        local: MutableList<Int>,
        tolerance: Float,
    ) {
        val m = sub.size
        if (m < 3) return
        val a = sub[0]
        val b = sub[m - 1]
        val vx = b.x - a.x
        val vy = b.y - a.y
        val len2 = vx * vx + vy * vy
        if (len2 <= 1e-9f) return
        val len = sqrt(len2)
        val signed = FloatArray(m)
        var maxAbs = 0f
        var apex = -1
        for (j in 1 until m - 1) {
            val cr = ((sub[j].x - a.x) * vy - (sub[j].y - a.y) * vx) / len
            signed[j] = cr
            if (abs(cr) > maxAbs) {
                maxAbs = abs(cr)
                apex = j
            }
        }
        if (maxAbs <= tolerance * 0.35f || apex < 0) return
        val side = if (signed[apex] > 0f) 1f else -1f
        var same = 0
        var opposite = 0
        for (j in 1 until m - 1) {
            val v = signed[j] * side
            if (v > tolerance * 0.12f) same++
            if (v < -tolerance * 0.12f) opposite++
        }
        if (same >= max(1, opposite * 3)) {
            local.add(apex)
            local.sort()
        }
    }

    private fun detectCorners(pos: List<Vec2>, closed: Boolean, width: Float): List<Int> {
        val n = pos.size
        if (n < 3) return emptyList()
        val window = maxOf(width * 1.5f, 6f)
        val cum = FloatArray(n)
        for (i in 1 until n) cum[i] = cum[i - 1] + dist(pos[i - 1], pos[i])
        val total = if (closed) cum[n - 1] + dist(pos[n - 1], pos[0]) else cum[n - 1]
        if (total <= 1e-4f) return emptyList()

        fun ringArc(i: Int, j: Int): Float {
            val d = abs(cum[i] - cum[j])
            return min(d, total - d)
        }

        val candidates = ArrayList<Pair<Float, Int>>()
        val first = if (closed) 0 else 1
        val lastExclusive = if (closed) n else n - 1
        for (i in first until lastExclusive) {
            if (!closed) {
                if (cum[i] < window * 0.5f || total - cum[i] < window * 0.5f) continue
            }
            var j = i
            var left = 0f
            if (closed) {
                var steps = 0
                while (left < window && steps < n - 1) {
                    val nj = (j - 1 + n) % n
                    left += dist(pos[nj], pos[j])
                    j = nj
                    steps++
                }
            } else {
                while (j > 0 && left < window) {
                    left += dist(pos[j], pos[j - 1])
                    j--
                }
            }
            if (left < window * 0.5f) continue

            var k = i
            var right = 0f
            if (closed) {
                var steps = 0
                while (right < window && steps < n - 1) {
                    val nk = (k + 1) % n
                    right += dist(pos[k], pos[nk])
                    k = nk
                    steps++
                }
            } else {
                while (k < n - 1 && right < window) {
                    right += dist(pos[k], pos[k + 1])
                    k++
                }
            }
            if (right < window * 0.5f) continue

            val ax = pos[i].x - pos[j].x
            val ay = pos[i].y - pos[j].y
            val bx = pos[k].x - pos[i].x
            val by = pos[k].y - pos[i].y
            val la = sqrt(ax * ax + ay * ay)
            val lb = sqrt(bx * bx + by * by)
            if (la < 1e-5f || lb < 1e-5f) continue
            val cosine = ((ax * bx + ay * by) / (la * lb)).coerceIn(-1f, 1f)
            val angle = (acos(cosine) * 180.0 / Math.PI).toFloat()
            if (angle >= CORNER_ANGLE_DEGREES) candidates.add(angle to i)
        }

        candidates.sortWith(
            compareByDescending<Pair<Float, Int>> { it.first }.thenBy { it.second }
        )
        val gap = maxOf(width * 2f, 14f)
        val corners = ArrayList<Int>()
        for ((_, i) in candidates) {
            val ok = corners.all { c ->
                val d = if (closed) ringArc(i, c) else abs(cum[i] - cum[c])
                d >= gap
            }
            if (ok) corners.add(i)
        }
        corners.sort()
        return corners
    }

    private fun presmooth(
        raw: List<StrokePoint>,
        closed: Boolean,
        pinned: Set<Int> = emptySet(),
    ): List<Vec2> {
        var out = raw.map { it.xy() }
        val n = out.size
        repeat(SMOOTH_PASSES) {
            val next = out.toMutableList()
            for (i in 0 until n) {
                if (i in pinned) continue
                if (!closed && (i == 0 || i == n - 1)) continue
                val prev = out[(i - 1 + n) % n]
                val cur = out[i]
                val after = out[(i + 1) % n]
                next[i] = Vec2(
                    (prev.x + 2f * cur.x + after.x) * 0.25f,
                    (prev.y + 2f * cur.y + after.y) * 0.25f,
                )
            }
            out = next
        }
        return out
    }

    private fun dedupe(points: List<StrokePoint>, minDist: Float): List<StrokePoint> {
        val min2 = minDist * minDist
        val out = ArrayList<StrokePoint>(points.size)
        for (p in points) {
            val last = out.lastOrNull()
            if (last == null) {
                out.add(p)
            } else {
                val dx = p.position.x - last.position.x
                val dy = p.position.y - last.position.y
                if (dx * dx + dy * dy > min2) out.add(p)
            }
        }
        return out
    }

    private fun distanceToPolyline(p: Vec2, poly: List<Vec2>, closed: Boolean): Float {
        if (poly.isEmpty()) return 0f
        if (poly.size == 1) return StrokeSmoothing.dist(p, poly[0])
        var best = Float.MAX_VALUE
        val segments = if (closed) poly.size else poly.size - 1
        for (i in 0 until segments) {
            val a = poly[i]
            val b = poly[(i + 1) % poly.size]
            val d = distanceToSegment(p, a, b)
            if (d < best) best = d
        }
        return best
    }

    private fun distanceToSegment(p: Vec2, a: Vec2, b: Vec2): Float {
        val abx = b.x - a.x
        val aby = b.y - a.y
        val len2 = abx * abx + aby * aby
        if (len2 < 1e-9f) return StrokeSmoothing.dist(p, a)
        val t = (((p.x - a.x) * abx + (p.y - a.y) * aby) / len2).coerceIn(0f, 1f)
        val cx = a.x + abx * t
        val cy = a.y + aby * t
        val dx = p.x - cx
        val dy = p.y - cy
        return sqrt(dx * dx + dy * dy)
    }
}
