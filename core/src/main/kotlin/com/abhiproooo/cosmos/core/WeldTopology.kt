package com.abhiproooo.cosmos.core

import kotlin.math.abs

/**
 * Automatic vertex welding for curve strokes on one drawing (one layer's
 * displayed drawing).
 *
 * A weld is a shared point: two or more curve anchors sit at the exact same
 * position and carry the same non-null [CurvePoint.weldId]. The curves stay
 * separate editable curve strokes; only the welded anchors move together.
 *
 * [resolve] runs on commit (new curve, curve edit saved, shape committed) and
 * after a whole-stroke tweak drag. It performs, in order:
 *
 * 1. Self-closure: an open curve with at least three anchors whose free ends
 *    are within tolerance closes by folding its last anchor into its first.
 * 2. Endpoint snap: a free end of an open curve within tolerance of an anchor
 *    on another curve snaps onto it and joins its weld group.
 * 3. Crossings: intersections between segments of two curves are solved. Both
 *    segments are split at the intersection without changing their shape
 *    (De Casteljau for Bezier, linear interpolation for Poly) and the two new
 *    anchors join one weld group. An intersection at an existing anchor reuses
 *    that anchor instead of adding a duplicate.
 * 4. Existing weld groups are preserved, grouped anchors are placed at their
 *    common position, and anchors no longer linked lose their `weldId`.
 *
 * Only Bezier and Poly curve strokes are edited. NURBS curves, fills, and
 * strokes whose material is locked are left untouched; plain polylines are
 * never rewritten. Anchors are never merged just because they are near each
 * other: only explicit ends and actual crossings create weld points.
 * [mergeByDistance] is the separate manual operation.
 */
object WeldTopology {

    data class Result(
        val strokes: List<Stroke>,
        val changed: Boolean,
        /** Number of shared weld groups present after the operation. */
        val welds: Int = 0,
        /** Number of new anchors inserted by crossing splits. */
        val splits: Int = 0,
    )

    private const val PARAM_EPS = 1e-3f
    private const val FLAT_STEPS = 20
    private const val NEWTON_EPS = 1e-4f

    private sealed interface Ref
    private data class Anchor(val strokeIndex: Int, val pointIndex: Int) : Ref
    private class SplitNode(
        val strokeIndex: Int,
        val segmentIndex: Int,
        val t: Float,
        val point: Vec2,
    )
    private data class SplitRef(val node: SplitNode) : Ref

    private data class Cubic(val p0: Vec2, val p1: Vec2, val p2: Vec2, val p3: Vec2)

    // ---------------------------------------------------------------- resolve

