package com.abhiproooo.cosmos.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Geometry behind the Erase tool.
 *
 * The eraser travels as a capsule: the circle at [from], the circle at [to],
 * and the rectangle swept between them. That makes a fast swipe erase
 * everything between two input samples instead of leaving gaps. Every stroke
 * segment is clipped against the capsule, including the implicit closing
 * segment of a closed ring, and a split boundary receives a linearly
 * interpolated sample (position, z and pressure).
 *
 * Single-point dots (for example airbrush particles) are kept when outside the
 * capsule and removed when touched. Multi-point fill-only shapes are treated as
 * one fill object: an untouched fill is preserved exactly, while touching it
 * removes the whole fill rather than turning it into a corrupt open outline.
 */
object EraserGeometry {

    private const val EPS = 1e-5f

    data class Result(
        val strokes: List<Stroke>,
        val changed: Boolean,
    )

    fun eraseStroke(
        stroke: Stroke,
        from: Vec2,
        to: Vec2,
        radius: Float,
        newId: () -> Long,
    ): Result {
        val r = radius.coerceAtLeast(0f)
        val points = stroke.expandedPoints()
        if (points.isEmpty()) return Result(listOf(stroke), false)

        // Single-point dots (including single-point airbrush fill dots).
        if (points.size == 1) {
            val hit = distanceSqToSegment(points[0].position.xy(), from, to) <= r * r + 1e-6f
            return if (hit) Result(emptyList(), true) else Result(listOf(stroke), false)
        }

        if (stroke.fillOnly) {
            val ring = dropClosingDuplicate(points)
            val hit = fillShapeHit(ring, stroke.holes, from, to, r)
            return if (hit) Result(emptyList(), true) else Result(listOf(stroke), false)
        }

        val closed = stroke.closed
        val geometry = if (closed) dropClosingDuplicate(points) else points
        if (geometry.size <= 1) {
            val hit = distanceSqToSegment(geometry.first().position.xy(), from, to) <= r * r + 1e-6f
            return if (hit) Result(emptyList(), true) else Result(listOf(stroke), false)
        }

        val (runs, touched) = clipStroke(geometry, closed, from, to, r)
        if (!touched) return Result(listOf(stroke), false)

        val result = ArrayList<Stroke>(runs.size)
        for (run in runs) {
            if (run.size < 2) continue
            result.add(
                stroke.copy(
                    id = newId(),
                    points = run,
                    closed = false,
                    curve = null,
                    smooth = false,
                    holes = emptyList(),
                )
            )
        }
        return Result(result, true)
    }

    private fun fillShapeHit(
        ring: List<StrokePoint>,
        holes: List<List<StrokePoint>>,
        from: Vec2,
        to: Vec2,
        radius: Float,
    ): Boolean {
        if (ring.isEmpty()) return false
        if (ring.size == 1) {
            return distanceSqToSegment(ring[0].position.xy(), from, to) <= radius * radius + 1e-6f
        }
        // Fill rings and hole rings are implicitly closed even when the stroke
        // flag is not set. Touching any boundary erases the fill atomically.
        val rings = ArrayList<List<Vec2>>(1 + holes.size)
        rings.add(ring.map { it.position.xy() })
        for (hole in holes) {
            val cleaned = dropClosingDuplicate(hole)
            if (cleaned.size >= 2) {
                val polygon = cleaned.map { it.position.xy() }
                rings.add(polygon)
                for (i in polygon.indices) {
                    val a = polygon[i]
                    val b = polygon[(i + 1) % polygon.size]
                    if (clipSegmentToCapsule(a, b, from, to, radius) != null) return true
                }
            }
        }
        val outer = rings[0]
        for (i in outer.indices) {
            val a = outer[i]
            val b = outer[(i + 1) % outer.size]
            if (clipSegmentToCapsule(a, b, from, to, radius) != null) return true
        }
        if (outer.size >= 3) {
            fun inFill(p: Vec2): Boolean {
                if (!Polygons.contains(outer, p)) return false
                for (i in 1 until rings.size) {
                    if (Polygons.contains(rings[i], p)) return false
                }
                return true
            }
            if (inFill(from) || inFill(to)) return true
        }
        return false
    }

