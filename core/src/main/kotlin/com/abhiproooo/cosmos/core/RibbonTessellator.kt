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
 * Joins are mitered: each sample's two boundary vertices are offset along the
 * bisector of its incoming and outgoing segment normals, so a corner keeps the
 * same perpendicular width on both sides instead of pinching. The miter length
 * is clamped to [MITER_LIMIT] half-widths so very sharp corners cannot spike.
 * Closed strokes wrap their join at the seam, with or without a repeated first
 * point. Ends stay square (flat); round caps are not yet tessellated.
 *
 * The camera is a uniform orthographic scale, so expanding in world XY and
 * expanding in view space are the same operation today. A perspective/orbit
 * camera will move this expansion after the model-view transform; see ADR 0002.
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

    /** Longest miter, in half-widths. 90-degree corners need 1.414. */
    const val MITER_LIMIT = 2f

    /** Ribbon expansion at `bleed = 1`; 0.75 gives a 75% wider halo per side. */
    const val BLEED_SPREAD = 0.75f

    /** Maximum fractional half-width swing at `roughness = 1`. */
    const val ROUGH_WIDTH_AMPLITUDE = 0.42f

    private const val EPSILON = 1e-5f
    private const val INK_DOT_SEGMENTS = 16

    data class MeshData(val vertices: FloatArray, val indices: IntArray) {
        val indexCount: Int get() = indices.size
    }

    /** Geometry expansion shared by the tessellator and the fragment shader. */
    fun bleedScale(bleed: Float): Float =
        1f + bleed.coerceIn(0f, 1f) * BLEED_SPREAD

    fun tessellate(
        stroke: Stroke,
        minWorldWidth: Float = 0f,
        miterLimit: Float = MITER_LIMIT,
    ): MeshData {
        val pts = stroke.expandedPoints()
        if (pts.isEmpty()) return MeshData(FloatArray(0), IntArray(0))

        val c = stroke.settings.colorArgb
        val r = ((c shr 16) and 0xFF) / 255f
        val g = ((c shr 8) and 0xFF) / 255f
        val b = (c and 0xFF) / 255f
        val a = ((c ushr 24) and 0xFF) / 255f
        val width = maxOf(stroke.settings.width, minWorldWidth).coerceAtLeast(0.01f)
        val minScale = stroke.settings.minPressureScale.coerceIn(0f, 1f)
        val roughness = stroke.settings.roughness.coerceIn(0f, 1f)
        val bleed = stroke.settings.bleed.coerceIn(0f, 1f)
        val spread = bleedScale(bleed)

        fun halfWidthAt(pressure: Float): Float {
            val p = pressure.coerceIn(0f, 1f)
            return width * 0.5f * (minScale + (1f - minScale) * p)
        }

        // A single tap becomes a small dot (or a round bleeding drop), not an
        // invisible stroke.
        if (pts.size == 1) {
            val p = pts[0].position
            val roughFactor = if (roughness > 0f) {
                roughFactors(1, closed = false, roughness = roughness, seed = stroke.id)[0]
            } else {
                1f
            }
            val hw = halfWidthAt(pts[0].pressure) * roughFactor
            if (bleed > 0f) {
                return inkDot(p, hw * spread, r, g, b, a)
            }
            val v = FloatArray(4 * FLOATS_PER_VERTEX)
            writeVertex(v, 0, p.x - hw, p.y - hw, p.z, r, g, b, a, 0f, -1f)
            writeVertex(v, 1, p.x + hw, p.y - hw, p.z, r, g, b, a, 0f, 1f)
            writeVertex(v, 2, p.x - hw, p.y + hw, p.z, r, g, b, a, 1f, -1f)
            writeVertex(v, 3, p.x + hw, p.y + hw, p.z, r, g, b, a, 1f, 1f)
            return MeshData(v, intArrayOf(0, 1, 2, 1, 3, 2))
        }

        // A closed stroke usually repeats its first point at the end. Drop that
        // duplicate and treat the points as a ring, so the seam gets the same
        // miter as every other corner.
        val wantsClosed = stroke.closed && pts.size >= 3
        val ring = if (wantsClosed && samePoint(pts.first(), pts.last())) {
            pts.subList(0, pts.size - 1)
        } else {
            pts
        }
        val closed = wantsClosed && ring.size >= 3
        val n = ring.size
        val roughWidths = if (roughness > 0f) {
            roughFactors(n, closed, roughness, stroke.id)
        } else {
            null
        }
        val v = FloatArray(n * 2 * FLOATS_PER_VERTEX)
        val offset = FloatArray(2)

        for (i in 0 until n) {
            val hasPrev = closed || i > 0
            val hasNext = closed || i < n - 1
            val prev = ring[if (i == 0) n - 1 else i - 1].position
            val next = ring[if (i == n - 1) 0 else i + 1].position
            val hw = halfWidthAt(ring[i].pressure) * (roughWidths?.get(i) ?: 1f) * spread
            val p = ring[i].position
            val u = if (closed) i.toFloat() / n.toFloat() else i.toFloat() / (n - 1).toFloat()

            joinOffset(
                prev = prev,
                current = p,
                next = next,
                hasPrev = hasPrev,
                hasNext = hasNext,
                halfWidth = hw,
                miterLimit = miterLimit,
                out = offset,
            )
            writeVertex(v, i * 2, p.x + offset[0], p.y + offset[1], p.z, r, g, b, a, u, 1f)
            writeVertex(v, i * 2 + 1, p.x - offset[0], p.y - offset[1], p.z, r, g, b, a, u, -1f)
        }

        val quads = if (closed) n else n - 1
        val indices = IntArray(quads * 6)
        var k = 0
        for (i in 0 until quads) {
            val j = (i + 1) % n
            val l0 = i * 2
            val r0 = i * 2 + 1
            val l1 = j * 2
            val r1 = j * 2 + 1
            indices[k++] = l0
            indices[k++] = r0
            indices[k++] = l1
            indices[k++] = r0
            indices[k++] = r1
            indices[k++] = l1
        }

        return MeshData(v, indices)
    }

    /**
     * A single bleeding-ink tap: a triangle fan whose center carries side 0
     * and whose rim carries side 1. The fragment shader then keeps an opaque
     * core inside `1 / spread` and feathers the spill out to the rim.
     */
    private fun inkDot(center: Vec3, radius: Float, r: Float, g: Float, b: Float, a: Float): MeshData {
        val vertices = FloatArray((INK_DOT_SEGMENTS + 1) * FLOATS_PER_VERTEX)
        writeVertex(vertices, 0, center.x, center.y, center.z, r, g, b, a, 0f, 0f)
        for (k in 0 until INK_DOT_SEGMENTS) {
            val angle = (k.toFloat() / INK_DOT_SEGMENTS.toFloat()) * (2f * PI.toFloat())
            val u = k.toFloat() / INK_DOT_SEGMENTS.toFloat()
            writeVertex(
                vertices,
                k + 1,
                center.x + cos(angle) * radius,
                center.y + sin(angle) * radius,
                center.z,
                r,
                g,
                b,
                a,
                u,
                1f,
            )
        }
        val indices = IntArray(INK_DOT_SEGMENTS * 3)
        for (k in 0 until INK_DOT_SEGMENTS) {
            val o = k * 3
            indices[o] = 0
            indices[o + 1] = 1 + k
            indices[o + 2] = 1 + ((k + 1) % INK_DOT_SEGMENTS)
        }
        return MeshData(vertices, indices)
    }

    /**
     * Deterministic per-sample width multipliers for a rough ink pen.
     *
     * Raw hashes are smoothed with two 1-2-1 passes (cyclic for closed loops)
     * and mapped into `1 +/- roughness * ROUGH_WIDTH_AMPLITUDE`. The same
     * stroke id and index always give the same line, so cached meshes and
     * selection highlights match.
     */
    private fun roughFactors(count: Int, closed: Boolean, roughness: Float, seed: Long): FloatArray {
        val amp = roughness.coerceIn(0f, 1f)
        if (amp <= 0f || count <= 0) return FloatArray(count) { 1f }
        var values = FloatArray(count) { i -> randomSigned(seed, i) }
        if (count > 1) {
            repeat(2) {
                val next = FloatArray(count)
                for (i in 0 until count) {
                    val prev = if (closed) (i - 1 + count) % count else maxOf(i - 1, 0)
                    val after = if (closed) (i + 1) % count else minOf(i + 1, count - 1)
                    next[i] = values[prev] * 0.25f + values[i] * 0.5f + values[after] * 0.25f
                }
                values = next
            }
        }
        return FloatArray(count) { i ->
            val smoothed = (values[i] * 1.55f).coerceIn(-1f, 1f)
            1f + amp * ROUGH_WIDTH_AMPLITUDE * smoothed
        }
    }

    private fun randomSigned(seed: Long, index: Int): Float {
        var h = (seed xor (seed ushr 32)).toInt()
        h = h * 0x45d9f3b + (index + 1) * -2048144789
        h = (h xor (h ushr 16)) * 0x45d9f3b
        h = (h xor (h ushr 16)) * 0x45d9f3b
        h = h xor (h ushr 16)
        val bits = (h ushr 8) and 0xFFFFFF
        return bits / 8388607.5f - 1f
    }

    private fun samePoint(a: StrokePoint, b: StrokePoint): Boolean {
        val dx = a.position.x - b.position.x
        val dy = a.position.y - b.position.y
        val dz = a.position.z - b.position.z
        return dx * dx + dy * dy + dz * dz <= EPSILON
    }

    /**
     * Offset from the centreline to one ribbon edge at a join.
     *
     * Both segment normals are summed and normalised, then lengthened by
     * `1 / cos(angle / 2)` so the perpendicular width stays exact. The result is
     * clamped to [miterLimit] half-widths to avoid spikes at near reversals.
     */
    private fun joinOffset(
        prev: Vec3,
        current: Vec3,
        next: Vec3,
        hasPrev: Boolean,
        hasNext: Boolean,
        halfWidth: Float,
        miterLimit: Float,
        out: FloatArray,
    ) {
        val inX = current.x - prev.x
        val inY = current.y - prev.y
        val outX = next.x - current.x
        val outY = next.y - current.y
        val inLength = sqrt(inX * inX + inY * inY)
        val outLength = sqrt(outX * outX + outY * outY)
        val inValid = hasPrev && inLength > EPSILON
        val outValid = hasNext && outLength > EPSILON

        if (!inValid && !outValid) {
            out[0] = 0f
            out[1] = halfWidth
            return
        }

        val n1x = if (inValid) -inY / inLength else 0f
        val n1y = if (inValid) inX / inLength else 0f
        val n2x = if (outValid) -outY / outLength else 0f
        val n2y = if (outValid) outX / outLength else 0f

        if (!inValid) {
            out[0] = n2x * halfWidth
            out[1] = n2y * halfWidth
            return
        }
        if (!outValid) {
            out[0] = n1x * halfWidth
            out[1] = n1y * halfWidth
            return
        }

        var mx = n1x + n2x
        var my = n1y + n2y
        val miterLength = sqrt(mx * mx + my * my)
        // A 180-degree reversal has opposing normals and no bisector.
        if (miterLength <= EPSILON) {
            out[0] = n1x * halfWidth
            out[1] = n1y * halfWidth
            return
        }
        mx /= miterLength
        my /= miterLength

        val cosHalf = mx * n1x + my * n1y
        if (cosHalf <= EPSILON) {
            out[0] = n1x * halfWidth
            out[1] = n1y * halfWidth
            return
        }
        var scale = 1f / cosHalf
        if (scale > miterLimit) scale = miterLimit
        out[0] = mx * halfWidth * scale
        out[1] = my * halfWidth * scale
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
