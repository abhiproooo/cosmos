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
 * principles:
 *
 * 1. every visible boundary stroke (plus carved hole rings) becomes a
 *    centreline polyline;
 * 2. with a non-zero gap closure, open stroke ends are bridged to the nearest
 *    centreline point within the gap distance, sealing small breaks;
 * 3. the centreline walls are rasterised as thin barriers, so the flooded
 *    mask reaches the stroke centreline rather than stopping inside the brush
 *    width, and the enclosed area is flood-filled from the seed;
 * 4. the mask's crack boundary is traced and each corner is snapped back onto
 *    the nearest centreline (or sharp centreline corner). The result is a
 *    clean vector ring that sits under the outline instead of leaving an
 *    inset, stair-stepped seam.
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

    private data class Segment(val a: Vec2, val b: Vec2)

    private data class Path(val points: List<Vec2>, val closed: Boolean, val hole: Boolean = false)

    private data class Centerlines(
        val paths: List<Path>,
        val segments: List<Segment>,
        val endpoints: List<Vec2>,
    )

    fun findRegions(
        strokes: List<Stroke>,
        seed: Vec2,
        precision: Int = 320,
        gap: Float = 0f,
        inverted: Boolean = false,
    ): List<Region> {
        val centerlines = buildCenterlines(strokes)
        if (centerlines.segments.isEmpty()) return emptyList()
        val bridges = buildGapBridges(centerlines.segments, centerlines.endpoints, gap)
        val walls = centerlines.segments + bridges
        if (walls.isEmpty()) return emptyList()

        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (s in walls) {
            minX = min(minX, min(s.a.x, s.b.x))
            minY = min(minY, min(s.a.y, s.b.y))
            maxX = max(maxX, max(s.a.x, s.b.x))
            maxY = max(maxY, max(s.a.y, s.b.y))
        }
        if (minX > maxX) return emptyList()

        val extent = max(maxX - minX, maxY - minY).coerceAtLeast(1f)
        var cell = (extent / precision.toFloat().coerceIn(64f, 512f)).coerceAtLeast(0.08f)
        var pad = max(1f, cell * 3f)
        var cols = (ceil((maxX - minX + pad * 2f) / cell).toInt() + 1).coerceAtLeast(3)
        var rows = (ceil((maxY - minY + pad * 2f) / cell).toInt() + 1).coerceAtLeast(3)

        // Keep the mask bounded even for a very large drawing.
        while (cols.toLong() * rows.toLong() > 400_000L) {
            cell *= 1.6f
            pad = max(1f, cell * 3f)
            cols = (ceil((maxX - minX + pad * 2f) / cell).toInt() + 1).coerceAtLeast(3)
            rows = (ceil((maxY - minY + pad * 2f) / cell).toInt() + 1).coerceAtLeast(3)
        }

        val originX = minX - pad
        val originY = minY - pad
        val blocked = BooleanArray(cols * rows)
        rasterise(walls, originX, originY, cell, cols, rows, blocked)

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

        // For a normal fill, reaching the padded raster edge means the seed
        // lies in the unbounded exterior rather than an enclosed region. The
        // exterior can have inner boundary loops around the artwork too, so
        // it is not enough to discard the border-touching loop alone.
        if (!inverted) {
            for (x in 0 until cols) {
                if (mask[x] || mask[(rows - 1) * cols + x]) return emptyList()
            }
            for (y in 0 until rows) {
                if (mask[y * cols] || mask[y * cols + cols - 1]) return emptyList()
            }
        }

        val rawLoops = traceLoops(mask, cols, rows, originX, originY, cell)

        // The flood that reaches the raster border is the unbounded exterior,
        // not a fillable region enclosed by strokes, so drop border-touching
        // loops before snapping them to the artwork.
        val interiorLoops = rawLoops.filter {
            !loopTouchesBorder(it, originX, originY, cell, cols, rows)
        }
        if (interiorLoops.isEmpty()) return emptyList()

        val corners = cornerCandidates(centerlines.paths, bridges)
        val snapRadius = cell * 2.2f
        val loops = interiorLoops.mapNotNull { raw ->
            val snapped = snapLoop(raw, walls, corners, cell, snapRadius)
            if (snapped.size >= 3 && abs(Polygons.signedArea(snapped)) > cell * cell * 0.5f) {
                snapped
            } else {
                null
            }
        }
        if (loops.isEmpty()) return emptyList()
        return buildRegions(loops)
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

    // ------------------------------------------------------------- centerline

    private fun buildCenterlines(strokes: List<Stroke>): Centerlines {
        val paths = ArrayList<Path>()
        for (stroke in strokes) {
            if (stroke.fillOnly) continue
            val expanded = stroke.expandedPoints()
            if (expanded.isEmpty()) continue
            val main = expanded.map { it.xy() }
            paths.add(Path(main, stroke.closed))
            for (hole in stroke.holes) {
                if (hole.size < 2) continue
                paths.add(Path(hole.map { it.xy() }, closed = true, hole = true))
            }
        }

        val segments = ArrayList<Segment>()
        val endpoints = ArrayList<Vec2>()
        for (path in paths) {
            var pts = path.points
            if (pts.isEmpty()) continue
            if (path.closed && pts.size > 1 && samePoint(pts.first(), pts.last())) {
                pts = pts.dropLast(1)
            }
            if (pts.size == 1) {
                segments.add(Segment(pts[0], pts[0]))
                if (!path.closed && !path.hole) endpoints.add(pts[0])
                continue
            }
            for (i in 0 until pts.size - 1) {
                segments.add(Segment(pts[i], pts[i + 1]))
            }
            if (path.closed && pts.size >= 3) {
                segments.add(Segment(pts.last(), pts.first()))
            }
            if (!path.closed && !path.hole) {
                endpoints.add(pts.first())
                endpoints.add(pts.last())
            }
        }
        return Centerlines(paths, segments, endpoints)
    }

    /**
     * Adds virtual sealing segments between open stroke ends and the nearest
     * centreline within [gap]. The bridge is only part of region detection and
     * snapping; no stroke geometry is changed.
     */
    private fun buildGapBridges(
        segments: List<Segment>,
        endpoints: List<Vec2>,
        gap: Float,
    ): List<Segment> {
        if (gap <= 0f || endpoints.isEmpty()) return emptyList()
        val gap2 = gap * gap
        val out = ArrayList<Segment>()
        for (end in endpoints) {
            var best: Vec2? = null
            var bestD2 = gap2
            for (s in segments) {
                // The segment that starts or ends at this open end is not a gap.
                if (samePoint(end, s.a) || samePoint(end, s.b)) continue
                val q = closestOnSegment(end, s.a, s.b)
                val dx = q.x - end.x
                val dy = q.y - end.y
                val d2 = dx * dx + dy * dy
                if (d2 <= bestD2) {
                    bestD2 = d2
                    best = q
                }
            }
            val target = best ?: continue
            val dx = target.x - end.x
            val dy = target.y - end.y
            if (dx * dx + dy * dy <= 1e-8f) continue
            val duplicate = out.any { s ->
                (samePoint(s.a, end) && samePoint(s.b, target)) ||
                    (samePoint(s.a, target) && samePoint(s.b, end))
            }
            if (!duplicate) out.add(Segment(end, target))
        }
        return out
    }

    private fun cornerCandidates(paths: List<Path>, bridges: List<Segment>): List<Vec2> {
        val out = ArrayList<Vec2>()
        for (path in paths) {
            var pts = path.points
            if (pts.isEmpty()) continue
            if (path.closed && pts.size > 1 && samePoint(pts.first(), pts.last())) {
                pts = pts.dropLast(1)
            }
            if (pts.size == 1) {
                out.add(pts[0])
                continue
            }
            if (path.closed && pts.size >= 3) {
                val n = pts.size
                for (i in 0 until n) {
                    val prev = pts[(i - 1 + n) % n]
                    val cur = pts[i]
                    val next = pts[(i + 1) % n]
                    if (isSharpCorner(prev, cur, next)) out.add(cur)
                }
            } else {
                out.add(pts.first())
                for (i in 1 until pts.size - 1) {
                    if (isSharpCorner(pts[i - 1], pts[i], pts[i + 1])) out.add(pts[i])
                }
                out.add(pts.last())
            }
        }
        for (bridge in bridges) {
            out.add(bridge.a)
            out.add(bridge.b)
        }
        return out
    }

    private fun isSharpCorner(prev: Vec2, cur: Vec2, next: Vec2): Boolean {
        val ax = cur.x - prev.x
        val ay = cur.y - prev.y
        val bx = next.x - cur.x
        val by = next.y - cur.y
        val la = sqrt(ax * ax + ay * ay)
        val lb = sqrt(bx * bx + by * by)
        if (la < 1e-4f || lb < 1e-4f) return false
        val cos = (ax * bx + ay * by) / (la * lb)
        // More than ~35 degrees of turn is a deliberate corner, not a smooth
        // curve sample.
        return cos < 0.819f
    }

    // ------------------------------------------------------------- raster

    private fun rasterise(
        segments: List<Segment>,
        originX: Float,
        originY: Float,
        cell: Float,
        cols: Int,
        rows: Int,
        blocked: BooleanArray,
    ) {
        val radius = cell * 0.8f
        val radius2 = radius * radius
        val step = (cell * 0.35f).coerceAtLeast(1e-4f)
        for (segment in segments) {
            val dx = segment.b.x - segment.a.x
            val dy = segment.b.y - segment.a.y
            val length = sqrt(dx * dx + dy * dy)
            val samples = if (length < 1e-5f) 0 else ceil(length / step).toInt().coerceAtLeast(1)
            for (i in 0..samples) {
                val t = if (samples == 0) 0f else i.toFloat() / samples.toFloat()
                val px = segment.a.x + dx * t
                val py = segment.a.y + dy * t
                val cx = ((px - originX) / cell).toInt().coerceIn(0, cols - 1)
                val cy = ((py - originY) / cell).toInt().coerceIn(0, rows - 1)
                val x0 = max(0, cx - 1)
                val x1 = min(cols - 1, cx + 1)
                val y0 = max(0, cy - 1)
                val y1 = min(rows - 1, cy + 1)
                for (y in y0..y1) {
                    val wy = originY + (y + 0.5f) * cell
                    for (x in x0..x1) {
                        val index = y * cols + x
                        if (blocked[index]) continue
                        val wx = originX + (x + 0.5f) * cell
                        val ddx = wx - px
                        val ddy = wy - py
                        if (ddx * ddx + ddy * ddy <= radius2) {
                            blocked[index] = true
                        }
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
            val ring = Polygons.cleanRing(corners)
            if (ring.size >= 3 && abs(Polygons.signedArea(ring)) > cell * cell * 0.5f) {
                loops.add(ring)
            }
        }
        return loops
    }

    // ------------------------------------------------------------- snapping

    private fun snapLoop(
        raw: List<Vec2>,
        walls: List<Segment>,
        corners: List<Vec2>,
        cell: Float,
        snapRadius: Float,
    ): List<Vec2> {
        val snapped = ArrayList<Vec2>(raw.size)
        val cornerRadius2 = snapRadius * snapRadius
        for (p in raw) {
            var nearestCorner: Vec2? = null
            var cornerD2 = cornerRadius2
            for (c in corners) {
                val dx = c.x - p.x
                val dy = c.y - p.y
                val d2 = dx * dx + dy * dy
                if (d2 <= cornerD2) {
                    cornerD2 = d2
                    nearestCorner = c
                }
            }
            if (nearestCorner != null) {
                snapped.add(nearestCorner)
                continue
            }
            var best = p
            var bestD2 = Float.MAX_VALUE
            for (s in walls) {
                val q = closestOnSegment(p, s.a, s.b)
                val dx = q.x - p.x
                val dy = q.y - p.y
                val d2 = dx * dx + dy * dy
                if (d2 < bestD2) {
                    bestD2 = d2
                    best = q
                }
            }
            snapped.add(best)
        }
        val simplified = Polygons.simplify(Polygons.cleanRing(snapped), cell * 0.35f)
        return dropCollinear(Polygons.cleanRing(simplified), cell * 0.05f)
    }

    /**
     * Removes points that sit on the straight span between their neighbours.
     * Ring-aware simplification starts at an arbitrary grid seam, so the last
     * point can otherwise remain as a near-duplicate collinear point on the
     * first edge.
     */
    private fun dropCollinear(ring: List<Vec2>, epsilon: Float): List<Vec2> {
        if (ring.size < 4) return ring
        val out = ArrayList<Vec2>(ring.size)
        for (i in ring.indices) {
            val prev = ring[(i - 1 + ring.size) % ring.size]
            val cur = ring[i]
            val next = ring[(i + 1) % ring.size]
            val abx = next.x - prev.x
            val aby = next.y - prev.y
            val len = sqrt(abx * abx + aby * aby)
            if (len <= 1e-6f) continue
            val cross = (cur.x - prev.x) * aby - (cur.y - prev.y) * abx
            val dist = abs(cross) / len
            val ax = cur.x - prev.x
            val ay = cur.y - prev.y
            val bx = next.x - cur.x
            val by = next.y - cur.y
            // Keep U-turns/spikes; drop only points continuing in the same
            // direction along the line through their neighbours.
            if (dist <= epsilon && ax * bx + ay * by >= 0f) continue
            out.add(cur)
        }
        return if (out.size >= 3) out else ring
    }

    private fun closestOnSegment(p: Vec2, a: Vec2, b: Vec2): Vec2 {
        val abx = b.x - a.x
        val aby = b.y - a.y
        val len2 = abx * abx + aby * aby
        if (len2 < 1e-9f) return a
        val t = (((p.x - a.x) * abx + (p.y - a.y) * aby) / len2).coerceIn(0f, 1f)
        return Vec2(a.x + abx * t, a.y + aby * t)
    }

    private fun samePoint(a: Vec2, b: Vec2, epsilon: Float = 1e-3f): Boolean =
        abs(a.x - b.x) <= epsilon && abs(a.y - b.y) <= epsilon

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
}
