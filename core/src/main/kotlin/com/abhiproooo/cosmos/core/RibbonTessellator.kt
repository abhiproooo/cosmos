package com.abhiproooo.cosmos.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Converts a [Stroke] into a triangle ribbon.
 *
 * This is the only place stroke geometry is built. Once uploaded to the GPU the
 * mesh is cached and only ever *deformed* (bones, layer transforms), never
 * re-tessellated. Re-tessellation happens only when points/width/colour change.
 *
 * Ribbon ends are square (flat); the ribbon end is a perpendicular cut across
 * the width. Round caps are not yet tessellated.
 *
 * Vertex layout (17 floats, interleaved):
 *  0..2   position xyz
 *  3..6   colour rgba
 *  7      u (arc parameter 0..1)
 *  8      side (-1..+1 across the ribbon width)
 *  9..12  bone indices  (reserved for skinning, currently 0)
 *  13..16 bone weights  (reserved for skinning, currently 1,0,0,0)
 */
object RibbonTessellator {

    const val FLOATS_PER_VERTEX = 17

    data class MeshData(val vertices: FloatArray, val indices: IntArray) {
        val indexCount: Int get() = indices.size
    }

    fun tessellate(stroke: Stroke): MeshData {
        val pts = stroke.points
        if (pts.isEmpty()) return MeshData(FloatArray(0), IntArray(0))

        val c = stroke.settings.colorArgb
        val r = ((c shr 16) and 0xFF) / 255f
        val g = ((c shr 8) and 0xFF) / 255f
        val b = (c and 0xFF) / 255f
        val a = ((c ushr 24) and 0xFF) / 255f
        val width = stroke.settings.width.coerceAtLeast(0.5f)
        val minScale = stroke.settings.minPressureScale.coerceIn(0f, 1f)

        fun halfWidthAt(pressure: Float): Float {
            val p = pressure.coerceIn(0f, 1f)
            return width * 0.5f * (minScale + (1f - minScale) * p)
        }

        // A single tap becomes a small dot quad, not an invisible stroke.
        if (pts.size == 1) {
            val p = pts[0].position
            val hw = halfWidthAt(pts[0].pressure)
            val v = FloatArray(4 * FLOATS_PER_VERTEX)
            writeVertex(v, 0, p.x - hw, p.y - hw, p.z, r, g, b, a, 0f, -1f)
            writeVertex(v, 1, p.x + hw, p.y - hw, p.z, r, g, b, a, 0f, 1f)
            writeVertex(v, 2, p.x - hw, p.y + hw, p.z, r, g, b, a, 1f, -1f)
            writeVertex(v, 3, p.x + hw, p.y + hw, p.z, r, g, b, a, 1f, 1f)
            return MeshData(v, intArrayOf(0, 1, 2, 1, 3, 2))
        }

        val n = pts.size
        val v = FloatArray(n * 2 * FLOATS_PER_VERTEX)

        for (i in 0 until n) {
            val prev = pts[(i - 1).coerceAtLeast(0)].position
            val next = pts[(i + 1).coerceAtMost(n - 1)].position
            val tx = next.x - prev.x
            val ty = next.y - prev.y
            val len = sqrt(tx * tx + ty * ty)
            // Normal of the local tangent; degenerate tangents fall back to +Y.
            val nx = if (len > 1e-6f) -ty / len else 0f
            val ny = if (len > 1e-6f) tx / len else 1f

            val hw = halfWidthAt(pts[i].pressure)
            val p = pts[i].position
            val u = i.toFloat() / (n - 1).toFloat()

            writeVertex(v, i * 2, p.x + nx * hw, p.y + ny * hw, p.z, r, g, b, a, u, 1f)
            writeVertex(v, i * 2 + 1, p.x - nx * hw, p.y - ny * hw, p.z, r, g, b, a, u, -1f)
        }

        val indices = IntArray((n - 1) * 6)
        var k = 0
        for (i in 0 until n - 1) {
            val l0 = i * 2
            val r0 = i * 2 + 1
            val l1 = (i + 1) * 2
            val r1 = (i + 1) * 2 + 1
            indices[k++] = l0
            indices[k++] = r0
            indices[k++] = l1
            indices[k++] = r0
            indices[k++] = r1
            indices[k++] = l1
        }

        return MeshData(v, indices)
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
        u: Float,
        side: Float,
    ) {
        val o = vertexIndex * FLOATS_PER_VERTEX
        out[o] = x
        out[o + 1] = y
        out[o + 2] = z
        out[o + 3] = r
        out[o + 4] = g
        out[o + 5] = b
        out[o + 6] = a
        out[o + 7] = u
        out[o + 8] = side
        // reserved skinning slots: bone 0, weight 1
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
