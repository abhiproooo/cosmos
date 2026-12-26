package com.abhiproooo.cosmos.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Freehand Fill loop support.
 *
 * Blender's Fill tool also accepts a freehand drag that closes on itself: the
 * traced path acts as a temporary boundary (drawn as a dotted preview) and the
 * region enclosed by it is filled on release, without the preview path itself
 * becoming a permanent stroke. This helper recognises such a loop, builds a
 * temporary closed boundary stroke for region solving, and samples interior
 * seeds so every sub-region enclosed by the loop is filled.
 */
object FreehandFill {

    /**
     * True when [path] reads as a freehand closed loop rather than a drag path
     * across existing regions: the end returns near the start and the path
     * encloses a meaningful fraction of its bounding box.
     */
    fun isClosedLoop(path: List<Vec2>): Boolean {
        if (path.size < 4) return false
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (p in path) {
            if (p.x < minX) minX = p.x
            if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
        }
        val w = maxX - minX
        val h = maxY - minY
        if (w <= 1e-4f || h <= 1e-4f) return false
        val extent = max(w, h)
        val gapX = path.last().x - path.first().x
        val gapY = path.last().y - path.first().y
        val gapLimit = extent * 0.55f
        if (gapX * gapX + gapY * gapY > gapLimit * gapLimit) return false
        val area = abs(signedArea(path))
        return area >= w * h * 0.12f
    }

    /** Area of the polygon formed by closing [path] from its last point to its first. */
    fun signedArea(path: List<Vec2>): Float {
        if (path.size < 3) return 0f
        var sum = 0f
        for (i in path.indices) {
            val a = path[i]
            val b = path[(i + 1) % path.size]
            sum += a.x * b.y - b.x * a.y
        }
        return sum * 0.5f
    }

    /** Closed temporary boundary stroke representing the freehand fill loop. */
    fun toBoundaryStroke(path: List<Vec2>, z: Float = 0f): Stroke = Stroke(
        id = -1L,
        points = path.map { StrokePoint(Vec3(it.x, it.y, z), 1f) },
        settings = StrokeSettings(width = 0f),
        closed = true,
        fillOnly = false,
    )

    /**
     * Seeds guaranteed to fall inside a closed loop. A coarse interior grid
     * catches most shapes; scanline midpoints are added so very thin loops
     * (such as eye bags) still receive seeds along their centre.
     */
    fun interiorSeeds(path: List<Vec2>, grid: Int = 10): List<Vec2> {
        if (path.size < 3) return emptyList()
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (p in path) {
            if (p.x < minX) minX = p.x
            if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
        }
        val w = maxX - minX
        val h = maxY - minY
        if (w <= 1e-4f || h <= 1e-4f) return emptyList()
        val out = ArrayList<Vec2>()
        // Grid samples at cell centres, avoiding exact vertex rows/columns.
        val n = grid.coerceIn(2, 24)
        for (iy in 0 until n) {
            val y = minY + (iy + 0.5f) / n * h
            for (ix in 0 until n) {
                val x = minX + (ix + 0.5f) / n * w
                val p = Vec2(x, y)
                if (pointInPolygon(p, path) && !nearBoundary(p, path, min(w, h) * 0.01f)) {
                    out.add(p)
                }
            }
        }
        // Scanlines supply interior points for thin loops the grid can miss.
        val rows = 12
        for (i in 0 until rows) {
            val y = minY + (i + 0.5f) / rows * h
            val xs = ArrayList<Float>()
            for (j in path.indices) {
                val a = path[j]
                val b = path[(j + 1) % path.size]
                val crosses = (a.y <= y && b.y > y) || (b.y <= y && a.y > y)
                if (!crosses) continue
                val t = (y - a.y) / (b.y - a.y)
                xs.add(a.x + (b.x - a.x) * t)
            }
            xs.sort()
            var k = 0
            while (k + 1 < xs.size) {
                val mid = (xs[k] + xs[k + 1]) * 0.5f
                k += 2
                val p = Vec2(mid, y)
                if (pointInPolygon(p, path)) out.add(p)
            }
        }
        return out.distinct()
    }

    fun pointInPolygon(point: Vec2, polygon: List<Vec2>): Boolean {
        if (polygon.size < 3) return false
        var inside = false
        var j = polygon.size - 1
        for (i in polygon.indices) {
            val a = polygon[i]
            val b = polygon[j]
            val crosses = (a.y > point.y) != (b.y > point.y)
            if (crosses) {
                val x = a.x + (point.y - a.y) / (b.y - a.y) * (b.x - a.x)
                if (point.x < x) inside = !inside
            }
            j = i
        }
        return inside
    }

    private fun nearBoundary(point: Vec2, polygon: List<Vec2>, margin: Float): Boolean {
        if (margin <= 0f) return false
        val m2 = margin * margin
        for (i in polygon.indices) {
            val a = polygon[i]
            val b = polygon[(i + 1) % polygon.size]
            if (distanceSqToSegment(point, a, b) < m2) return true
        }
        return false
    }

    private fun distanceSqToSegment(p: Vec2, a: Vec2, b: Vec2): Float {
        val abx = b.x - a.x
        val aby = b.y - a.y
        val len2 = abx * abx + aby * aby
        val t = if (len2 <= 1e-12f) 0f else {
            ((p.x - a.x) * abx + (p.y - a.y) * aby) / len2
        }.coerceIn(0f, 1f)
        val dx = p.x - (a.x + abx * t)
        val dy = p.y - (a.y + aby * t)
        return dx * dx + dy * dy
    }
}