    /**
     * Re-resolves automatic welds on [strokes] with [tolerance] in world
     * units. Locked strokes are ignored as both sources and targets.
     */
    fun resolve(
        strokes: List<Stroke>,
        tolerance: Float,
        locked: (Stroke) -> Boolean = { false },
    ): Result {
        if (tolerance <= 0f) return Result(strokes, false)
        val tol2 = tolerance * tolerance
        val curves = arrayOfNulls<CurveData>(strokes.size)
        val eligible = BooleanArray(strokes.size)
        for (i in strokes.indices) {
            if (isEligible(strokes[i], locked)) {
                eligible[i] = true
                curves[i] = CurveEvaluator.resolved(strokes[i].curve!!)
            }
        }
        if (eligible.none { it }) return Result(strokes, false)

        val modified = BooleanArray(strokes.size)
        val geometry = BooleanArray(strokes.size)
        val connections = ArrayList<Pair<Ref, Ref>>()

        // 1. Close a curve whose own free ends have come together.
        for (i in strokes.indices) {
            if (!eligible[i]) continue
            val c = curves[i]!!
            if (c.cyclic || c.points.size < 3) continue
            val first = c.points.first()
            val last = c.points.last()
            if (dist2(first.position, last.position) > tol2) continue
            val pts = c.points.toMutableList()
            if (c.kind == CurveKind.BEZIER) {
                pts[pts.size - 2] = materialize(pts[pts.size - 2])
                // Keep the incoming tangent: the removed last anchor's left
                // handle moves to the first anchor's position with it.
                val dx = first.position.x - last.position.x
                val dy = first.position.y - last.position.y
                pts[0] = materialize(
                    first.copy(left = Vec2(last.left.x + dx, last.left.y + dy)),
                )
            } else {
                pts[0] = first.copy(left = first.position, right = first.position)
            }
            pts.removeAt(pts.size - 1)
            curves[i] = c.copy(points = pts, cyclic = true)
            modified[i] = true
            geometry[i] = true
        }

        // 2. Snap free ends onto anchors of other curves.
        for (i in strokes.indices) {
            if (!eligible[i]) continue
            var c = curves[i]!!
            if (c.cyclic) continue
            val n = c.points.size
            if (n < 2) continue
            for (ep in intArrayOf(0, n - 1)) {
                c = curves[i]!!
                val epPos = c.points[ep].position
                var bestJ = -1
                var bestK = -1
                var bestD = tol2
                for (j in strokes.indices) {
                    if (j == i || !eligible[j]) continue
                    val other = curves[j] ?: continue
                    for (k in other.points.indices) {
                        val d = dist2(epPos, other.points[k].position)
                        if (d <= bestD) {
                            bestD = d
                            bestJ = j
                            bestK = k
                        }
                    }
                }
                if (bestJ < 0) continue
                val target = curves[bestJ]!!.points[bestK].position
                val snapped = snapAnchor(c.points[ep], target, c.kind)
                if (snapped != c.points[ep]) {
                    val pts = c.points.toMutableList()
                    pts[ep] = snapped
                    curves[i] = c.copy(points = pts)
                    c = curves[i]!!
                    modified[i] = true
                    geometry[i] = true
                }
                connections.add(Anchor(i, ep) to Anchor(bestJ, bestK))
            }
        }

        // 3. Solve crossings between every pair of curves.
        val splits = HashMap<Int, HashMap<Int, MutableList<SplitNode>>>()
        var splitCount = 0
        val ids = strokes.indices.filter { eligible[it] }
        for (ai in ids.indices) {
            for (bi in ai + 1 until ids.size) {
                val ia = ids[ai]
                val ib = ids[bi]
                val ca = curves[ia] ?: continue
                val cb = curves[ib] ?: continue
                val segsA = segments(ca)
                val segsB = segments(cb)
                if (segsA.isEmpty() || segsB.isEmpty()) continue
                val flatA = segsA.map { flatten(it) }
                val flatB = segsB.map { flatten(it) }
                for (sa in segsA.indices) {
                    for (sb in segsB.indices) {
                        val segA = segsA[sa]
                        val segB = segsB[sb]
                        if (!boxesOverlap(segA, segB)) continue
                        val fa = flatA[sa]
                        val fb = flatB[sb]
                        val solutions = ArrayList<Pair<Float, Float>>()
                        for (u in 0 until fa.size - 1) {
                            for (v in 0 until fb.size - 1) {
                                val hit = lineHit(fa[u], fa[u + 1], fb[v], fb[v + 1]) ?: continue
                                val t0 = (u + hit.first) / (fa.size - 1).toFloat()
                                val u0 = (v + hit.second) / (fb.size - 1).toFloat()
                                val refined = refine(segA, segB, t0, u0) ?: continue
                                val t = refined.first
                                val uu = refined.second
                                val pa = evalCubic(segA, t)
                                val pb = evalCubic(segB, uu)
                                val mid = Vec2((pa.x + pb.x) * 0.5f, (pa.y + pb.y) * 0.5f)
                                if (solutions.any { abs(it.first - t) < 2e-3f && abs(it.second - uu) < 2e-3f }) continue
                                solutions.add(t to uu)
                                val refA = sideRef(ia, sa, t, mid, ca, splits) { splitCount++ }
                                val refB = sideRef(ib, sb, uu, mid, cb, splits) { splitCount++ }
                                if (refA != refB) connections.add(refA to refB)
                            }
                        }
                    }
                }
            }
        }

        // 4. Apply all splits, one curve at a time. Anchor references recorded
        // before splitting are translated through anchorMaps because inserting
        // a split point shifts the indices of all later anchors.
        val nodeToAnchor = HashMap<SplitNode, Int>()
        val anchorMaps = arrayOfNulls<IntArray>(strokes.size)
        for (i in ids) {
            val c = curves[i]!!
            val bySegment = splits[i]
            if (bySegment.isNullOrEmpty()) continue
            val applied = applySplits(c, bySegment)
            curves[i] = applied.curve
            nodeToAnchor.putAll(applied.nodeToAnchor)
            anchorMaps[i] = applied.anchorMap
            modified[i] = true
            geometry[i] = true
        }

        // 5. Union existing weld groups and new explicit connections.
        val offsets = IntArray(strokes.size) { -1 }
        var total = 0
        for (i in ids) {
            offsets[i] = total
            total += curves[i]!!.points.size
        }
        if (total == 0) return Result(strokes, false)
        val dsu = DSU(total)
        val oldGroups = HashMap<Long, Int>()
        var maxOld = 0L
        for (i in ids) {
            val pts = curves[i]!!.points
            for (k in pts.indices) {
                val id = pts[k].weldId ?: continue
                if (id > maxOld) maxOld = id
                val gid = offsets[i] + k
                val first = oldGroups.putIfAbsent(id, gid)
                if (first != null) dsu.union(first, gid)
            }
        }
        for ((ra, rb) in connections) {
            val a = globalId(ra, offsets, nodeToAnchor, anchorMaps, curves) ?: continue
            val b = globalId(rb, offsets, nodeToAnchor, anchorMaps, curves) ?: continue
            if (a != b) dsu.union(a, b)
        }

        val members = HashMap<Int, MutableList<Pair<Int, Int>>>()
        for (i in ids) {
            val pts = curves[i]!!.points
            for (k in pts.indices) {
                members.getOrPut(dsu.find(offsets[i] + k)) { ArrayList() }.add(i to k)
            }
        }
        val working = Array<MutableList<CurvePoint>?>(strokes.size) { null }
        for (i in ids) working[i] = curves[i]!!.points.toMutableList()

        var nextId = maxOld + 1
        if (nextId < 1L) nextId = 1L
        var weldGroups = 0
        for (group in members.values) {
            val oldIds = group.mapNotNull { (i, k) -> working[i]!![k].weldId }.distinct()
            val desiredId: Long? = if (group.size < 2) {
                null
            } else {
                weldGroups++
                when {
                    oldIds.size == 1 -> oldIds[0]
                    oldIds.size > 1 -> oldIds.min()
                    else -> nextId++
                }
            }
            var avg = Vec2.ZERO
            if (group.size >= 2) {
                var sx = 0f
                var sy = 0f
                for ((i, k) in group) {
                    val p = working[i]!![k].position
                    sx += p.x
                    sy += p.y
                }
                avg = Vec2(sx / group.size, sy / group.size)
            }
            for ((i, k) in group) {
                val c = curves[i]!!
                val p = working[i]!![k]
                var next = p
                if (group.size >= 2) {
                    val dx = avg.x - p.position.x
                    val dy = avg.y - p.position.y
                    if (abs(dx) > 1e-6f || abs(dy) > 1e-6f) {
                        next = shiftPoint(p, dx, dy, c.kind)
                        modified[i] = true
                        geometry[i] = true
                    }
                }
                if (next.weldId != desiredId) {
                    next = next.copy(weldId = desiredId)
                    modified[i] = true
                }
                working[i]!![k] = next
            }
        }

        // 6. Rebuild changed strokes; untouched strokes stay identical.
        val out = strokes.toMutableList()
        for (i in ids) {
            if (!modified[i]) continue
            val c = CurveEvaluator.resolved(curves[i]!!.copy(points = working[i]!!.toList()))
            curves[i] = c
            out[i] = rebuildStroke(strokes[i], c, geometry[i])
        }
        val changed = out.indices.any { out[it] != strokes[it] }
        return Result(out, changed, weldGroups, splitCount)
    }

