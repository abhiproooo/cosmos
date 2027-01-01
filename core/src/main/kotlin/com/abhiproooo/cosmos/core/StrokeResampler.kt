package com.abhiproooo.cosmos.core

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Evenly resamples stroke points along the rendered path.
 *
 * New points are placed at approximately [spacing] world-unit intervals, while
 * endpoints and sharp corners are kept exactly. Pressure and other point data
 * are interpolated at new sample locations.
 *
 * For a [Stroke.smooth] stroke the spacing is measured along
 * [Stroke.expandedPoints], i.e. along the smooth curve rather than the chords
 * between sparse control points. The resulting control points stay on that
 * curve and the stroke keeps `smooth = true`, so rendering still uses the
 * spline. Corner anchors remain flagged and continue to break the spline.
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
     * Desired distance between freshly committed freehand control points in
     * physical screen pixels. The canvas camera maps one world unit to one
     * screen pixel at zoom 1.
     */
    const val FREEHAND_SCREEN_SPACING_PX = 24f

    /**
     * Converts a screen-pixel spacing to world units for [zoom]. The camera
     * relation is `screen = world * zoom`, so the inverse is `world = screen /
     * zoom`.
     */
    fun worldSpacingForScreenPixels(screenPixels: Float, zoom: Float): Float {
        val safeZoom = if (zoom.isFinite() && zoom > 0f) zoom else 1f
        return screenPixels / safeZoom
    }

    /**
     * Returns a copy of [stroke] with points resampled at approximately
     * [spacing] intervals. The original [stroke] is never modified.
     */
    fun resample(stroke: Stroke, spacing: Float): Stroke {
        if (stroke.curve != null || stroke.fillOnly) return stroke
        if (spacing <= 0f) return stroke

        val source = if (stroke.smooth) stroke.expandedPoints() else stroke.points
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
        if (total <= EPS) return stroke

        // Corners and endpoints partition the path into independent spans.
        // Resampling each span keeps sharp anchors exact and avoids inserting a
        // point that would pull a corner off its tip.
        val breakDistances = ArrayList<Float>()
        breakDistances.add(0f)
        if (!closed) breakDistances.add(total)
        for (i in ring.indices) {
            if (ring[i].corner) {
                val d = cum[i]
                if (d > EPS && d < total - EPS) breakDistances.add(d)
            }
        }
        if (stroke.smooth) {
            // Keep the original spline anchors as sampling boundaries. They are
            // not marked as corners here; this only makes the even grid land
            // between the same controls that defined the fitted curve, which
            // prevents re-expansion from visibly drifting.
            for (anchor in stroke.points) {
                val idx = ring.indexOfFirst { samePosition(it, anchor) }
                if (idx >= 0) {
                    val d = cum[idx]
                    if (d > EPS && d < total - EPS) breakDistances.add(d)
                }
            }
        }
        breakDistances.sort()
        val breaks = ArrayList<Float>(breakDistances.size)
        for (d in breakDistances) {
            if (breaks.isEmpty() || abs(d - breaks.last()) > EPS) breaks.add(d)
        }

        val out = ArrayList<StrokePoint>()
        var segment = 0

        fun sampleAt(target: Float): StrokePoint {
            while (segment < segmentCount - 1 && cum[segment + 1] < target - EPS) segment++
            val segStart = cum[segment]
            val segEnd = cum[segment + 1]
            val nextIndex = if (closed) (segment + 1) % m else (segment + 1).coerceAtMost(m - 1)
            val a = ring[segment]
            val b = ring[nextIndex]
            return when {
                target <= segStart + EPS -> a
                target >= segEnd - EPS -> b
                else -> {
                    val len = segEnd - segStart
                    if (len <= EPS) a else lerpPoint(a, b, ((target - segStart) / len).coerceIn(0f, 1f))
                }
            }
        }

        for (bi in breaks.indices) {
            val start = breaks[bi]
            val end = if (bi + 1 < breaks.size) {
                breaks[bi + 1]
            } else if (closed) {
                total
            } else {
                continue
            }
            val spanLength = end - start
            if (spanLength <= EPS) continue

            // Pick the integer subdivision whose resulting step is closest to
            // the requested spacing. A very short span keeps just its anchors
            // instead of receiving a dense set of points.
            val intervals = nearestIntervalCount(spanLength, spacing)
            for (k in 0 until intervals) {
                val target = start + spanLength * k.toFloat() / intervals.toFloat()
                out.add(sampleAt(target))
            }
        }

        if (!closed) out.add(sampleAt(total))

        // Drop consecutive duplicates so shared span anchors are not doubled.
        val deduped = ArrayList<StrokePoint>(out.size)
        for (p in out) {
            val last = deduped.lastOrNull()
            if (last == null || distance(last, p) > EPS) deduped.add(p)
        }
        if (closed && deduped.size > 2 && samePosition(deduped.first(), deduped.last())) {
            deduped.removeAt(deduped.size - 1)
        }
        // A closed spline/ring needs at least three distinct anchors. Very
        // small loops are better left untouched than collapsed to a segment.
        if (deduped.size < 2 || (closed && deduped.size < 3)) return stroke

        return stroke.copy(
            points = deduped,
            // Smooth input remains an editable spline; plain input remains a
            // plain polyline. Resampling does not change the rendering model.
            smooth = stroke.smooth,
        )
    }

    private fun nearestIntervalCount(length: Float, spacing: Float): Int {
        val raw = length / spacing
        val lower = kotlin.math.floor(raw).toInt().coerceAtLeast(1)
        val upper = lower + 1
        val lowerStep = length / lower.toFloat()
        val upperStep = length / upper.toFloat()
        return if (abs(upperStep - spacing) < abs(lowerStep - spacing)) upper else lower
    }

    private fun samePosition(a: StrokePoint, b: StrokePoint): Boolean {
        val dx = a.position.x - b.position.x
        val dy = a.position.y - b.position.y
        return dx * dx + dy * dy <= 1e-10f
    }

    private fun distance(a: StrokePoint, b: StrokePoint): Float {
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
