package com.abhiproooo.cosmos.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** One crossing between two segments; [t] is along a→b, [u] along c→d. */
data class SegmentHit(val point: Vec2, val t: Float, val u: Float)

/**
 * Small, dependency-free 2D polygon helpers shared by the fill, trim and carver
 * tools. Everything works on open rings: the final point is never a repeat of
 * the first, and the ring is closed implicitly.
 */
object Polygons {

    const val EPS = 1e-4f

    fun signedArea(ring: List<Vec2>): Float {
        if (ring.size < 3) return 0f
        var sum = 0f
        var j = ring.size - 1
        for (i in ring.indices) {
            sum += ring[j].x * ring[i].y - ring[i].x * ring[j].y
            j = i
        }
        return sum * 0.5f
    }

    fun centroid(ring: List<Vec2>): Vec2 {
        if (ring.isEmpty()) return Vec2.ZERO
        var x = 0f
        var y = 0f
        for (p in ring) {
            x += p.x
            y += p.y
        }
        return Vec2(x / ring.size, y / ring.size)
    }

    /** Even-odd point in polygon test. Boundary points are unspecified. */
    fun contains(ring: List<Vec2>, point: Vec2): Boolean {
        if (ring.size < 3) return false
        var inside = false
        var j = ring.size - 1
        for (i in ring.indices) {
            val xi = ring[i].x
            val yi = ring[i].y
            val xj = ring[j].x
            val yj = ring[j].y
            val crosses = (yi > point.y) != (yj > point.y) &&
                point.x < (xj - xi) * (point.y - yi) /
                ((yj - yi).let { if (abs(it) < 1e-9f) 1e-9f else it }) + xi
            if (crosses) inside = !inside
            j = i
        }
        return inside
    }

    fun segmentIntersection(a: Vec2, b: Vec2, c: Vec2, d: Vec2): SegmentHit? {
        val rx = b.x - a.x
        val ry = b.y - a.y
        val sx = d.x - c.x
        val sy = d.y - c.y
        val denom = rx * sy - ry * sx
        if (abs(denom) < 1e-9f) return null
        val qx = c.x - a.x
        val qy = c.y - a.y
        val t = (qx * sy - qy * sx) / denom
        val u = (qx * ry - qy * rx) / denom
        if (t < -EPS || t > 1f + EPS || u < -EPS || u > 1f + EPS) return null
        return SegmentHit(Vec2(a.x + rx * t, a.y + ry * t), t, u)
    }

    fun distanceToSegment(point: Vec2, a: Vec2, b: Vec2): Float {
        val abx = b.x - a.x
        val aby = b.y - a.y
        val len2 = abx * abx + aby * aby
        if (len2 < 1e-9f) return sqrt((point.x - a.x) * (point.x - a.x) + (point.y - a.y) * (point.y - a.y))
        val t = (((point.x - a.x) * abx + (point.y - a.y) * aby) / len2).coerceIn(0f, 1f)
        val dx = point.x - (a.x + abx * t)
        val dy = point.y - (a.y + aby * t)
        return sqrt(dx * dx + dy * dy)
    }

    fun same(a: Vec2, b: Vec2, epsilon: Float = 1e-3f): Boolean =
        abs(a.x - b.x) <= epsilon && abs(a.y - b.y) <= epsilon

    /** Drops the explicit closing point and consecutive duplicates. */
    fun cleanRing(points: List<Vec2>): List<Vec2> {
        val out = ArrayList<Vec2>(points.size)
        for (p in points) {
            val last = out.lastOrNull()
            if (last == null || !same(last, p, 1e-5f)) out.add(p)
        }
        if (out.size > 1 && same(out.first(), out.last(), 1e-5f)) out.removeAt(out.size - 1)
        return out
    }

    fun strokeRing(points: List<StrokePoint>): List<Vec2> = cleanRing(points.map { it.xy() })