    // -------------------------------------------------------- merge by distance

    /**
     * Manual Merge by Distance: clusters anchors of different curve strokes
     * that lie within [tolerance] of each other and turns each cluster into one
     * shared weld point (at the cluster's average position). Anchors of the
     * same stroke are never merged with each other. Curves keep their shape
     * away from the merged anchors and remain separate editable strokes.
     */
    fun mergeByDistance(
        strokes: List<Stroke>,
        tolerance: Float,
        locked: (Stroke) -> Boolean = { false },
    ): Result {
        if (tolerance <= 0f) return Result(strokes, false)
        val tol2 = tolerance * tolerance
        val curves = arrayOfNulls<CurveData>(strokes.size)
        val eligible = BooleanArray(strokes.size)
        for (i in strokes.indices) {
            if (isEligible(strokes[i], locked)) {
                eligible[i] = true
                curves[i] = CurveEvaluator.resolved(strokes[i].curve!!)
            }
        }
        val ids = strokes.indices.filter { eligible[it] }
        if (ids.isEmpty()) return Result(strokes, false)

        val offsets = IntArray(strokes.size) { -1 }
        val owners = ArrayList<Pair<Int, Int>>()
        var total = 0
        for (i in ids) {
            offsets[i] = total
            for (k in curves[i]!!.points.indices) {
                owners.add(i to k)
                total++
            }
        }
        if (total < 2) return Result(strokes, false)
        val dsu = DSU(total)

        // Preserve existing weld groups.
        val oldGroups = HashMap<Long, Int>()
        var maxOld = 0L
        for (i in ids) {
            val pts = curves[i]!!.points
            for (k in pts.indices) {
                val id = pts[k].weldId ?: continue
                if (id > maxOld) maxOld = id
                val gid = offsets[i] + k
                val first = oldGroups.putIfAbsent(id, gid)
                if (first != null) dsu.union(first, gid)
            }
        }
        // Cluster nearby anchors that belong to different strokes.
        for (a in 0 until total) {
            val (ia, ka) = owners[a]
            val pa = curves[ia]!!.points[ka].position
            for (b in a + 1 until total) {
                val (ib, kb) = owners[b]
                if (ia == ib) continue
                val pb = curves[ib]!!.points[kb].position
                if (dist2(pa, pb) <= tol2) dsu.union(a, b)
            }
        }

        val members = HashMap<Int, MutableList<Int>>()
        for (g in 0 until total) members.getOrPut(dsu.find(g)) { ArrayList() }.add(g)
        val working = Array<MutableList<CurvePoint>?>(strokes.size) { null }
        for (i in ids) working[i] = curves[i]!!.points.toMutableList()
        val modified = BooleanArray(strokes.size)
        val geometry = BooleanArray(strokes.size)
        var nextId = maxOld + 1
        if (nextId < 1L) nextId = 1L
        var weldGroups = 0

        for (group in members.values) {
            val oldIds = group.mapNotNull { gid ->
                val (i, k) = owners[gid]
                working[i]!![k].weldId
            }.distinct()
            val desiredId: Long? = if (group.size < 2) {
                null
            } else {
                weldGroups++
                when {
                    oldIds.size == 1 -> oldIds[0]
                    oldIds.size > 1 -> oldIds.min()
                    else -> nextId++
                }
            }
            var avg = Vec2.ZERO
            if (group.size >= 2) {
                var sx = 0f
                var sy = 0f
                for (gid in group) {
                    val (i, k) = owners[gid]
                    val p = working[i]!![k].position
                    sx += p.x
                    sy += p.y
                }
                avg = Vec2(sx / group.size, sy / group.size)
            }
            for (gid in group) {
                val (i, k) = owners[gid]
                val c = curves[i]!!
                val p = working[i]!![k]
                var next = p
                if (group.size >= 2) {
                    val dx = avg.x - p.position.x
                    val dy = avg.y - p.position.y
                    if (abs(dx) > 1e-6f || abs(dy) > 1e-6f) {
                        next = shiftPoint(p, dx, dy, c.kind)
                        modified[i] = true
                        geometry[i] = true
                    }
                }
                if (next.weldId != desiredId) {
                    next = next.copy(weldId = desiredId)
                    modified[i] = true
                }
                working[i]!![k] = next
            }
        }

        val out = strokes.toMutableList()
        for (i in ids) {
            if (!modified[i]) continue
            val c = CurveEvaluator.resolved(curves[i]!!.copy(points = working[i]!!.toList()))
            out[i] = rebuildStroke(strokes[i], c, geometry[i])
        }
        val changed = out.indices.any { out[it] != strokes[it] }
        return Result(out, changed, weldGroups, 0)
    }

