package com.abhiproooo.cosmos.core

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Evenly resamples plain-stroke points along the length of a stroke.
 *
 * Places new points at approximately [spacing] world-unit intervals along the
 * rendered path, keeping endpoints and sharp corners exactly where they are.
 * Pressure and other point data are linearly interpolated at new sample
 * locations. Smooth strokes are resampled along [Stroke.expandedPoints] so the
 * new points follow the smooth spline rather than the straight chords between
 * the sparse control anchors; the result becomes a plain polyline so its
 * samples are never expanded a second time.
 *
 * Closed strokes include their closing segment (last point back to the first)
 * and produce a ring without a duplicated closing point. Curve-backed strokes
 * ([Stroke.curve != null]) and fill-only shapes ([Stroke.fillOnly == true])
 * are returned untouched, since their editable anchors live on the curve or as
 * fill geometry rather than as raw points.
 */
object StrokeResampler {

    private const val EPS = 1e-4f

    /**
     * Even spacing used when converting a freshly drawn freehand stroke of
     * [brushWidth] world units into editable points.
     */
    fun spacingForBrush(brushWidth: Float): Float = maxOf(1f, brushWidth * 0.5f)

    /**
     * Returns a copy of [stroke] with points resampled at [spacing] intervals.
     * The original [stroke] is never modified.
     */
    fun resample(stroke: Stroke, spacing: Float): Stroke {
        if (stroke.curve != null || stroke.fillOnly) return stroke
        if (spacing <= 0f) return stroke

        val wasSmooth = stroke.smooth
        val source = if (wasSmooth) stroke.expandedPoints() else stroke.points
        if (source.size < 2) return stroke

        // Closed paths are rings. Drop a duplicated closing point if the caller
        // stored one so the closing segment is not a zero-length edge.
        val closed = stroke.closed
        val ring = if (closed && source.size > 2 && samePosition(source.first(), source.last())) {
            source.subList(0, source.size - 1)
        } else {
            source
        }
        val m = ring.size
        if (m < 2) return stroke

        val segmentCount = if (closed) m else m - 1
        val cum = FloatArray(segmentCount + 1)
        cum[0] = 0f
        for (i in 0 until segmentCount) {
            val a = ring[i].position
            val b = ring[(i + 1) % m].position
            val dx = b.x - a.x
            val dy = b.y - a.y
            cum[i + 1] = cum[i] + sqrt(dx * dx + dy * dy)
        }
        val total = cum[segmentCount]
        if (total <= 1e-4f) return stroke

        // Anchor distances that must appear exactly: endpoints and corners.
        val anchorDistances = ArrayList<Float>(m)
        if (!closed) {
            anchorDistances.add(0f)
            anchorDistances.add(total)
        }
        for (i in ring.indices) {
            if (ring[i].corner || (closed && i == 0)) {
                anchorDistances.add(cum[i])
            }
        }

        val targets = ArrayList<Float>()
        var d = 0f
        while (d < total - 1e-6f) {
            targets.add(d)
            d += spacing
        }
        if (!closed) targets.add(total)
        for (anchor in anchorDistances) {
            if (anchor > EPS && (closed || anchor < total - EPS)) targets.add(anchor)
            // 0 is already the first target for both open and closed paths.
        }
        targets.sort()
        val dedupedTargets = ArrayList<Float>(targets.size)
        for (t in targets) {
            if (dedupedTargets.isEmpty() || abs(t - dedupedTargets.last()) > EPS) {
                dedupedTargets.add(t)
            }
        }

        val out = ArrayList<StrokePoint>(dedupedTargets.size)
        var seg = 0
        for (target in dedupedTargets) {
            while (seg < segmentCount - 1 && cum[seg + 1] < target - EPS) seg++
            val segStart = cum[seg]
            val segEnd = cum[seg + 1]
            val nextIndex = if (closed) (seg + 1) % m else (seg + 1).coerceAtMost(m - 1)
            val a = ring[seg]
            val b = ring[nextIndex]
            val point = when {
                abs(target - segStart) <= EPS -> a
                abs(target - segEnd) <= EPS -> b
                else -> {
                    val len = segEnd - segStart
                    if (len <= 1e-6f) {
                        a
                    } else {
                        val u = ((target - segStart) / len).coerceIn(0f, 1f)
                        lerpPoint(a, b, u)
                    }
                }
            }
            out.add(point)
        }

        // Drop consecutive duplicates so repeated anchors don't double up.
        val deduped = ArrayList<StrokePoint>(out.size)
        for (p in out) {
            val last = deduped.lastOrNull()
            if (last == null || dist(last, p) > EPS) {
                deduped.add(p)
            }
        }
        if (closed && deduped.size > 2 && samePosition(deduped.first(), deduped.last())) {
            deduped.removeAt(deduped.size - 1)
        }
        if (deduped.size < 2) return stroke

        return stroke.copy(
            points = deduped,
            smooth = false,
        )
    }

    private fun samePosition(a: StrokePoint, b: StrokePoint): Boolean {
        val dx = a.position.x - b.position.x
        val dy = a.position.y - b.position.y
        return dx * dx + dy * dy <= 1e-10f
    }

    private fun dist(a: StrokePoint, b: StrokePoint): Float {
        val dx = a.position.x - b.position.x
        val dy = a.position.y - b.position.y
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