    fun bounds(rings: List<List<Vec2>>): Bounds? {
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var any = false
        for (ring in rings) {
            for (p in ring) {
                minX = min(minX, p.x)
                minY = min(minY, p.y)
                maxX = max(maxX, p.x)
                maxY = max(maxY, p.y)
                any = true
            }
        }
        return if (any) Bounds(minX, minY, maxX, maxY) else null
    }

    data class Bounds(val minX: Float, val minY: Float, val maxX: Float, val maxY: Float) {
        val width: Float get() = maxX - minX
        val height: Float get() = maxY - minY
        val center: Vec2 get() = Vec2((minX + maxX) * 0.5f, (minY + maxY) * 0.5f)
    }

    /** Clips a ring to an axis-aligned rectangle (Sutherland–Hodgman). */
    fun clipToRect(
        ring: List<Vec2>,
        minX: Float,
        minY: Float,
        maxX: Float,
        maxY: Float,
    ): List<Vec2> {
        if (ring.size < 3 || minX >= maxX || minY >= maxY) return emptyList()
        var poly = ring
        fun clip(
            inside: (Vec2) -> Boolean,
            intersect: (Vec2, Vec2) -> Vec2,
        ): List<Vec2> {
            if (poly.isEmpty()) return poly
            val out = ArrayList<Vec2>(poly.size + 2)
            var prev = poly.last()
            var prevIn = inside(prev)
            for (cur in poly) {
                val curIn = inside(cur)
                if (curIn) {
                    if (!prevIn) out.add(intersect(prev, cur))
                    out.add(cur)
                } else if (prevIn) {
                    out.add(intersect(prev, cur))
                }
                prev = cur
                prevIn = curIn
            }
            return cleanRing(out)
        }
        fun xAt(a: Vec2, b: Vec2, x: Float): Float =
            if (abs(b.x - a.x) < 1e-9f) x else {
                val t = ((x - a.x) / (b.x - a.x)).coerceIn(0f, 1f)
                a.y + (b.y - a.y) * t
            }
        fun yAt(a: Vec2, b: Vec2, y: Float): Float =
            if (abs(b.y - a.y) < 1e-9f) y else {
                val t = ((y - a.y) / (b.y - a.y)).coerceIn(0f, 1f)
                a.x + (b.x - a.x) * t
            }
        poly = clip({ it.x >= minX }) { a, b -> Vec2(minX, xAt(a, b, minX)) }
        poly = clip({ it.x <= maxX }) { a, b -> Vec2(maxX, xAt(a, b, maxX)) }
        poly = clip({ it.y >= minY }) { a, b -> Vec2(yAt(a, b, minY), minY) }
        poly = clip({ it.y <= maxY }) { a, b -> Vec2(yAt(a, b, maxY), maxY) }
        return if (poly.size >= 3 && abs(signedArea(poly)) > 1e-4f) poly else emptyList()
    }

    /** Ramer–Douglas–Peucker polyline simplification (closed ring aware). */
    fun simplify(points: List<Vec2>, epsilon: Float): List<Vec2> {
        if (points.size < 3 || epsilon <= 0f) return points
        val keep = BooleanArray(points.size)
        keep[0] = true
        keep[points.size - 1] = true
        simplifyRange(points, 0, points.size - 1, epsilon, keep)
        val out = ArrayList<Vec2>(points.size)
        for (i in points.indices) if (keep[i]) out.add(points[i])
        return out
    }

    private fun simplifyRange(
        points: List<Vec2>,
        from: Int,
        to: Int,
        epsilon: Float,
        keep: BooleanArray,
    ) {
        if (to <= from + 1) return
        var maxDistance = 0f
        var index = from
        val a = points[from]
        val b = points[to]
        for (i in from + 1 until to) {
            val d = distanceToSegment(points[i], a, b)
            if (d > maxDistance) {
                maxDistance = d
                index = i
            }
        }
        if (maxDistance > epsilon) {
            keep[index] = true
            simplifyRange(points, from, index, epsilon, keep)
            simplifyRange(points, index, to, epsilon, keep)
        }
    }
}