    // ------------------------------------------------------------- move a weld

    /**
     * Moves every anchor welded to [weldId] (on every eligible curve except
     * [skipStrokeId]) to [position], shifting their handles rigidly and
     * re-sampling the changed strokes. Used when an edited curve's weld point
     * is committed, so all curves attached to it follow.
     */
    fun placeWeld(
        strokes: List<Stroke>,
        weldId: Long,
        position: Vec2,
        skipStrokeId: Long? = null,
        locked: (Stroke) -> Boolean = { false },
    ): List<Stroke> {
        var any = false
        for (stroke in strokes) {
            if (stroke.id == skipStrokeId) continue
            val curve = stroke.curve ?: continue
            if (!isEligible(stroke, locked)) continue
            if (curve.points.any { it.weldId == weldId }) {
                any = true
                break
            }
        }
        if (!any) return strokes
        return strokes.map { stroke ->
            if (stroke.id == skipStrokeId || !isEligible(stroke, locked)) return@map stroke
            val curve = stroke.curve!!
            if (curve.points.none { it.weldId == weldId }) return@map stroke
            val pts = curve.points.map { p ->
                if (p.weldId != weldId) p else {
                    val dx = position.x - p.position.x
                    val dy = position.y - p.position.y
                    if (abs(dx) <= 1e-6f && abs(dy) <= 1e-6f) p
                    else shiftPoint(p, dx, dy, curve.kind)
                }
            }
            val c = CurveEvaluator.resolved(curve.copy(points = pts))
            rebuildStroke(stroke, c, geometryChanged = true)
        }
    }

