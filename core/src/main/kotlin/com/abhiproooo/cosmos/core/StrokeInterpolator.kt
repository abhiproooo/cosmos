package com.abhiproooo.cosmos.core

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Direction handling when matching the two ends of a stroke pair.
 *
 *  - [AUTO] mirrors Blender's automatic flip: whichever of the two point
 *    orders gives the shorter total travel is used.
 *  - [FLIP] always reverses the next-key stroke.
 *  - [NONE] never reverses it.
 */
enum class FlipMode { AUTO, FLIP, NONE }

/** Tool settings behind the Interpolate tool. */
data class InterpolationSettings(
    val flipMode: FlipMode = FlipMode.AUTO,
    val smooth: Boolean = false,
    val iterations: Int = 2,
)

/**
 * Builds the in-between drawing for the Interpolate tool.
 *
 * The workflow, from the Blender 5.3 manual:
 *
 *  - the playhead sits between two drawing keys,
 *  - dragging horizontally sets a factor from 0 (previous key) to 1 (next key),
 *  - releasing creates a breakdown key at the playhead.
 *
 * Matching is greedy by nearest stroke centroid. Strokes are resampled to the
 * longer point count of the pair, matched by direction (see [FlipMode]), then
 * positions and pressure are linearly blended. Smoothing is a Laplacian pass
 * repeated [InterpolationSettings.iterations] times.
 *
 * Strokes present in only one of the two keys are passed through unchanged, so
 * a breakdown never silently deletes artwork.
 */
object StrokeInterpolator {

    fun interpolate(
        from: List<Stroke>,
        to: List<Stroke>,
        factor: Float,
        settings: InterpolationSettings = InterpolationSettings(),
        newId: () -> Long,
    ): List<Stroke> {
        val t = factor.coerceIn(0f, 1f)
        val used = HashSet<Int>()
        val matches = HashMap<Int, Int>() // from index -> to index

        for (i in from.indices) {
            val a = from[i]
            var best = -1
            var bestDistance = Float.MAX_VALUE
            val ca = Polygons.centroid(Polygons.strokeRing(a.points))
            for (j in to.indices) {
                if (j in used) continue
                val cb = Polygons.centroid(Polygons.strokeRing(to[j].points))
                val dx = ca.x - cb.x
                val dy = ca.y - cb.y
                val d = dx * dx + dy * dy
                if (d < bestDistance) {
                    bestDistance = d
                    best = j
                }
            }
            if (best >= 0) {
                used.add(best)
                matches[i] = best
            }
        }

        val out = ArrayList<Stroke>(from.size + to.size)
        for (i in from.indices) {
            val j = matches[i]
            val source = from[i]
            if (j == null) {
                out.add(source.copy(id = newId()))
                continue
            }
            out.add(blend(source, to[j], t, settings, newId()))
        }
        for (j in to.indices) {
            if (j in used) continue
            out.add(to[j].copy(id = newId()))
        }
        return out
    }

    private fun blend(
        from: Stroke,
        to: Stroke,
        t: Float,
        settings: InterpolationSettings,
        id: Long,
    ): Stroke {
        val count = maxOf(2, from.points.size, to.points.size)
        val a = resample(from.points, count)
        var b = resample(to.points, count)
        if (shouldFlip(a, b, settings.flipMode)) b = b.reversed()

        var points = a.indices.map { i ->
            val pa = a[i].position
            val pb = b[i].position
            StrokePoint(
                position = Vec3(
                    pa.x + (pb.x - pa.x) * t,
                    pa.y + (pb.y - pa.y) * t,
                    pa.z + (pb.z - pa.z) * t,
                ),
                pressure = a[i].pressure + (b[i].pressure - a[i].pressure) * t,
            )
        }

        if (settings.smooth && settings.iterations > 0) {
            points = smooth(points, settings.iterations, from.closed || to.closed)
        }

        // The blended points no longer match any source curve; the breakdown
        // stroke is a plain polyline.
        return from.copy(
            id = id,
            points = points,
            closed = from.closed || to.closed,
            holes = blendHoles(from.holes, to.holes, count, t),
            curve = null,
        )
    }

