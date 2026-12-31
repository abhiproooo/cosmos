package com.abhiproooo.cosmos.core

import kotlin.math.sqrt

/**
 * Evenly resamples plain-stroke points along the length of a stroke.
 *
 * Places new points at approximately [spacing] world-unit intervals along the
 * polyline, keeping endpoints and sharp corners exactly where they are.
 * Pressure and other point data are linearly interpolated at new sample
 * locations.
 *
 * Curve-backed strokes ([Stroke.curve != null]) and fill-only shapes
 * ([Stroke.fillOnly == true]) are returned untouched, since their editable
 * anchors live on the curve or as fill geometry rather than as raw points.
 */
object StrokeResampler {

    /**
     * Returns a copy of [stroke] with points resampled at [spacing] intervals.
     * The original [stroke] is never modified.
     */
    fun resample(stroke: Stroke, spacing: Float): Stroke {
        if (stroke.curve != null || stroke.fillOnly) return stroke
        val points = stroke.points
        val n = points.size
        if (n < 2 || spacing <= 0f) return stroke

        // Cumulative distance along the polyline.
        val cumDist = FloatArray(n)
        cumDist[0] = 0f
        for (i in 1 until n) {
            cumDist[i] = cumDist[i - 1] + dist(
                Vec2(points[i - 1].position.x, points[i - 1].position.y),
                Vec2(points[i].position.x, points[i].position.y),
            )
        }
        val total = cumDist[n - 1]
        if (total <= 1e-4f) return stroke

        // Anchor indices that must appear exactly: endpoints and corners.
        val anchorIdx = mutableSetOf<Int>()
        anchorIdx.add(0)
        anchorIdx.add(n - 1)
        for (i in 1 until n - 1) {
            if (points[i].corner) anchorIdx.add(i)
        }

        // Target distances: regular intervals plus anchor positions.
        val targets = mutableListOf<Float>()
        var d = 0f
        while (d < total - 1e-6f) {
            targets.add(d)
            d += spacing
        }
        targets.add(total)
        for (i in anchorIdx) {
            if (i > 0 && i < n - 1) targets.add(cumDist[i])
        }
        targets.sort()
        targets.distinct()

        // Build output by interpolating at each target distance.
        val out = ArrayList<StrokePoint>(targets.size)
        var seg = 0
        for (target in targets) {
            while (seg < n - 1 && cumDist[seg + 1] < target - 1e-6f) {
                seg++
            }
            if (seg >= n - 1) {
                out.add(points[n - 1])
                break
            }
            val segStart = cumDist[seg]
            val segEnd = cumDist[seg + 1]
            val segLen = segEnd - segStart
            if (segLen < 1e-6f) {
                out.add(points[seg])
                continue
            }
            val u = ((target - segStart) / segLen).coerceIn(0f, 1f)
            out.add(lerpPoint(points[seg], points[seg + 1], u))
        }

        // Drop consecutive duplicates so repeated anchors don't double up.
        val deduped = ArrayList<StrokePoint>()
        for (p in out) {
            val last = deduped.lastOrNull()
            if (last == null || dist(last.xy(), p.xy()) > 1e-4f) {
                deduped.add(p)
            }
        }

        return stroke.copy(points = deduped)
    }

    private fun dist(a: Vec2, b: Vec2): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return sqrt(dx * dx + dy * dy)
    }

    private fun lerpPoint(a: StrokePoint, b: StrokePoint, u: Float): StrokePoint {
        return StrokePoint(
            position = Vec3(
                a.position.x + (b.position.x - a.position.x) * u,
                a.position.y + (b.position.y - a.position.y) * u,
                a.position.z + (b.position.z - a.position.z) * u,
            ),
            pressure = a.pressure + (b.pressure - a.pressure) * u,
            weldId = if (u <= 0f) a.weldId else if (u >= 1f) b.weldId else null,
            corner = if (u <= 0f) a.corner else if (u >= 1f) b.corner else false,
        )
    }
}
