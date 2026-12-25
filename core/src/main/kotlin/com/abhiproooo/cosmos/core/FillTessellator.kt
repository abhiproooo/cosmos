package com.abhiproooo.cosmos.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Triangulates the interior of a closed stroke, with optional holes.
 *
 * Uses ear clipping (not a centroid fan), so concave carved shapes fill
 * correctly. A hole is spliced into the outer ring through a short keyhole
 * bridge, which is the standard way to ear-clip a polygon with holes without a
 * second tessellation pass. Every input ring is assumed to be a simple loop.
 */
object FillTessellator {

    fun tessellate(
        points: List<StrokePoint>,
        colorArgb: Int,
        opacity: Float = 1f,
        holes: List<List<StrokePoint>> = emptyList(),
    ): RibbonTessellator.MeshData {
        var outer = sanitise(points)
        if (outer.size < 3) return RibbonTessellator.MeshData(FloatArray(0), IntArray(0))

        val holeRings = holes.map { sanitise(it) }.filter { it.size >= 3 }
        if (holeRings.isNotEmpty()) outer = mergeHoles(outer, holeRings)

        // Ear clipping expects a counter-clockwise ring (positive signed area in
        // this coordinate convention).
        if (Polygons.signedArea(outer.map { it.xy() }) < 0f) outer = outer.reversed()

        val triangles = earClip(outer.map { it.xy() })
        if (triangles.isEmpty()) return RibbonTessellator.MeshData(FloatArray(0), IntArray(0))

        val r = ((colorArgb shr 16) and 0xFF) / 255f
        val g = ((colorArgb shr 8) and 0xFF) / 255f
        val b = (colorArgb and 0xFF) / 255f
        val a = ((colorArgb ushr 24) and 0xFF) / 255f * opacity.coerceIn(0f, 1f)

        val vertices = FloatArray(outer.size * RibbonTessellator.FLOATS_PER_VERTEX)
        for (i in outer.indices) {
            val p = outer[i].position
            writeVertex(vertices, i, p.x, p.y, p.z, r, g, b, a)
        }
        return RibbonTessellator.MeshData(vertices, triangles)
    }

    /**
     * Splices each hole into the outer ring at the closest pair of vertices.
     * Both bridge edges are coincident, which is the usual keyhole. For the
     * lasso-sized holes the Carver creates this keeps the bridge inside the
     * filled region.
     */
    private fun mergeHoles(outerIn: List<StrokePoint>, holes: List<List<StrokePoint>>): List<StrokePoint> {
        var outer = ArrayList(outerIn)
        if (Polygons.signedArea(outer.map { it.xy() }) < 0f) outer = ArrayList(outer.reversed())

        for (holeIn in holes.sortedByDescending { hole -> hole.maxOf { it.position.x } }) {
            var hole = ArrayList(holeIn)
            // Holes run the other way so the bridge does not create a zero-area
            // overlap.
            if (Polygons.signedArea(hole.map { it.xy() }) > 0f) hole = ArrayList(hole.reversed())

            var bestOuter = 0
            var bestHole = 0
            var best = Float.MAX_VALUE
            for (i in outer.indices) {
                for (j in hole.indices) {
                    val dx = outer[i].position.x - hole[j].position.x
                    val dy = outer[i].position.y - hole[j].position.y
                    val d = dx * dx + dy * dy
                    if (d < best) {
                        best = d
                        bestOuter = i
                        bestHole = j
                    }
                }
            }

            val merged = ArrayList<StrokePoint>(outer.size + hole.size + 2)
            for (i in 0..bestOuter) merged.add(outer[i])
            for (k in 0..hole.size) merged.add(hole[(bestHole + k) % hole.size])
            merged.add(outer[bestOuter])
            for (i in bestOuter + 1 until outer.size) merged.add(outer[i])
            outer = merged
        }
        return outer
    }

    private fun earClip(points: List<Vec2>): IntArray {
        val n = points.size
        if (n < 3) return IntArray(0)
        val remaining = (0 until n).toMutableList()
        val out = ArrayList<Int>(n * 3)
        var guard = n * n + 8

        while (remaining.size > 3 && guard-- > 0) {
            var clipped = false
            for (i in remaining.indices) {
                val ia = remaining[(i + remaining.size - 1) % remaining.size]
                val ib = remaining[i]
                val ic = remaining[(i + 1) % remaining.size]
                val a = points[ia]
                val b = points[ib]
                val c = points[ic]

                val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
                if (cross <= 1e-5f) continue

                var blocked = false
                for (j in remaining) {
                    if (j == ia || j == ib || j == ic) continue
                    if (strictlyInside(points[j], a, b, c)) {
                        blocked = true
                        break
                    }
                }
                if (blocked) continue

                out.add(ia)
                out.add(ib)
                out.add(ic)
                remaining.removeAt(i)
                clipped = true
                break
            }
            if (!clipped) break
        }

        if (remaining.size == 3) {
            out.add(remaining[0])
            out.add(remaining[1])
            out.add(remaining[2])
        } else if (remaining.size > 3) {
            // Degenerate/self-touching input: fan the leftover so the caller
            // still gets a visible fill instead of nothing.
            for (i in 1 until remaining.size - 1) {
                out.add(remaining[0])
                out.add(remaining[i])
                out.add(remaining[i + 1])
            }
        }
        return out.toIntArray()
    }

