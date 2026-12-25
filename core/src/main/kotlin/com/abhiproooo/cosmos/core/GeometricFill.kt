package com.abhiproooo.cosmos.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Geometry-based enclosed-region finder used by the Fill tool's Delaunay
 * solver.
 *
 * Instead of rasterising, every boundary segment is split at intersections to
 * form a planar graph. Half-edges are then walked around each face, faces are
 * selected by the fill seeds, and the union boundary of the selected faces is
 * traced. This yields fills that follow authored geometry exactly and do not
 * depend on viewport resolution. Dragging across adjacent faces removes their
 * shared internal walls, producing one combined fill.
 */
internal object GeometricFill {

    private data class HalfEdge(val from: Int, val to: Int)

    private class Face(val ring: List<Vec2>, val halfEdges: List<Int>)

    private class Vertex(val x: Float, val y: Float)

    fun findRegions(
        walls: List<Pair<Vec2, Vec2>>,
        seeds: List<Vec2>,
        options: RegionFillOptions,
    ): List<RegionFill.Region> {
        val segments = walls.mapNotNull { (a, b) ->
            val dx = b.x - a.x
            val dy = b.y - a.y
            if (dx * dx + dy * dy < 1e-8f) null else a to b
        }
        if (segments.isEmpty() || seeds.isEmpty()) return emptyList()

        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for ((a, b) in segments) {
            minX = min(minX, min(a.x, b.x))
            minY = min(minY, min(a.y, b.y))
            maxX = max(maxX, max(a.x, b.x))
            maxY = max(maxY, max(a.y, b.y))
        }
        val extent = max(maxX - minX, maxY - minY).coerceAtLeast(1f)

        val graph = buildPlanarGraph(segments, extent)
        val faces = ArrayList<Face>()
        val faceOf = IntArray(graph.halfEdges.size) { -1 }
        val twin = graph.twin
        val visited = BooleanArray(graph.halfEdges.size)
        for (start in graph.halfEdges.indices) {
            if (visited[start]) continue
            val cycle = ArrayList<Int>()
            var cur = start
            var guard = graph.halfEdges.size + 4
            while (!visited[cur] && guard-- > 0) {
                visited[cur] = true
                cycle.add(cur)
                cur = graph.next[cur]
                if (cur < 0) break
                if (cur == start) break
            }
            if (cycle.isEmpty()) continue
            val ring = Polygons.cleanRing(cycle.map { id ->
                val v = graph.vertices[graph.halfEdges[id].from]
                Vec2(v.x, v.y)
            })
            val area = if (ring.size >= 3) Polygons.signedArea(ring) else 0f
            if (ring.size >= 3 && area > extent * extent * 1e-6f) {
                val faceIndex = faces.size
                faces.add(Face(ring, cycle))
                for (id in cycle) faceOf[id] = faceIndex
            }
        }
        if (faces.isEmpty()) return emptyList()

        val probes = faces.map { interiorProbe(it.ring, extent) }
        val areas = faces.map { abs(Polygons.signedArea(it.ring)) }
        val parent = IntArray(faces.size) { -1 }
        for (i in faces.indices) {
            var best = -1
            var bestArea = Float.MAX_VALUE
            val probe = probes[i] ?: continue
            for (j in faces.indices) {
                if (i == j || areas[j] <= areas[i]) continue
                if (!Polygons.contains(faces[j].ring, probe)) continue
                if (areas[j] < bestArea) {
                    bestArea = areas[j]
                    best = j
                }
            }
            parent[i] = best
        }

        val selected = sortedSetOf<Int>()
        for (seed in seeds) {
            var hit = -1
            var hitArea = Float.MAX_VALUE
            for (i in faces.indices) {
                if (!Polygons.contains(faces[i].ring, seed)) continue
                if (areas[i] < hitArea) {
                    hitArea = areas[i]
                    hit = i
                }
            }
            if (hit >= 0) selected.add(hit)
        }

        if (options.inverted) {
            val pad = max(1f, extent * 0.25f)
            val rect = listOf(
                Vec2(minX - pad, minY - pad),
                Vec2(maxX + pad, minY - pad),
                Vec2(maxX + pad, maxY + pad),
                Vec2(minX - pad, maxY + pad),
            )
            val holeFaces: Set<Int> = if (selected.isNotEmpty()) {
                selected
            } else {
                faces.indices.filter { parent[it] == -1 }.toSet()
            }
            val holes = holeFaces.map { faces[it].ring }
            return listOf(RegionFill.Region(outer = rect, holes = holes, touchesBorder = true))
        }

        if (selected.isEmpty()) return emptyList()

        // Walk the boundary of the union of all selected faces. Half-edges whose
        // twin is also selected are internal borders and are skipped.
        val boundary = ArrayList<Int>()
        for (id in graph.halfEdges.indices) {
            val f = faceOf[id]
            if (f !in selected) continue
            val twinFace = faceOf[twin[id]]
            if (twinFace in selected) continue
            boundary.add(id)
        }

        val loops = ArrayList<List<Vec2>>()
        val outgoing = HashMap<Int, ArrayList<Int>>()
        for (id in boundary) outgoing.getOrPut(graph.halfEdges[id].from) { ArrayList() }.add(id)
        val used = HashSet<Int>()
        val minLoopArea = extent * extent * 1e-6f
        for (startId in boundary) {
            if (startId in used) continue
            val ring = ArrayList<Vec2>(32)
            var cur = startId
            var guard = boundary.size + 4
            while (guard-- > 0) {
                if (!used.add(cur)) break
                val from = graph.halfEdges[cur].from
                val v = graph.vertices[from]
                ring.add(Vec2(v.x, v.y))
                val to = graph.halfEdges[cur].to
                val candidates = outgoing[to].orEmpty().filter { it !in used }
                if (candidates.isEmpty()) {
                    break
                }
                cur = if (candidates.size == 1) {
                    candidates[0]
                } else {
                    // Keep the selected fill on the left: take the outgoing edge
                    // closest to a left turn from the incoming direction.
                    chooseBoundaryNext(graph, cur, candidates)
                }
                if (cur == startId) break
            }
            val clean = Polygons.cleanRing(ring)
            if (clean.size >= 3 && abs(Polygons.signedArea(clean)) > minLoopArea) loops.add(clean)
        }

        // Nested faces that were not selected become holes in the selected face.
        val holeLoops = ArrayList<List<Vec2>>()
        for (f in selected) {
            for (j in faces.indices) {
                if (parent[j] == f && j !in selected) holeLoops.add(faces[j].ring)
            }
        }
        loops.addAll(holeLoops)
        if (loops.isEmpty()) return emptyList()
        var regions = RegionFill.buildRegions(loops)
        // Pull nested hole loops out of regions that ended up with the wrong
        // parity when a selected face itself is nested; keep only regions whose
        // outer came from the boundary walk.
        val boundaryLoopKeys = loops.dropLast(holeLoops.size)
            .map { loopKey(it) }.toSet()
        regions = regions.filter { loopKey(it.outer) in boundaryLoopKeys }
        if (regions.isEmpty()) {
            // Fallback: wrap the first boundary loop directly.
            val outer = loops.firstOrNull() ?: return emptyList()
            return listOf(RegionFill.Region(outer, holes = holeLoops, touchesBorder = false))
        }
        return regions
    }