    private fun clipStroke(
        points: List<StrokePoint>,
        closed: Boolean,
        from: Vec2,
        to: Vec2,
        radius: Float,
    ): Pair<List<List<StrokePoint>>, Boolean> {
        val n = points.size
        val segmentCount = if (closed) n else n - 1
        val builder = RunBuilder()
        var touched = false
        for (i in 0 until segmentCount) {
            val a = points[i]
            val b = points[(i + 1) % n]
            val hit = clipSegmentToCapsule(
                a.position.xy(),
                b.position.xy(),
                from,
                to,
                radius,
            )
            if (hit == null) {
                builder.addPiece(a, b)
                continue
            }
            touched = true
            val t0 = hit.first.coerceIn(0f, 1f)
            val t1 = hit.second.coerceIn(0f, 1f)
            if (t0 > EPS) {
                builder.addPiece(a, lerpPoint(a, b, t0))
            }
            if (t1 < 1f - EPS) {
                builder.addPiece(lerpPoint(a, b, t1), b)
            }
            if (t0 <= EPS && t1 >= 1f - EPS) {
                builder.breakRun()
            }
        }
        var runs = builder.finishAll()

        if (closed && runs.size >= 2) {
            val seam = points[0]
            if (samePosition(runs.last().last(), seam) && samePosition(runs.first().first(), seam)) {
                val merged = ArrayList<StrokePoint>(runs.last().size + runs.first().size - 1)
                merged.addAll(runs.last())
                for (k in 1 until runs.first().size) merged.add(runs.first()[k])
                val ordered = ArrayList<List<StrokePoint>>(runs.size - 1)
                ordered.add(merged)
                for (k in 1 until runs.size - 1) ordered.add(runs[k])
                runs = ordered
            }
        }
        return runs to touched
    }

    private class RunBuilder {
        private val runs = ArrayList<MutableList<StrokePoint>>()
        private var current: MutableList<StrokePoint>? = null

        fun addPiece(a: StrokePoint, b: StrokePoint) {
            if (samePosition(a, b)) return
            val cur = current
            if (cur == null) {
                current = mutableListOf(a, b)
            } else if (samePosition(cur.last(), a)) {
                cur.add(b)
            } else {
                finishCurrent()
                current = mutableListOf(a, b)
            }
        }

        fun breakRun() {
            finishCurrent()
        }

        private fun finishCurrent() {
            val cur = current ?: return
            if (cur.size >= 2) runs.add(cur)
            current = null
        }

        fun finishAll(): List<List<StrokePoint>> {
            finishCurrent()
            return runs
        }
    }

    /**
     * Intersection of segment a→b with the capsule around eraser segment
     * from→to, returned as a parameter interval `[tEnter, tExit]` along a→b,
     * or null when the segment never enters the capsule.
     */
    internal fun clipSegmentToCapsule(
        a: Vec2,
        b: Vec2,
        from: Vec2,
        to: Vec2,
        radius: Float,
    ): Pair<Float, Float>? {
        val r = radius.coerceAtLeast(0f)
        val u = b - a
        val d = to - from
        val lengthSq = d.dot(d)
        if (lengthSq < 1e-12f) {
            val iv = clipCircle(a, u, from, r, 0f, 1f) ?: return null
            return iv.first to iv.second
        }

        val s0 = (a - from).dot(d) / lengthSq
        val ds = u.dot(d) / lengthSq
        val cuts = ArrayList<Float>(4)
        cuts.add(0f)
        if (abs(ds) > 1e-12f) {
            val t0 = -s0 / ds
            val t1 = (1f - s0) / ds
            if (t0 > EPS && t0 < 1f - EPS) cuts.add(t0)
            if (t1 > EPS && t1 < 1f - EPS) cuts.add(t1)
        }
        cuts.add(1f)
        cuts.sort()

        val intervals = ArrayList<Pair<Float, Float>>(3)
        for (i in 0 until cuts.size - 1) {
            val lo = cuts[i]
            val hi = cuts[i + 1]
            if (hi < lo - EPS) continue
            val mid = (lo + hi) * 0.5f
            val sector = s0 + ds * mid
            val piece = when {
                sector < 0f -> clipCircle(a, u, from, r, lo, hi)
                sector > 1f -> clipCircle(a, u, to, r, lo, hi)
                else -> clipStrip(a, u, from, to, r, lo, hi)
            }
            if (piece != null) intervals.add(piece)
        }
        if (intervals.isEmpty()) return null
        intervals.sortBy { it.first }
        var enter = intervals[0].first
        var exit = intervals[0].second
        for (i in 1 until intervals.size) {
            val next = intervals[i]
            if (next.first <= exit + EPS) {
                exit = max(exit, next.second)
            } else {
                // A convex capsule can only yield one interval along a line.
                break
            }
        }
        enter = enter.coerceIn(0f, 1f)
        exit = exit.coerceIn(0f, 1f)
        return if (enter <= exit + EPS) enter to exit else null
    }

