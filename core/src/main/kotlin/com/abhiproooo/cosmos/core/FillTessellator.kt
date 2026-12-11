package com.abhiproooo.cosmos.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Triangulates the interior of a closed stroke.
 *
 * A triangle fan around the polygon centroid. That is exact for convex loops and
 * a reasonable first fill for simple concave character parts; robust ear
 * clipping replaces it later without changing the mesh layout.
 */
object FillTessellator {

    fun tessellate(points: List<StrokePoint>, colorArgb: Int, opacity: Float = 1f): RibbonTessellator.MeshData {
        val ring = sanitise(points)
        if (ring.size < 3) return RibbonTessellator.MeshData(FloatArray(0), IntArray(0))

        val r = ((colorArgb shr 16) and 0xFF) / 255f
        val g = ((colorArgb shr 8) and 0xFF) / 255f
        val b = (colorArgb and 0xFF) / 255f
        val a = ((colorArgb ushr 24) and 0xFF) / 255f * opacity.coerceIn(0f, 1f)

        var cx = 0f
        var cy = 0f
        var cz = 0f
        for (p in ring) {
            cx += p.position.x
            cy += p.position.y
            cz += p.position.z
        }
        val n = ring.size
        cx /= n
        cy /= n
        cz /= n

        val vertices = FloatArray((n + 1) * RibbonTessellator.FLOATS_PER_VERTEX)
        writeVertex(vertices, 0, cx, cy, cz, r, g, b, a)
        for (i in 0 until n) {
            val p = ring[i].position
            writeVertex(vertices, i + 1, p.x, p.y, p.z, r, g, b, a)
        }

        val indices = IntArray(n * 3)
        var k = 0
        for (i in 0 until n) {
            indices[k++] = 0
            indices[k++] = i + 1
            indices[k++] = ((i + 1) % n) + 1
        }
        return RibbonTessellator.MeshData(vertices, indices)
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
    ): RibbonTessellator.MeshData {
        if (points.isEmpty()) return RibbonTessellator.MeshData(FloatArray(0), IntArray(0))

        val w = width.coerceAtLeast(0.5f)
        val step = (w * 1.35f).coerceAtLeast(1.5f)
        val stamps = stampPositions(points, step)
        if (stamps.isEmpty()) return RibbonTessellator.MeshData(FloatArray(0), IntArray(0))

        val r = ((colorArgb shr 16) and 0xFF) / 255f
        val g = ((colorArgb shr 8) and 0xFF) / 255f
        val b = (colorArgb and 0xFF) / 255f
        val a = ((colorArgb ushr 24) and 0xFF) / 255f

        val vertsPerStamp = if (lineType == LineType.SQUARES) 4 else 10
        val trisPerStamp = if (lineType == LineType.SQUARES) 2 else 8
        val vertices = FloatArray(stamps.size * vertsPerStamp * RibbonTessellator.FLOATS_PER_VERTEX)
        val indices = IntArray(stamps.size * trisPerStamp * 3)

        var vBase = 0
        var iBase = 0
        for (s in stamps) {
            val half = w * 0.5f * (0.35f + 0.65f * s.pressure.coerceIn(0f, 1f))
            if (lineType == LineType.SQUARES) {
                writeVertex(vertices, vBase, s.x - half, s.y - half, s.z, r, g, b, a)
                writeVertex(vertices, vBase + 1, s.x + half, s.y - half, s.z, r, g, b, a)
                writeVertex(vertices, vBase + 2, s.x - half, s.y + half, s.z, r, g, b, a)
                writeVertex(vertices, vBase + 3, s.x + half, s.y + half, s.z, r, g, b, a)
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