    private fun loopKey(ring: List<Vec2>): String {
        if (ring.isEmpty()) return ""
        val p = ring.first()
        return "${(p.x * 100f).roundToLong()}:${(p.y * 100f).roundToLong()}:${ring.size}"
    }

    private fun chooseBoundaryNext(graph: PlanarGraph, cur: Int, candidates: List<Int>): Int {
        val e = graph.halfEdges[cur]
        val a = graph.vertices[e.from]
        val b = graph.vertices[e.to]
        val inAngle = atan2((b.y - a.y), (b.x - a.x))
        var best = candidates[0]
        var bestDiff = Float.MAX_VALUE
        for (cand in candidates) {
            val ce = graph.halfEdges[cand]
            val c = graph.vertices[ce.from]
            val d = graph.vertices[ce.to]
            val outAngle = atan2((d.y - c.y), (d.x - c.x))
            // Prefer the smallest counter-clockwise turn (keeps the union on the left).
            var turn = outAngle - inAngle
            while (turn <= 0f) turn += (Math.PI * 2).toFloat()
            while (turn > Math.PI * 2f) turn -= (Math.PI * 2).toFloat()
            if (turn < bestDiff) {
                bestDiff = turn
                best = cand
            }
        }
        return best
    }

    private class PlanarGraph(
        val vertices: List<Vertex>,
        val halfEdges: List<HalfEdge>,
        val twin: IntArray,
        val next: IntArray,
    )