    private fun clipCircle(
        a: Vec2,
        u: Vec2,
        center: Vec2,
        radius: Float,
        tMin: Float,
        tMax: Float,
    ): Pair<Float, Float>? {
        val fx = a.x - center.x
        val fy = a.y - center.y
        val rr = radius * radius
        val aa = u.dot(u)
        if (aa < 1e-12f) {
            if (fx * fx + fy * fy <= rr + 1e-5f) return tMin to tMax
            return null
        }
        val bb = 2f * (fx * u.x + fy * u.y)
        val cc = fx * fx + fy * fy - rr
        val disc = bb * bb - 4f * aa * cc
        if (disc < 0f) return null
        val sq = sqrt(max(0f, disc))
        val root0 = (-bb - sq) / (2f * aa)
        val root1 = (-bb + sq) / (2f * aa)
        val lo = max(tMin, root0)
        val hi = min(tMax, root1)
        return if (lo <= hi + EPS) lo to hi else null
    }

    private fun clipStrip(
        a: Vec2,
        u: Vec2,
        from: Vec2,
        to: Vec2,
        radius: Float,
        tMin: Float,
        tMax: Float,
    ): Pair<Float, Float>? {
        val d = to - from
        val lengthSq = d.dot(d)
        if (lengthSq < 1e-12f) return null
        val length = sqrt(lengthSq)
        val limit = radius * length
        val h0 = cross(a - from, d)
        val dh = cross(u, d)
        if (abs(dh) < 1e-12f) {
            return if (abs(h0) <= limit + 1e-4f) tMin to tMax else null
        }
        val ta = (-limit - h0) / dh
        val tb = (limit - h0) / dh
        val lo = max(tMin, min(ta, tb))
        val hi = min(tMax, max(ta, tb))
        return if (lo <= hi + EPS) lo to hi else null
    }

    private fun cross(a: Vec2, b: Vec2): Float = a.x * b.y - a.y * b.x

    private fun distanceSqToSegment(p: Vec2, a: Vec2, b: Vec2): Float {
        val ab = b - a
        val len2 = ab.dot(ab)
        if (len2 < 1e-12f) {
            val dx = p.x - a.x
            val dy = p.y - a.y
            return dx * dx + dy * dy
        }
        val t = ((p - a).dot(ab) / len2).coerceIn(0f, 1f)
        val q = Vec2(a.x + ab.x * t, a.y + ab.y * t)
        val dx = p.x - q.x
        val dy = p.y - q.y
        return dx * dx + dy * dy
    }

    private fun lerpPoint(a: StrokePoint, b: StrokePoint, t: Float): StrokePoint = StrokePoint(
        position = Vec3(
            a.position.x + (b.position.x - a.position.x) * t,
            a.position.y + (b.position.y - a.position.y) * t,
            a.position.z + (b.position.z - a.position.z) * t,
        ),
        pressure = a.pressure + (b.pressure - a.pressure) * t,
        corner = if (t <= EPS) a.corner else if (t >= 1f - EPS) b.corner else false,
    )

    private fun dropClosingDuplicate(points: List<StrokePoint>): List<StrokePoint> {
        if (points.size > 1 && samePosition(points.first(), points.last())) {
            return points.subList(0, points.size - 1)
        }
        return points
    }

    private fun samePosition(a: StrokePoint, b: StrokePoint): Boolean {
        val dx = a.position.x - b.position.x
        val dy = a.position.y - b.position.y
        val dz = a.position.z - b.position.z
        return dx * dx + dy * dy + dz * dz <= 1e-10f
    }
}
