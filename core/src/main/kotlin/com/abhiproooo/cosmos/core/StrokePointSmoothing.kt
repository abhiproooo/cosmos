package com.abhiproooo.cosmos.core

import kotlin.math.abs

/**
 * Point smoothing for plain-stroke editing.
 *
 * Moves points toward the average of their neighbours without adding or
 * removing points. Open stroke endpoints stay fixed; closed strokes wrap
 * around the ring so every point (including the first and last stored points)
 * is smoothed.
 */
object StrokePointSmoothing {

    private const val MOVE_EPS = 1e-6f

    /**
     * Applies one smoothing pass to [points]. Each interior point moves toward
     * the average of its immediate neighbours by [strength] (0..1). Endpoints
     * of open strokes are never moved. When [closed] is true every point is
     * treated as interior and neighbour lookup wraps around the ring. Returns
     * a new list only when at least one point actually moved; otherwise
     * [points] itself is returned so callers can avoid empty undo steps.
     */
    fun smoothPoints(
        points: List<StrokePoint>,
        strength: Float,
        closed: Boolean = false,
    ): List<StrokePoint> {
        val s = strength.coerceIn(0f, 1f)
        if (s <= 0f) return points
        if (!closed) {
            val n = points.size
            if (n < 3) return points
            val result = ArrayList<StrokePoint>(n)
            result.add(points[0]) // first endpoint fixed
            var moved = false
            for (i in 1 until n - 1) {
                val movedPoint = smoothOne(points, i, i - 1, i + 1, s)
                if (!samePosition(points[i], movedPoint)) moved = true
                result.add(movedPoint)
            }
            result.add(points[n - 1]) // last endpoint fixed
            return if (moved) result else points
        }

        val n = points.size
        if (n < 3) return points
        val duplicate = n > 3 && samePosition(points.first(), points.last())
        val ringSize = if (duplicate) n - 1 else n
        if (ringSize < 3) return points
        val result = ArrayList<StrokePoint>(n)
        var moved = false
        for (i in 0 until ringSize) {
            val prev = (i - 1 + ringSize) % ringSize
            val next = (i + 1) % ringSize
            val p = smoothOne(points, i, prev, next, s)
            if (!samePosition(points[i], p)) moved = true
            result.add(p)
        }
        if (!moved) return points
        if (duplicate) {
            val first = result[0].position
            result.add(points.last().copy(position = Vec3(first.x, first.y, first.z)))
        }
        return result
    }

    /**
     * Brush-based smoothing over [points]. Each point moves toward the average
     * of its neighbours, weighted by distance from [center]: points at the
     * brush centre move at full [strength], points at [radius] move none.
     *
     * Open stroke endpoints stay fixed regardless of brush position. Closed
     * strokes wrap around the ring and smooth every point. Returns [points]
     * unchanged when no point actually moved.
     */
    fun smoothWithBrush(
        points: List<StrokePoint>,
        center: Vec2,
        radius: Float,
        strength: Float,
        closed: Boolean = false,
    ): List<StrokePoint> {
        val s = strength.coerceIn(0f, 1f)
        if (s <= 0f || radius <= 0f) return points
        if (!closed) {
            val n = points.size
            if (n < 3) return points
            val r2 = radius * radius
            val result = ArrayList<StrokePoint>(n)
            result.add(points[0]) // first endpoint fixed
            var moved = false
            for (i in 1 until n - 1) {
                val p = smoothWithBrushOne(points, i, i - 1, i + 1, center, r2, s)
                if (!samePosition(points[i], p)) moved = true
                result.add(p)
            }
            result.add(points[n - 1]) // last endpoint fixed
            return if (moved) result else points
        }

        val n = points.size
        if (n < 3) return points
        val duplicate = n > 3 && samePosition(points.first(), points.last())
        val ringSize = if (duplicate) n - 1 else n
        if (ringSize < 3) return points
        val r2 = radius * radius
        val result = ArrayList<StrokePoint>(n)
        var moved = false
        for (i in 0 until ringSize) {
            val prev = (i - 1 + ringSize) % ringSize
            val next = (i + 1) % ringSize
            val p = smoothWithBrushOne(points, i, prev, next, center, r2, s)
            if (!samePosition(points[i], p)) moved = true
            result.add(p)
        }
        if (!moved) return points
        if (duplicate) {
            val first = result[0].position
            result.add(points.last().copy(position = Vec3(first.x, first.y, first.z)))
        }
        return result
    }