    private fun blendHoles(
        from: List<List<StrokePoint>>,
        to: List<List<StrokePoint>>,
        count: Int,
        t: Float,
    ): List<List<StrokePoint>> {
        if (from.isEmpty()) return to
        if (to.isEmpty() || from.size != to.size) return from
        return from.mapIndexed { index, hole ->
            val other = to[index]
            val n = maxOf(3, count, hole.size, other.size)
            val a = resample(hole, n)
            val b = resample(other, n)
            a.indices.map { i ->
                val pa = a[i].position
                val pb = b[i].position
                StrokePoint(
                    Vec3(
                        pa.x + (pb.x - pa.x) * t,
                        pa.y + (pb.y - pa.y) * t,
                        pa.z + (pb.z - pa.z) * t,
                    ),
                    a[i].pressure + (b[i].pressure - a[i].pressure) * t,
                )
            }
        }
    }

    private fun shouldFlip(a: List<StrokePoint>, b: List<StrokePoint>, mode: FlipMode): Boolean {
        if (mode == FlipMode.FLIP) return true
        if (mode == FlipMode.NONE) return false
        var direct = 0f
        var reversed = 0f
        for (i in a.indices) {
            val p = a[i].position
            val q = b[i].position
            val r = b[a.size - 1 - i].position
            direct += sq(p.x - q.x) + sq(p.y - q.y)
            reversed += sq(p.x - r.x) + sq(p.y - r.y)
        }
        return reversed < direct
    }

    /** Resamples a polyline to exactly [count] points, spaced by arc length. */
    private fun resample(points: List<StrokePoint>, count: Int): List<StrokePoint> {
        if (points.isEmpty()) {
            return List(count) { StrokePoint(Vec3.ZERO) }
        }
        if (points.size == 1) {
            return List(count) { points[0] }
        }

        val cumulative = FloatArray(points.size)
        for (i in 1 until points.size) {
            val a = points[i - 1].position
            val b = points[i].position
            cumulative[i] = cumulative[i - 1] + sqrt(sq(b.x - a.x) + sq(b.y - a.y))
        }
        val total = cumulative.last()
        if (total < 1e-5f) return List(count) { points[0] }

        val out = ArrayList<StrokePoint>(count)
        var segment = 1
        for (n in 0 until count) {
            val distance = if (count == 1) 0f else total * n.toFloat() / (count - 1).toFloat()
            while (segment < points.size - 1 && cumulative[segment] < distance) segment++
            val a = points[segment - 1]
            val b = points[segment]
            val span = (cumulative[segment] - cumulative[segment - 1]).coerceAtLeast(1e-6f)
            val u = ((distance - cumulative[segment - 1]) / span).coerceIn(0f, 1f)
            out.add(
                StrokePoint(
                    position = Vec3(
                        a.position.x + (b.position.x - a.position.x) * u,
                        a.position.y + (b.position.y - a.position.y) * u,
                        a.position.z + (b.position.z - a.position.z) * u,
                    ),
                    pressure = a.pressure + (b.pressure - a.pressure) * u,
                )
            )
        }
        return out
    }

    /**
     * Laplacian smoothing with fixed ends for open strokes and wrap-around for
     * closed ones. Strength is half the neighbour average, which is stable for
     * repeated passes.
     */
    private fun smooth(points: List<StrokePoint>, iterations: Int, closed: Boolean): List<StrokePoint> {
        var current = points
        repeat(iterations.coerceIn(0, 16)) {
            if (current.size < 3) return current
            val next = ArrayList<StrokePoint>(current.size)
            for (i in current.indices) {
                val p = current[i].position
                val hasPrev = closed || i > 0
                val hasNext = closed || i < current.size - 1
                if (!hasPrev || !hasNext) {
                    next.add(current[i])
                    continue
                }
                val prev = current[(i - 1 + current.size) % current.size].position
                val after = current[(i + 1) % current.size].position
                next.add(
                    StrokePoint(
                        position = Vec3(
                            p.x + ((prev.x + after.x) * 0.5f - p.x) * 0.5f,
                            p.y + ((prev.y + after.y) * 0.5f - p.y) * 0.5f,
                            p.z,
                        ),
                        pressure = current[i].pressure,
                    )
                )
            }
            current = next
        }
        return current
    }

    private fun sq(v: Float): Float = v * v

    /** Distance helper shared by tests and the tool's matching heuristic. */
    fun distance(a: Stroke, b: Stroke): Float {
        val ca = Polygons.centroid(Polygons.strokeRing(a.points))
        val cb = Polygons.centroid(Polygons.strokeRing(b.points))
        return sqrt(sq(ca.x - cb.x) + sq(ca.y - cb.y))
    }

    @Suppress("unused")
    private fun closedEnough(a: Stroke, b: Stroke): Boolean = abs(a.points.size - b.points.size) < 3
}