    // --------------------------------------------------------------- geometry

    private fun isEligible(stroke: Stroke, locked: (Stroke) -> Boolean): Boolean {
        val c = stroke.curve ?: return false
        if (stroke.fillOnly) return false
        if (c.kind == CurveKind.NURBS) return false
        if (c.points.size < 2) return false
        return !locked(stroke)
    }

    private fun dist2(a: Vec2, b: Vec2): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return dx * dx + dy * dy
    }

    private fun isDerived(type: HandleType): Boolean =
        type == HandleType.AUTO || type == HandleType.AUTO_CLAMPED || type == HandleType.VECTOR

    /** Stored handles must not be recomputed after a shape-preserving split. */
    private fun materialize(p: CurvePoint): CurvePoint =
        if (isDerived(p.handleType)) p.copy(handleType = HandleType.ALIGNED) else p

    private fun snapAnchor(p: CurvePoint, target: Vec2, kind: CurveKind): CurvePoint {
        val dx = target.x - p.position.x
        val dy = target.y - p.position.y
        return if (kind == CurveKind.BEZIER) {
            p.copy(
                position = target,
                left = Vec2(p.left.x + dx, p.left.y + dy),
                right = Vec2(p.right.x + dx, p.right.y + dy),
            )
        } else {
            p.copy(position = target, left = target, right = target)
        }
    }

    private fun shiftPoint(p: CurvePoint, dx: Float, dy: Float, kind: CurveKind): CurvePoint =
        if (kind == CurveKind.BEZIER) {
            p.copy(
                position = Vec2(p.position.x + dx, p.position.y + dy),
                left = Vec2(p.left.x + dx, p.left.y + dy),
                right = Vec2(p.right.x + dx, p.right.y + dy),
            )
        } else {
            val pos = Vec2(p.position.x + dx, p.position.y + dy)
            p.copy(position = pos, left = pos, right = pos)
        }

    private fun baseWidth(stroke: Stroke): Float {
        val w = stroke.settings.width / CurveStroke.MAX_RADIUS
        return if (w > 1e-4f) w else 1f
    }

    private fun rebuildStroke(stroke: Stroke, curve: CurveData, geometryChanged: Boolean): Stroke {
        if (!geometryChanged) {
            return stroke.copy(curve = curve, closed = curve.isClosed)
        }
        val base = stroke.settings.copy(width = baseWidth(stroke))
        val built = CurveStroke.of(CurveEvaluator.samples(curve), base)
        return stroke.copy(
            points = built.points,
            settings = built.settings,
            closed = curve.isClosed,
            curve = curve,
        )
    }

    private fun lerpF(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    // ------------------------------------------------------------ intersections

    private fun segments(curve: CurveData): List<Cubic> {
        val pts = curve.points
        val n = pts.size
        if (n < 2) return emptyList()
        val count = if (curve.cyclic) n else n - 1
        val out = ArrayList<Cubic>(count)
        for (i in 0 until count) {
            val a = pts[i]
            val b = pts[(i + 1) % n]
            if (curve.kind == CurveKind.BEZIER) {
                out.add(Cubic(a.position, a.right, b.left, b.position))
            } else {
                val p1 = Vec2(
                    a.position.x + (b.position.x - a.position.x) / 3f,
                    a.position.y + (b.position.y - a.position.y) / 3f,
                )
                val p2 = Vec2(
                    a.position.x + (b.position.x - a.position.x) * (2f / 3f),
                    a.position.y + (b.position.y - a.position.y) * (2f / 3f),
                )
                out.add(Cubic(a.position, p1, p2, b.position))
            }
        }
        return out
    }

    private fun flatten(c: Cubic): List<Vec2> =
        (0..FLAT_STEPS).map { evalCubic(c, it.toFloat() / FLAT_STEPS) }

    private fun evalCubic(c: Cubic, t: Float): Vec2 =
        CurveEvaluator.bezier(c.p0, c.p1, c.p2, c.p3, t)

    private fun derivCubic(c: Cubic, t: Float): Vec2 {
        val u = 1f - t
        val ax = (c.p1.x - c.p0.x) * u * u +
            2f * (c.p2.x - c.p1.x) * u * t +
            (c.p3.x - c.p2.x) * t * t
        val ay = (c.p1.y - c.p0.y) * u * u +
            2f * (c.p2.y - c.p1.y) * u * t +
            (c.p3.y - c.p2.y) * t * t
        return Vec2(3f * ax, 3f * ay)
    }

    private fun boxesOverlap(a: Cubic, b: Cubic): Boolean {
        val pad = 1e-3f
        val ax = listOf(a.p0.x, a.p1.x, a.p2.x, a.p3.x)
        val ay = listOf(a.p0.y, a.p1.y, a.p2.y, a.p3.y)
        val bx = listOf(b.p0.x, b.p1.x, b.p2.x, b.p3.x)
        val by = listOf(b.p0.y, b.p1.y, b.p2.y, b.p3.y)
        if (ax.max() + pad < bx.min() || bx.max() + pad < ax.min()) return false
        if (ay.max() + pad < by.min() || by.max() + pad < ay.min()) return false
        return true
    }

    /** Intersection of two straight segments as their normalized parameters. */
    private fun lineHit(a: Vec2, b: Vec2, c: Vec2, d: Vec2): Pair<Float, Float>? {
        val rx = b.x - a.x
        val ry = b.y - a.y
        val sx = d.x - c.x
        val sy = d.y - c.y
        val denom = rx * sy - ry * sx
        if (abs(denom) < 1e-9f) return null
        val qpx = c.x - a.x
        val qpy = c.y - a.y
        val t = (qpx * sy - qpy * sx) / denom
        val u = (qpx * ry - qpy * rx) / denom
        if (t < -1e-5f || t > 1f + 1e-5f || u < -1e-5f || u > 1f + 1e-5f) return null
        return t.coerceIn(0f, 1f) to u.coerceIn(0f, 1f)
    }

    /**
     * Newton refinement of a sampled crossing on two cubic segments. The
     * flattened-polyline candidate puts it in the right basin; the Jacobian
     * then converges to the true intersection of the two curves.
     */
    private fun refine(a: Cubic, b: Cubic, t0: Float, u0: Float): Pair<Float, Float>? {
        var t = t0.coerceIn(0f, 1f)
        var u = u0.coerceIn(0f, 1f)
        var iter = 0
        while (iter < 24) {
            iter++
            val pa = evalCubic(a, t)
            val pb = evalCubic(b, u)
            val rx = pa.x - pb.x
            val ry = pa.y - pb.y
            if (rx * rx + ry * ry < 1e-10f) return t to u
            val da = derivCubic(a, t)
            val db = derivCubic(b, u)
            val det = -da.x * db.y + db.x * da.y
            if (abs(det) < 1e-7f) break
            var dt = (rx * db.y - db.x * ry) / det
            var du = (-da.x * ry + rx * da.y) / det
            dt = dt.coerceIn(-0.25f, 0.25f)
            du = du.coerceIn(-0.25f, 0.25f)
            t = (t + dt).coerceIn(0f, 1f)
            u = (u + du).coerceIn(0f, 1f)
            if (abs(dt) < 1e-7f && abs(du) < 1e-7f) break
        }
        val pa = evalCubic(a, t)
        val pb = evalCubic(b, u)
        val dx = pa.x - pb.x
        val dy = pa.y - pb.y
        return if (dx * dx + dy * dy <= NEWTON_EPS) t to u else null
    }

    private fun sideRef(
        strokeIndex: Int,
        segmentIndex: Int,
        t: Float,
        point: Vec2,
        curve: CurveData,
        splits: HashMap<Int, HashMap<Int, MutableList<SplitNode>>>,
        onNew: () -> Unit,
    ): Ref {
        val n = curve.points.size
        if (t <= PARAM_EPS) return Anchor(strokeIndex, segmentIndex)
        if (t >= 1f - PARAM_EPS) return Anchor(strokeIndex, (segmentIndex + 1) % n)
        val bySegment = splits.getOrPut(strokeIndex) { HashMap() }
        val list = bySegment.getOrPut(segmentIndex) { ArrayList() }
        val existing = list.firstOrNull {
            abs(it.t - t) <= 2e-3f || dist2(it.point, point) <= 1e-4f
        }
        if (existing != null) return SplitRef(existing)
        val node = SplitNode(strokeIndex, segmentIndex, t, point)
        list.add(node)
        onNew()
        return SplitRef(node)
    }

    private fun globalId(
        ref: Ref,
        offsets: IntArray,
        nodeToAnchor: HashMap<SplitNode, Int>,
        anchorMaps: Array<IntArray?>,
        curves: Array<CurveData?>,
    ): Int? = when (ref) {
        is Anchor -> {
            val off = offsets[ref.strokeIndex]
            val n = curves[ref.strokeIndex]?.points?.size ?: 0
            val mapped = anchorMaps[ref.strokeIndex]?.getOrNull(ref.pointIndex) ?: ref.pointIndex
            if (off < 0 || mapped !in 0 until n) null else off + mapped
        }
        is SplitRef -> {
            val idx = nodeToAnchor[ref.node] ?: return null
            val off = offsets[ref.node.strokeIndex]
            if (off < 0) null else off + idx
        }
    }

    /**
     * Splits all requested segments of one curve at once. Each split uses
     * De Casteljau for Bezier segments (exact piecewise representation, with
     * derived neighbour handles materialized so the evaluator cannot alter the
     * shape) and linear interpolation for Poly segments.
     */
    private class Applied(
        val curve: CurveData,
        val nodeToAnchor: Map<SplitNode, Int>,
        /** Old anchor index to its index after the splits were inserted. */
        val anchorMap: IntArray,
    )

    private fun applySplits(
        curve: CurveData,
        bySegment: Map<Int, List<SplitNode>>,
    ): Applied {
        val n = curve.points.size
        val base = curve.points.toMutableList()
        val segCount = if (curve.cyclic) n else n - 1
        val insertions = Array(n) { ArrayList<CurvePoint>() }
        val insertionNodes = Array(n) { ArrayList<SplitNode>() }

        for (seg in 0 until segCount) {
            val nodes = bySegment[seg]?.sortedBy { it.t } ?: continue
            if (nodes.isEmpty()) continue
            val ai = seg
            val bi = (seg + 1) % n
            val a = base[ai]
            val b = base[bi]
            if (curve.kind == CurveKind.BEZIER) {
                val aOrig = a
                val bOrig = b
                var c0 = aOrig.position
                var c1 = aOrig.right
                var c2 = bOrig.left
                val c3 = bOrig.position
                var prevT = 0f
                var firstRight = c1
                var lastQ: CurvePoint? = null
                var lastQIndex = -1
                for ((idx, node) in nodes.withIndex()) {
                    val t = node.t.coerceIn(PARAM_EPS, 1f - PARAM_EPS)
                    val local = if (prevT >= 1f - 1e-6f) {
                        1f
                    } else {
                        ((t - prevT) / (1f - prevT)).coerceIn(0f, 1f)
                    }
                    val leftPoint = CurvePoint(c0, right = c1)
                    val rightPoint = CurvePoint(c3, left = c2)
                    val split = CurveEvaluator.splitBezier(leftPoint, rightPoint, local)
                    if (idx == 0) firstRight = split.previousRight
                    if (lastQ != null) {
                        lastQ = lastQ.copy(right = split.previousRight)
                        insertions[ai][lastQIndex] = lastQ
                    }
                    val q = CurvePoint(
                        position = split.position,
                        left = split.left,
                        right = split.right,
                        handleType = HandleType.ALIGNED,
                        weight = lerpF(aOrig.weight, bOrig.weight, t),
                        radius = lerpF(aOrig.radius, bOrig.radius, t),
                        tilt = lerpF(aOrig.tilt, bOrig.tilt, t),
                        weldId = null,
                    )
                    insertions[ai].add(q)
                    insertionNodes[ai].add(node)
                    lastQ = q
                    lastQIndex = insertions[ai].lastIndex
                    c0 = split.position
                    c1 = split.right
                    c2 = split.nextLeft
                    prevT = t
                }
                var newA = aOrig.copy(right = firstRight)
                if (isDerived(aOrig.handleType)) newA = newA.copy(handleType = HandleType.ALIGNED)
                var newB = bOrig.copy(left = c2)
                if (isDerived(bOrig.handleType)) newB = newB.copy(handleType = HandleType.ALIGNED)
                base[ai] = newA
                base[bi] = newB
            } else {
                for (node in nodes) {
                    val t = node.t.coerceIn(PARAM_EPS, 1f - PARAM_EPS)
                    val pos = Vec2(
                        a.position.x + (b.position.x - a.position.x) * t,
                        a.position.y + (b.position.y - a.position.y) * t,
                    )
                    val q = CurvePoint(
                        position = pos,
                        left = pos,
                        right = pos,
                        handleType = HandleType.VECTOR,
                        weight = lerpF(a.weight, b.weight, t),
                        radius = lerpF(a.radius, b.radius, t),
                        tilt = lerpF(a.tilt, b.tilt, t),
                        weldId = null,
                    )
                    insertions[ai].add(q)
                    insertionNodes[ai].add(node)
                }
            }
        }

        val newPoints = ArrayList<CurvePoint>(n + 4)
        val nodeIndex = HashMap<SplitNode, Int>()
        val anchorMap = IntArray(n)
        for (i in 0 until n) {
            anchorMap[i] = newPoints.size
            newPoints.add(base[i])
            val ins = insertions[i]
            for (j in ins.indices) {
                nodeIndex[insertionNodes[i][j]] = newPoints.size
                newPoints.add(ins[j])
            }
        }
        return Applied(curve.copy(points = newPoints), nodeIndex, anchorMap)
    }

    /** Disjoint-set union with path compression. */
    private class DSU(size: Int) {
        private val parent = IntArray(size) { it }
        private val rank = ByteArray(size)

        fun find(x: Int): Int {
            var root = x
            while (parent[root] != root) root = parent[root]
            var cur = x
            while (parent[cur] != cur) {
                val next = parent[cur]
                parent[cur] = root
                cur = next
            }
            return root
        }

        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra == rb) return
            if (rank[ra] < rank[rb]) {
                parent[ra] = rb
            } else {
                parent[rb] = ra
                if (rank[ra] == rank[rb]) rank[ra] = (rank[ra] + 1).toByte()
            }
        }
    }
}
