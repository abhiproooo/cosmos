package com.abhiproooo.cosmos.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Multi-stroke region detection for the Fill tool.
 *
 * Blender's Pixel fill solver rasterises the boundary strokes and flood-fills
 * the enclosed region. This is the same idea, implemented from first
 * principles: rasterise every visible boundary stroke with its brush width
 * (plus an optional gap-closure radius), flood the connected free area, then
 * trace the mask's crack boundary into world-space rings.
 *
 * This is deliberately a detector, not a renderer: the result is one or more
 * vector rings that the editor turns into ordinary fill strokes.
 */
object RegionFill {

    data class Region(
        val outer: List<Vec2>,
        val holes: List<List<Vec2>> = emptyList(),
        /**
         * True when the flood reached the raster edge. Such a region is the
         * open background, not a shape enclosed by strokes, so the Fill tool
         * refuses it.
         */
        val touchesBorder: Boolean = false,
    )

    private data class Segment(val a: Vec2, val b: Vec2, val radius: Float)

    fun findRegions(
        strokes: List<Stroke>,
        seed: Vec2,
        precision: Int = 256,
        gap: Float = 0f,
        inverted: Boolean = false,
    ): List<Region> {
        val segments = buildSegments(strokes)
        if (segments.isEmpty()) return emptyList()

        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var pad = 1f
        for (s in segments) {
            minX = min(minX, min(s.a.x, s.b.x))
            minY = min(minY, min(s.a.y, s.b.y))
            maxX = max(maxX, max(s.a.x, s.b.x))
            maxY = max(maxY, max(s.a.y, s.b.y))
            pad = max(pad, s.radius + gap * 0.5f)
        }
        if (minX > maxX) return emptyList()

        val extent = max(maxX - minX, maxY - minY).coerceAtLeast(1f)
        var cell = (extent / precision.toFloat().coerceIn(64f, 512f)).coerceAtLeast(0.35f)
        var cols = (ceil((maxX - minX + pad * 2f) / cell).toInt() + 1).coerceAtLeast(3)
        var rows = (ceil((maxY - minY + pad * 2f) / cell).toInt() + 1).coerceAtLeast(3)

        // Keep the mask bounded even for a very large drawing.
        while (cols.toLong() * rows.toLong() > 400_000L) {
            cell *= 1.6f
            cols = (ceil((maxX - minX + pad * 2f) / cell).toInt() + 1).coerceAtLeast(3)
            rows = (ceil((maxY - minY + pad * 2f) / cell).toInt() + 1).coerceAtLeast(3)
        }

        val originX = minX - pad
        val originY = minY - pad
        val blocked = BooleanArray(cols * rows)
        rasterise(segments, originX, originY, cell, cols, rows, gap, blocked)

        val sx = ((seed.x - originX) / cell).toInt().coerceIn(0, cols - 1)
        val sy = ((seed.y - originY) / cell).toInt().coerceIn(0, rows - 1)
        if (!inverted && blocked[sy * cols + sx]) return emptyList()

        val mask = BooleanArray(cols * rows)
        val queue = IntArray(cols * rows)
        var head = 0
        var tail = 0

        fun push(x: Int, y: Int) {
            if (x < 0 || y < 0 || x >= cols || y >= rows) return
            val index = y * cols + x
            if (mask[index] || blocked[index]) return
            mask[index] = true
            queue[tail++] = index
        }

        if (inverted) {
            for (x in 0 until cols) {
                push(x, 0)
                push(x, rows - 1)
            }
            for (y in 0 until rows) {
                push(0, y)
                push(cols - 1, y)
            }
        } else {
            push(sx, sy)
        }

        while (head < tail) {
            val index = queue[head++]
            val x = index % cols
            val y = index / cols
            push(x - 1, y)
            push(x + 1, y)
            push(x, y - 1)
            push(x, y + 1)
        }

        val loops = traceLoops(mask, cols, rows, originX, originY, cell)
        if (loops.isEmpty()) return emptyList()

        // The flood that reaches the raster border is the unbounded exterior,
        // not a fillable region enclosed by strokes, so drop border-touching
        // loops before building regions.
        val interiorLoops = loops.filter { !loopTouchesBorder(it, originX, originY, cell, cols, rows) }
        if (interiorLoops.isEmpty()) return emptyList()
        return buildRegions(interiorLoops)
    }