    /**
     * Smooths only the picked point indices. Open endpoints remain fixed;
     * [closed] strokes wrap around and allow every index to move. Returns the
     * original list when nothing moved.
     */
    fun smoothSelected(
        points: List<StrokePoint>,
        selected: Set<Int>,
        strength: Float,
        closed: Boolean = false,
    ): List<StrokePoint> {
        val s = strength.coerceIn(0f, 1f)
        if (s <= 0f || selected.isEmpty()) return points
        if (!closed) {
            val n = points.size
            if (n < 3) return points
            val result = ArrayList<StrokePoint>(n)
            var moved = false
            for (i in 0 until n) {
                if (i == 0 || i == n - 1 || i !in selected) {
                    result.add(points[i])
                } else {
                    val p = smoothOne(points, i, i - 1, i + 1, s)
                    if (!samePosition(points[i], p)) moved = true
                    result.add(p)
                }
            }
            return if (moved) result else points
        }

        val n = points.size
        if (n < 3) return points
        val duplicate = n > 3 && samePosition(points.first(), points.last())
        val ringSize = if (duplicate) n - 1 else n
        if (ringSize < 3) return points
        val result = ArrayList<StrokePoint>(n)
        var moved = false
        for (i in 0 until ringSize) {
            val picked = i in selected || (duplicate && i == 0 && (n - 1) in selected)
            if (!picked) {
                result.add(points[i])
            } else {
                val prev = (i - 1 + ringSize) % ringSize
                val next = (i + 1) % ringSize
                val p = smoothOne(points, i, prev, next, s)
                if (!samePosition(points[i], p)) moved = true
                result.add(p)
            }
        }
        if (!moved) return points
        if (duplicate) {
            val first = result[0].position
            result.add(points.last().copy(position = Vec3(first.x, first.y, first.z)))
        }
        return result
    }

    private fun smoothOne(
        points: List<StrokePoint>,
        index: Int,
        prevIndex: Int,
        nextIndex: Int,
        strength: Float,
    ): StrokePoint {
        val cur = points[index].position
        val prev = points[prevIndex].position
        val next = points[nextIndex].position
        val avgX = (prev.x + next.x) * 0.5f
        val avgY = (prev.y + next.y) * 0.5f
        return points[index].copy(
            position = Vec3(
                cur.x + (avgX - cur.x) * strength,
                cur.y + (avgY - cur.y) * strength,
                cur.z,
            ),
        )
    }

    private fun smoothWithBrushOne(
        points: List<StrokePoint>,
        index: Int,
        prevIndex: Int,
        nextIndex: Int,
        center: Vec2,
        radiusSq: Float,
        strength: Float,
    ): StrokePoint {
        val cur = points[index]
        val p = cur.position
        val dx = p.x - center.x
        val dy = p.y - center.y
        val d2 = dx * dx + dy * dy
        if (d2 >= radiusSq) return cur
        // Quadratic falloff: 1 at centre, 0 at radius edge.
        val falloff = (1f - d2 / radiusSq).coerceIn(0f, 1f)
        val effectiveStrength = strength * falloff * falloff
        if (effectiveStrength <= 0f) return cur
        val prev = points[prevIndex].position
        val next = points[nextIndex].position
        val avgX = (prev.x + next.x) * 0.5f
        val avgY = (prev.y + next.y) * 0.5f
        return cur.copy(
            position = Vec3(
                p.x + (avgX - p.x) * effectiveStrength,
                p.y + (avgY - p.y) * effectiveStrength,
                p.z,
            ),
        )
    }

    private fun samePosition(a: StrokePoint, b: StrokePoint): Boolean {
        return abs(a.position.x - b.position.x) <= MOVE_EPS &&
            abs(a.position.y - b.position.y) <= MOVE_EPS
    }
}