    private fun strictlyInside(p: Vec2, a: Vec2, b: Vec2, c: Vec2): Boolean {
        val area = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)
        if (abs(area) < 1e-9f) return false
        val w0 = ((b.x - p.x) * (c.y - p.y) - (b.y - p.y) * (c.x - p.x)) / area
        val w1 = ((c.x - p.x) * (a.y - p.y) - (c.y - p.y) * (a.x - p.x)) / area
        val w2 = 1f - w0 - w1
        return w0 > 1e-4f && w1 > 1e-4f && w2 > 1e-4f
    }

    /** Drops the duplicated closing point and consecutive duplicates. */
    private fun sanitise(points: List<StrokePoint>): List<StrokePoint> {
        val out = ArrayList<StrokePoint>(points.size)
        for (p in points) {
            val last = out.lastOrNull()
            if (last == null) {
                out.add(p)
            } else {
                val dx = p.position.x - last.position.x
                val dy = p.position.y - last.position.y
                if (dx * dx + dy * dy > 1e-6f) out.add(p)
            }
        }
        if (out.size > 1) {
            val first = out.first().position
            val last = out.last().position
            val dx = first.x - last.x
            val dy = first.y - last.y
            if (dx * dx + dy * dy < 1e-6f) out.removeAt(out.size - 1)
        }
        return out
    }

    private fun writeVertex(
        out: FloatArray,
        vertexIndex: Int,
        x: Float,
        y: Float,
        z: Float,
        r: Float,
        g: Float,
        b: Float,
        a: Float,
    ) {
        val o = vertexIndex * RibbonTessellator.FLOATS_PER_VERTEX
        out[o] = x
        out[o + 1] = y
        out[o + 2] = z
        out[o + 3] = r
        out[o + 4] = g
        out[o + 5] = b
        out[o + 6] = a
        out[o + 7] = 0f
        out[o + 8] = 0f
        out[o + 9] = 0f
        out[o + 10] = 0f
        out[o + 11] = 0f
        out[o + 12] = 0f
        out[o + 13] = 1f
        out[o + 14] = 0f
        out[o + 15] = 0f
        out[o + 16] = 0f
    }
}

/**
 * Builds the chain-of-stamps geometry used by the Dots and Squares line types.
 */
object StampTessellator {

    private const val MAX_STAMPS = 4000