    private fun loopTouchesBorder(
        loop: List<Vec2>,
        originX: Float,
        originY: Float,
        cell: Float,
        cols: Int,
        rows: Int,
    ): Boolean {
        val pad = cell * 1.5f
        val maxX = originX + (cols - 1) * cell
        val maxY = originY + (rows - 1) * cell
        return loop.any { p ->
            p.x < originX + pad || p.x > maxX - pad || p.y < originY + pad || p.y > maxY - pad
        }
    }

    // ------------------------------------------------------------- raster

    private fun buildSegments(strokes: List<Stroke>): List<Segment> {
        val out = ArrayList<Segment>()
        for (stroke in strokes) {
            if (stroke.fillOnly) continue
            val strokePoints = stroke.expandedPoints()
            if (strokePoints.isEmpty()) continue
            val radius = (stroke.settings.width * 0.5f).coerceAtLeast(0.35f)
            if (strokePoints.size == 1) {
                val p = strokePoints[0].xy()
                out.add(Segment(p, p, radius))
                continue
            }
            for (i in 0 until strokePoints.size - 1) {
                out.add(Segment(strokePoints[i].xy(), strokePoints[i + 1].xy(), radius))
            }
            if (stroke.closed) {
                out.add(Segment(strokePoints.last().xy(), strokePoints.first().xy(), radius))
            }
        }
        return out
    }