    private fun buildPlanarGraph(segments: List<Pair<Vec2, Vec2>>, extent: Float): PlanarGraph {
        val eps = (extent * 1e-5f).coerceAtLeast(1e-4f)
        val splits = Array(segments.size) { mutableListOf(0f, 1f) }
        for (i in segments.indices) {
            val (a, b) = segments[i]
            val minXi = min(a.x, b.x) - eps
            val maxXi = max(a.x, b.x) + eps
            val minYi = min(a.y, b.y) - eps
            val maxYi = max(a.y, b.y) + eps
            for (j in i + 1 until segments.size) {
                val (c, d) = segments[j]
                if (max(c.x, d.x) < minXi || min(c.x, d.x) > maxXi ||
                    max(c.y, d.y) < minYi || min(c.y, d.y) > maxYi
                ) continue
                val hit = Polygons.segmentIntersection(a, b, c, d) ?: continue
                if (hit.t > 1e-5f && hit.t < 1f - 1e-5f) splits[i].add(hit.t)
                if (hit.u > 1e-5f && hit.u < 1f - 1e-5f) splits[j].add(hit.u)
            }
        }

        val vertexByKey = HashMap<Long, Int>()
        val vertices = ArrayList<Vertex>()
        fun vertexAt(x: Float, y: Float): Int {
            // Quantise coordinates to merge shared endpoints and crossings.
            val qx = (x / eps).roundToLong()
            val qy = (y / eps).roundToLong()
            val key = qx * 1_000_003L + qy
            return vertexByKey.getOrPut(key) {
                val id = vertices.size
                vertices.add(Vertex(x, y))
                id
            }
        }

        val edgeSet = HashSet<Long>()
        val edges = ArrayList<Pair<Int, Int>>()
        for (i in segments.indices) {
            val (a, b) = segments[i]
            val ts = splits[i].sorted()
            var prevT = -1f
            var prevV = -1
            for (t in ts) {
                if (prevT >= 0f && t - prevT < 1e-5f) continue
                val x = a.x + (b.x - a.x) * t
                val y = a.y + (b.y - a.y) * t
                val vid = vertexAt(x, y)
                if (prevV >= 0 && prevV != vid) {
                    val u = min(prevV, vid)
                    val v = max(prevV, vid)
                    val key = u.toLong() * 1_000_003L + v
                    if (edgeSet.add(key)) edges.add(u to v)
                }
                prevT = t
                prevV = vid
            }
        }
        if (edges.isEmpty()) {
            return PlanarGraph(emptyList(), emptyList(), IntArray(0), IntArray(0))
        }

        // Iteratively prune dangling branches (degree-1 vertices) so open ends
        // do not leave spikes on a face ring.
        val adjacency = HashMap<Int, MutableSet<Int>>()
        for ((u, v) in edges) {
            adjacency.getOrPut(u) { HashSet() }.add(v)
            adjacency.getOrPut(v) { HashSet() }.add(u)
        }
        val queue = ArrayDeque<Int>()
        for ((vid, nbrs) in adjacency) if (nbrs.size <= 1) queue.add(vid)
        while (queue.isNotEmpty()) {
            val v = queue.removeFirst()
            val nbrs = adjacency[v] ?: continue
            if (nbrs.size > 1) continue
            for (n in nbrs.toList()) {
                val nn = adjacency[n] ?: continue
                nn.remove(v)
                if (nn.size <= 1) queue.add(n)
            }
            adjacency.remove(v)
        }
        val liveEdges = ArrayList<Pair<Int, Int>>()
        for ((u, v) in edges) {
            if (adjacency[u]?.contains(v) == true && adjacency[v]?.contains(u) == true) {
                liveEdges.add(u to v)
            }
        }
        if (liveEdges.isEmpty()) {
            return PlanarGraph(emptyList(), emptyList(), IntArray(0), IntArray(0))
        }

        // Compact vertex ids.
        val remap = HashMap<Int, Int>()
        val liveVertices = ArrayList<Vertex>()
        for ((u, v) in liveEdges) {
            for (old in listOf(u, v)) {
                if (old !in remap) {
                    remap[old] = liveVertices.size
                    liveVertices.add(vertices[old])
                }
            }
        }
        val halfEdges = ArrayList<HalfEdge>()
        val directedId = HashMap<Long, Int>()
        fun dirKey(u: Int, v: Int): Long = u.toLong() * 1_000_003L + v
        for ((ou, ov) in liveEdges) {
            val u = remap[ou]!!
            val v = remap[ov]!!
            val a = halfEdges.size
            halfEdges.add(HalfEdge(u, v))
            directedId[dirKey(u, v)] = a
            val b = halfEdges.size
            halfEdges.add(HalfEdge(v, u))
            directedId[dirKey(v, u)] = b
        }
        val twin = IntArray(halfEdges.size)
        for (id in halfEdges.indices) {
            val e = halfEdges[id]
            twin[id] = directedId[dirKey(e.to, e.from)] ?: id
        }

        val neighbors = HashMap<Int, ArrayList<Int>>()
        for (e in halfEdges) neighbors.getOrPut(e.from) { ArrayList() }.add(e.to)
        for ((vid, list) in neighbors) {
            val vx = liveVertices[vid]
            list.sortBy { nb ->
                val n = liveVertices[nb]
                atan2(n.y - vx.y, n.x - vx.x)
            }
        }
        val indexInNeighbors = HashMap<Long, Int>()
        for ((vid, list) in neighbors) {
            for (i in list.indices) indexInNeighbors[dirKey(vid, list[i])] = i
        }
        val next = IntArray(halfEdges.size) { -1 }
        for (id in halfEdges.indices) {
            val e = halfEdges[id]
            val list = neighbors[e.to] ?: continue
            val idx = indexInNeighbors[dirKey(e.to, e.from)] ?: continue
            val nextNeighbor = list[(idx - 1 + list.size) % list.size]
            next[id] = directedId[dirKey(e.to, nextNeighbor)] ?: -1
        }
        return PlanarGraph(liveVertices, halfEdges, twin, next)
    }

    private fun interiorProbe(ring: List<Vec2>, extent: Float): Vec2? {
        if (ring.size < 3) return null
        val ccw = Polygons.signedArea(ring) >= 0f
        val base = (extent * 1e-4f).coerceAtLeast(1e-4f)
        for (scale in floatArrayOf(1f, 2f, 5f, 0.5f, 10f, 0.1f)) {
            for (i in ring.indices) {
                val a = ring[i]
                val b = ring[(i + 1) % ring.size]
                val dx = b.x - a.x
                val dy = b.y - a.y
                val len = hypot(dx, dy)
                if (len < 1e-5f) continue
                val nx = if (ccw) -dy / len else dy / len
                val ny = if (ccw) dx / len else -dx / len
                val p = Vec2(
                    (a.x + b.x) * 0.5f + nx * base * scale,
                    (a.y + b.y) * 0.5f + ny * base * scale,
                )
                if (Polygons.contains(ring, p)) return p
            }
        }
        val c = Polygons.centroid(ring)
        return if (Polygons.contains(ring, c)) c else null
    }
}