    fun tessellate(
        points: List<StrokePoint>,
        colorArgb: Int,
        width: Float,
        lineType: LineType,
        params: LineTypeParams = LineTypeParams(),
    ): RibbonTessellator.MeshData {
        if (points.isEmpty()) return RibbonTessellator.MeshData(FloatArray(0), IntArray(0))

        val w = width.coerceAtLeast(0.5f)
        // Blender's Dots/Squares placement: spacing is expressed as a multiple
        // of the stroke diameter (default 1.5 in LineTypeParams), and size
        // scales each stamp relative to the stroke width.
        val spacing = params.spacing.coerceIn(0.5f, 10f)
        val step = (w * spacing).coerceAtLeast(0.5f)
        val stamps = stampPositions(points, step)
        if (stamps.isEmpty()) return RibbonTessellator.MeshData(FloatArray(0), IntArray(0))

        val r = ((colorArgb shr 16) and 0xFF) / 255f
        val g = ((colorArgb shr 8) and 0xFF) / 255f
        val b = (colorArgb and 0xFF) / 255f
        val a = ((colorArgb ushr 24) and 0xFF) / 255f

        val dotScale = params.dotSize.coerceIn(0.1f, 4f)
        val rotation = Math.toRadians(params.squareRotationDeg.coerceIn(-90f, 90f).toDouble()).toFloat()
        val rc = cos(rotation)
        val rs = sin(rotation)

        val vertsPerStamp = if (lineType == LineType.SQUARES) 4 else 10
        val trisPerStamp = if (lineType == LineType.SQUARES) 2 else 8
        val vertices = FloatArray(stamps.size * vertsPerStamp * RibbonTessellator.FLOATS_PER_VERTEX)
        val indices = IntArray(stamps.size * trisPerStamp * 3)

        var vBase = 0
        var iBase = 0
        for (s in stamps) {
            val half = w * 0.5f * dotScale * (0.35f + 0.65f * s.pressure.coerceIn(0f, 1f))
            if (lineType == LineType.SQUARES) {
                // Rotated corners around the stamp centre.
                val corners = arrayOf(
                    -half to -half,
                    half to -half,
                    -half to half,
                    half to half,
                )
                for ((ci, c) in corners.withIndex()) {
                    val dx = c.first * rc - c.second * rs
                    val dy = c.first * rs + c.second * rc
                    writeVertex(vertices, vBase + ci, s.x + dx, s.y + dy, s.z, r, g, b, a)
                }
                indices[iBase] = vBase
                indices[iBase + 1] = vBase + 1
                indices[iBase + 2] = vBase + 2
                indices[iBase + 3] = vBase + 1
                indices[iBase + 4] = vBase + 3
                indices[iBase + 5] = vBase + 2
                vBase += 4
                iBase += 6
            } else {
                // Centre + 8 ring vertices: a round dot.
                writeVertex(vertices, vBase, s.x, s.y, s.z, r, g, b, a)
                for (k in 0 until 8) {
                    val angle = (k / 8f) * (2f * PI.toFloat())
                    val px = s.x + cos(angle) * half
                    val py = s.y + sin(angle) * half
                    writeVertex(vertices, vBase + 1 + k, px, py, s.z, r, g, b, a)
                }
                for (k in 0 until 8) {
                    indices[iBase++] = vBase
                    indices[iBase++] = vBase + 1 + k
                    indices[iBase++] = vBase + 1 + ((k + 1) % 8)
                }
                vBase += 10
            }
        }

        return RibbonTessellator.MeshData(vertices, indices)
    }

    private data class Stamp(val x: Float, val y: Float, val z: Float, val pressure: Float)

    /** Samples evenly along the polyline at [step] world units. */
    private fun stampPositions(points: List<StrokePoint>, step: Float): List<Stamp> {
        if (points.size == 1) {
            val p = points[0]
            return listOf(Stamp(p.position.x, p.position.y, p.position.z, p.pressure))
        }

        val cumulative = FloatArray(points.size)
        for (i in 1 until points.size) {
            val a = points[i - 1].position
            val b = points[i].position
            val dx = b.x - a.x
            val dy = b.y - a.y
            cumulative[i] = cumulative[i - 1] + kotlin.math.sqrt(dx * dx + dy * dy)
        }
        val total = cumulative.last()
        if (total < 1e-4f) {
            val p = points[0]
            return listOf(Stamp(p.position.x, p.position.y, p.position.z, p.pressure))
        }

        val count = ((total / step).toInt() + 1).coerceAtMost(MAX_STAMPS)
        val out = ArrayList<Stamp>(count)
        var seg = 1
        for (n in 0 until count) {
            val d = (n * step).coerceAtMost(total)
            while (seg < points.size - 1 && cumulative[seg] < d) seg++
            val a = points[seg - 1]
            val b = points[seg]
            val segLen = (cumulative[seg] - cumulative[seg - 1]).coerceAtLeast(1e-6f)
            val t = ((d - cumulative[seg - 1]) / segLen).coerceIn(0f, 1f)
            out.add(
                Stamp(
                    x = a.position.x + (b.position.x - a.position.x) * t,
                    y = a.position.y + (b.position.y - a.position.y) * t,
                    z = a.position.z + (b.position.z - a.position.z) * t,
                    pressure = a.pressure + (b.pressure - a.pressure) * t,
                )
            )
        }
        return out
    }

    private fun writeVertex(
        out: FloatArray,
        vertexIndex: Int,
        x: Float,
        y: Float,
        z: Float,
        r: Float,
        g: Float,
        b: Float,
        a: Float,
    ) {
        val o = vertexIndex * RibbonTessellator.FLOATS_PER_VERTEX
        out[o] = x
        out[o + 1] = y
        out[o + 2] = z
        out[o + 3] = r
        out[o + 4] = g
        out[o + 5] = b
        out[o + 6] = a
        out[o + 7] = 0f
        out[o + 8] = 0f
        out[o + 9] = 0f
        out[o + 10] = 0f
        out[o + 11] = 0f
        out[o + 12] = 0f
        out[o + 13] = 1f
        out[o + 14] = 0f
        out[o + 15] = 0f
        out[o + 16] = 0f
    }
}