    private fun rasterise(
        segments: List<Segment>,
        originX: Float,
        originY: Float,
        cell: Float,
        cols: Int,
        rows: Int,
        gap: Float,
        blocked: BooleanArray,
    ) {
        for (segment in segments) {
            val radius = segment.radius + gap * 0.5f + cell * 0.5f
            val minX = (min(segment.a.x, segment.b.x) - radius - originX) / cell
            val maxX = (max(segment.a.x, segment.b.x) + radius - originX) / cell
            val minY = (min(segment.a.y, segment.b.y) - radius - originY) / cell
            val maxY = (max(segment.a.y, segment.b.y) + radius - originY) / cell
            val x0 = minX.toInt().coerceAtLeast(0)
            val x1 = maxX.toInt().coerceAtMost(cols - 1)
            val y0 = minY.toInt().coerceAtLeast(0)
            val y1 = maxY.toInt().coerceAtMost(rows - 1)
            for (y in y0..y1) {
                val wy = originY + (y + 0.5f) * cell
                for (x in x0..x1) {
                    val index = y * cols + x
                    if (blocked[index]) continue
                    val wx = originX + (x + 0.5f) * cell
                    if (Polygons.distanceToSegment(Vec2(wx, wy), segment.a, segment.b) <= radius) {
                        blocked[index] = true
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------- tracing

    private data class Edge(val x1: Int, val y1: Int, val x2: Int, val y2: Int)

    private fun key(x: Int, y: Int): Long = x.toLong() * 1_000_003L + y

    private fun traceLoops(
        mask: BooleanArray,
        cols: Int,
        rows: Int,
        originX: Float,
        originY: Float,
        cell: Float,
    ): List<List<Vec2>> {
        val edges = ArrayList<Edge>()
        for (y in 0 until rows) {
            for (x in 0 until cols) {
                val index = y * cols + x
                if (!mask[index]) continue
                if (y == 0 || !mask[index - cols]) edges.add(Edge(x, y, x + 1, y))
                if (x == cols - 1 || !mask[index + 1]) edges.add(Edge(x + 1, y, x + 1, y + 1))
                if (y == rows - 1 || !mask[index + cols]) edges.add(Edge(x + 1, y + 1, x, y + 1))
                if (x == 0 || !mask[index - 1]) edges.add(Edge(x, y + 1, x, y))
            }
        }
        if (edges.isEmpty()) return emptyList()

        val byStart = HashMap<Long, ArrayDeque<Int>>()
        for (i in edges.indices) {
            val e = edges[i]
            byStart.getOrPut(key(e.x1, e.y1)) { ArrayDeque() }.addLast(i)
        }
        val used = BooleanArray(edges.size)
        val loops = ArrayList<List<Vec2>>()

        for (startIndex in edges.indices) {
            if (used[startIndex]) continue
            val startEdge = edges[startIndex]
            val startKey = key(startEdge.x1, startEdge.y1)
            val corners = ArrayList<Vec2>(64)
            var currentIndex = startIndex
            var closed = false

            while (true) {
                if (currentIndex < 0 || currentIndex >= edges.size) break
                if (used[currentIndex]) break
                used[currentIndex] = true
                val edge = edges[currentIndex]
                corners.add(
                    Vec2(originX + edge.x1 * cell, originY + edge.y1 * cell)
                )
                val endKey = key(edge.x2, edge.y2)
                if (endKey == startKey) {
                    closed = true
                    break
                }
                val candidates = byStart[endKey] ?: break
                var next = -1
                while (candidates.isNotEmpty() && next < 0) {
                    val candidate = candidates.removeLast()
                    if (!used[candidate]) next = candidate
                }
                if (next < 0) break
                currentIndex = next
            }

            if (!closed || corners.size < 3) continue
            val simplified = Polygons.cleanRing(
                Polygons.simplify(corners, cell * 0.75f)
            )
            if (simplified.size >= 3 && abs(Polygons.signedArea(simplified)) > cell * cell) {
                loops.add(simplified)
            }
        }
        return loops
    }

    // ------------------------------------------------------------- regions

    private fun buildRegions(loops: List<List<Vec2>>): List<Region> {
        if (loops.size == 1) return listOf(Region(loops[0], touchesBorder = false))
        val areas = loops.map { abs(Polygons.signedArea(it)) }
        val parent = IntArray(loops.size) { -1 }
        for (i in loops.indices) {
            val probe = loops[i].first()
            var best = -1
            var bestArea = Float.MAX_VALUE
            for (j in loops.indices) {
                if (i == j) continue
                if (areas[j] <= areas[i]) continue
                if (!Polygons.contains(loops[j], probe)) continue
                if (areas[j] < bestArea) {
                    bestArea = areas[j]
                    best = j
                }
            }
            parent[i] = best
        }

        fun depth(i: Int): Int {
            var d = 0
            var p = parent[i]
            var guard = loops.size
            while (p >= 0 && guard-- > 0) {
                d++
                p = parent[p]
            }
            return d
        }

        val out = ArrayList<Region>()
        for (i in loops.indices) {
            if (depth(i) % 2 != 0) continue
            val holes = ArrayList<List<Vec2>>()
            for (j in loops.indices) {
                if (parent[j] == i && depth(j) % 2 == 1) holes.add(loops[j])
            }
            out.add(Region(loops[i], holes, touchesBorder = false))
        }
        return out
    }

    /** True when [point] is inside one of the region rings, honouring holes. */
    fun containsRegion(region: Region, point: Vec2): Boolean {
        if (!Polygons.contains(region.outer, point)) return false
        return region.holes.none { Polygons.contains(it, point) }
    }

    /** Distance from a point to the nearest region edge; used by fill hit tests. */
    fun distanceToRegion(region: Region, point: Vec2): Float {
        var best = Float.MAX_VALUE
        fun ringDistance(ring: List<Vec2>) {
            for (i in ring.indices) {
                val d = Polygons.distanceToSegment(point, ring[i], ring[(i + 1) % ring.size])
                best = min(best, d)
            }
        }
        ringDistance(region.outer)
        for (hole in region.holes) ringDistance(hole)
        return best
    }

    @Suppress("unused")
    private fun length(a: Vec2, b: Vec2): Float = sqrt((b.x - a.x) * (b.x - a.x) + (b.y - a.y) * (b.y - a.y))
}
