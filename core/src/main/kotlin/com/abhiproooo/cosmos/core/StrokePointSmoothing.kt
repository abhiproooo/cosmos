package com.abhiproooo.cosmos.core

import kotlin.math.sqrt

/**
 * Point smoothing for plain-stroke editing.
 *
 * Moves points toward the average of their neighbours without adding or
 * removing points. Open stroke endpoints stay fixed; closed strokes treat
 * every point as interior.
 */
object StrokePointSmoothing {

    /**
     * Applies one smoothing pass to [points]. Each interior point moves toward
     * the average of its immediate neighbours by [strength] (0..1). Endpoints
     * of open strokes are never moved. Returns a new list; [points] is not
     * modified.
     */
    fun smoothPoints(points: List<StrokePoint>, strength: Float): List<StrokePoint> {
        val n = points.size
        if (n < 3) return points
        val s = strength.coerceIn(0f, 1f)
        if (s <= 0f) return points

        val result = ArrayList<StrokePoint>(n)
        result.add(points[0]) // first endpoint fixed
        for (i in 1 until n - 1) {
            val prev = points[i - 1].position
            val cur = points[i].position
            val next = points[i + 1].position
            val avg = Vec2((prev.x + next.x) * 0.5f, (prev.y + next.y) * 0.5f)
            result.add(
                points[i].copy(
                    position = Vec3(
                        cur.x + (avg.x - cur.x) * s,
                        cur.y + (avg.y - cur.y) * s,
                        cur.z,
                    ),
                )
            )
        }
        result.add(points[n - 1]) // last endpoint fixed
        return result
    }

    /**
     * Brush-based smoothing over [points]. Each point moves toward the average
     * of its neighbours, weighted by distance from [center]: points at the
     * brush centre move at full [strength], points at [radius] move none.
     *
     * Open stroke endpoints stay fixed regardless of brush position.
     * Returns a new list; [points] is not modified.
     */
    fun smoothWithBrush(
        points: List<StrokePoint>,
        center: Vec2,
        radius: Float,
        strength: Float,
    ): List<StrokePoint> {
        val n = points.size
        if (n < 3) return points
        val s = strength.coerceIn(0f, 1f)
        if (s <= 0f) return points
        val r2 = radius * radius

        val result = ArrayList<StrokePoint>(n)
        result.add(points[0]) // first endpoint fixed
        for (i in 1 until n - 1) {
            val p = points[i].position
            val dx = p.x - center.x
            val dy = p.y - center.y
            val d2 = dx * dx + dy * dy
            if (d2 >= r2) {
                result.add(points[i])
                continue
            }
            // Quadratic falloff: 1 at centre, 0 at radius edge.
            val falloff = (1f - d2 / r2).coerceIn(0f, 1f)
            val effectiveStrength = s * falloff * falloff

            val prev = points[i - 1].position
            val next = points[i + 1].position
            val avg = Vec2((prev.x + next.x) * 0.5f, (prev.y + next.y) * 0.5f)
            result.add(
                points[i].copy(
                    position = Vec3(
                        p.x + (avg.x - p.x) * effectiveStrength,
                        p.y + (avg.y - p.y) * effectiveStrength,
                        p.z,
                    ),
                )
            )
        }
        result.add(points[n - 1]) // last endpoint fixed
        return result
    }

    private fun dist(a: Vec2, b: Vec2): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return sqrt(dx * dx + dy * dy)
    }
}
