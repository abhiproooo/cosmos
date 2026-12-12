package com.abhiproooo.cosmos.core

import kotlin.math.abs

/**
 * Point-level editing behind the Trim and Carver tools.
 *
 * Both are modelled on the Blender 5.3 manual:
 *
 *  - Trim deletes the points of lasso-selected strokes and stops at crossings
 *    with other strokes, so a cut lands on an intersection rather than on the
 *    jagged edge of the lasso.
 *  - Carver removes everything inside a closed lasso. Strokes are split, fills
 *    are clipped, and a lasso fully inside a fill becomes a real hole (with an
 *    outline when the material draws both halves).
 *
 * The clipper is a small planar polygon boolean built from segment crossings
 * and inside/outside edge classification. It handles simple, non-self-
 * intersecting lassos, which is what the tool draws.
 */
object StrokeCutter {

    // ------------------------------------------------------------------ trim

    fun trim(
        strokes: List<Stroke>,
        lasso: List<Vec2>,
        newId: () -> Long,
        flatCaps: Boolean,
        threshold: Float = Float.MAX_VALUE,
        locked: (Stroke) -> Boolean = { false },
    ): List<Stroke> {
        val ring = Polygons.cleanRing(lasso)
        if (ring.size < 3) return strokes

        val out = ArrayList<Stroke>(strokes.size)
        for (stroke in strokes) {
            if (locked(stroke) || stroke.fillOnly || stroke.points.size < 2) {
                out.add(stroke)
                continue
            }
            val points = uniquePoints(stroke.points)
            val flags = points.map { Polygons.contains(ring, it.xy()) }
            if (flags.none { it }) {
                out.add(stroke)
                continue
            }
            if (flags.all { it }) continue

            val runs = cutRuns(points, flags, stroke.closed)
            val others = strokes.filter {
                it.id != stroke.id && !it.fillOnly && !locked(it) && it.points.size >= 2
            }
            for (run in runs) {
                var head = run.points.first()
                var tail = run.points.last()
                val headHit = snapToCrossing(head.xy(), run.head, others, threshold)
                    ?: boundaryCrossing(run.head.firstOrNull() ?: head, head, ring)
                if (headHit != null) {
                    head = StrokePoint(Vec3(headHit.x, headHit.y, head.position.z), head.pressure)
                }
                val tailHit = snapToCrossing(tail.xy(), run.tail, others, threshold)
                    ?: boundaryCrossing(run.tail.firstOrNull() ?: tail, tail, ring)
                if (tailHit != null) {
                    tail = StrokePoint(Vec3(tailHit.x, tailHit.y, tail.position.z), tail.pressure)
                }
                val result = ArrayList<StrokePoint>(run.points.size + 2)
                if (headHit != null) result.add(head)
                result.addAll(run.points)
                if (tailHit != null) result.add(tail)
                if (result.size >= 2) {
                    out.add(
                        stroke.copy(
                            id = newId(),
                            points = result,
                            closed = false,
                            holes = emptyList(),
                            settings = stroke.settings.copy(
                                capRound = if (flatCaps) false else stroke.settings.capRound,
                            ),
                        )
                    )
                }
            }
        }
        return out
    }

    /** Finds the first crossing along a removed run, walking from its cut end inward. */
    private fun snapToCrossing(
        start: Vec2,
        path: List<StrokePoint>,
        others: List<Stroke>,
        maxDistance: Float,
    ): Vec2? {
        if (path.isEmpty()) return null
        var travelled = 0f
        var from = start
        for (sample in path) {
            val to = sample.xy()
            var best: SegmentHit? = null
            for (other in others) {
                for (i in 0 until other.points.size - 1) {
                    val a = other.points[i].xy()
                    val b = other.points[i + 1].xy()
                    val hit = Polygons.segmentIntersection(from, to, a, b) ?: continue
                    if (best == null || hit.t < best.t) best = hit
                }
            }
            if (best != null && travelled + (to - from).length() * best.t <= maxDistance) {
                return best.point
            }
            travelled += (to - from).length()
            if (travelled > maxDistance) return null
            from = to
        }
        return null
    }

    /** Exact crossing between the last inside sample and the first outside one. */
    private fun boundaryCrossing(
        insideSample: StrokePoint,
        outsideSample: StrokePoint,
        ring: List<Vec2>,
    ): Vec2? {
        var best: SegmentHit? = null
        val a = insideSample.xy()
        val b = outsideSample.xy()
        for (i in ring.indices) {
            val hit = Polygons.segmentIntersection(a, b, ring[i], ring[(i + 1) % ring.size])
                ?: continue
            if (best == null || hit.t < best.t) best = hit
        }
        return best?.point
    }

    // ----------------------------------------------------------------- carver

    fun carve(
        strokes: List<Stroke>,
        lasso: List<Vec2>,
        newId: () -> Long,
        fills: (Stroke) -> Boolean,
        outlines: (Stroke) -> Boolean,
        locked: (Stroke) -> Boolean = { false },
    ): List<Stroke> {
        val clip = Polygons.cleanRing(lasso)
        if (clip.size < 3) return strokes

        val out = ArrayList<Stroke>(strokes.size)
        for (stroke in strokes) {
            if (locked(stroke) || stroke.points.size < 2) {
                out.add(stroke)
                continue
            }

            val points = uniquePoints(stroke.points)
            val flags = points.map { Polygons.contains(clip, it.xy()) }
            val fillable = (stroke.closed || stroke.fillOnly) && fills(stroke)

            if (flags.none { it }) {
                // No sample inside the lasso. Open strokes are untouched.
                // Closed strokes fall through: the lasso may sit inside them
                // (carve a hole) or entirely outside them (kept as-is).
                if (!fillable) {
                    out.add(stroke)
                    continue
                }
            }

            if (flags.all { it }) continue

            if (!fillable) {
                // Open strokes are simply split; nothing is filled.
                for (run in straightRuns(points, flags, clip)) {
                    if (run.size >= 2) {
                        out.add(
                            stroke.copy(
                                id = newId(),
                                points = run,
                                closed = false,
                                holes = emptyList(),
                            )
                        )
                    }
                }
                continue
            }

            val ring = Polygons.strokeRing(points)
            if (ring.size < 3) {
                out.add(stroke)
                continue
            }
            if (flags.all { it }) continue

            val crossings = ringCrossings(ring, clip)
            if (crossings == 0) {
                // No boundary crossing: either the lasso sits inside the fill
                // (a hole) or the fill sits inside the lasso (removed above).
                if (Polygons.contains(ring, Polygons.centroid(clip))) {
                    val hole = clip.map {
                        StrokePoint(Vec3(it.x, it.y, points.first().position.z), 1f)
                    }
                    out.add(stroke.copy(holes = stroke.holes + listOf(hole)))
                    if (!stroke.fillOnly && outlines(stroke)) {
                        out.add(holeOutline(stroke, clip, newId))
                    }
                } else {
                    out.add(stroke)
                }
                continue
            }

            val rings = subtractRing(ring, clip)
            if (rings.isEmpty()) continue
            for (r in rings) {
                if (r.size < 3) continue
                val z = points.first().position.z
                val ringPoints = r.map { StrokePoint(Vec3(it.x, it.y, z), 1f) }
                out.add(
                    stroke.copy(
                        id = newId(),
                        points = ringPoints + ringPoints.first(),
                        closed = true,
                        holes = emptyList(),
                        fillOnly = stroke.fillOnly || !outlines(stroke),
                    )
                )
            }
        }
        return out
    }

    private fun holeOutline(stroke: Stroke, clip: List<Vec2>, newId: () -> Long): Stroke {
        val z = stroke.points.firstOrNull()?.position?.z ?: 0f
        val pts = clip.map { StrokePoint(Vec3(it.x, it.y, z), 1f) }
        return stroke.copy(
            id = newId(),
            points = pts + pts.first(),
            closed = true,
            fillOnly = false,
            outlineOnly = true,
            holes = emptyList(),
        )
    }

    // ------------------------------------------------------------ ring maths

    private fun ringCrossings(subject: List<Vec2>, clip: List<Vec2>): Int {
        var count = 0
        for (i in subject.indices) {
            val a = subject[i]
            val b = subject[(i + 1) % subject.size]
            for (j in clip.indices) {
                val c = clip[j]
                val d = clip[(j + 1) % clip.size]
                val hit = Polygons.segmentIntersection(a, b, c, d) ?: continue
                if (hit.t > 1e-3f && hit.t < 1f - 1e-3f && hit.u > 1e-3f && hit.u < 1f - 1e-3f) {
                    count++
                }
            }
        }
        return count
    }

    /**
     * Boundary of subject minus clip. Every subject edge outside the clip is
     * kept, and the two ends of each outside run are joined along the arc of
     * the clip that lies inside the subject. That is the standard difference
     * boundary and yields one ring per resulting island.
     */
    private fun subtractRing(subject: List<Vec2>, clip: List<Vec2>): List<List<Vec2>> {
        val subjectPieces = classify(subject, clip)
        val clipPieces = classify(clip, subject)
        val runs = outsideRuns(subjectPieces)
        val out = ArrayList<List<Vec2>>(runs.size)
        for (run in runs) {
            if (run.size < 2) continue
            val ring = ArrayList<Vec2>(run.size + 16)
            ring.addAll(run)
            val arc = clipArc(clipPieces, run.last(), run.first())
            if (arc != null) {
                for (p in arc) {
                    if (!Polygons.same(p, ring.last())) ring.add(p)
                }
            }
            val cleaned = Polygons.cleanRing(ring)
            if (cleaned.size >= 3) out.add(cleaned)
        }
        return out
    }

    private data class Vertex(val point: Vec2, val crossing: Boolean)
    private data class Piece(val a: Vec2, val b: Vec2, val inside: Boolean)

    /** Splits [ring] at every crossing with [other] and flags each piece. */
    private fun classify(ring: List<Vec2>, other: List<Vec2>): List<Piece> {
        val vertices = ArrayList<Vertex>(ring.size + 8)
        for (i in ring.indices) {
            val a = ring[i]
            val b = ring[(i + 1) % ring.size]
            vertices.add(Vertex(a, false))
            val hits = ArrayList<Pair<Float, Vec2>>()
            for (j in other.indices) {
                val c = other[j]
                val d = other[(j + 1) % other.size]
                val hit = Polygons.segmentIntersection(a, b, c, d) ?: continue
                if (hit.t > 1e-3f && hit.t < 1f - 1e-3f &&
                    hit.u > 1e-3f && hit.u < 1f - 1e-3f
                ) {
                    hits.add(hit.t to hit.point)
                }
            }
            hits.sortBy { it.first }
            for ((_, p) in hits) vertices.add(Vertex(p, true))
        }

        val pieces = ArrayList<Piece>(vertices.size)
        for (i in vertices.indices) {
            val a = vertices[i].point
            val b = vertices[(i + 1) % vertices.size].point
            val mid = Vec2((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f)
            pieces.add(Piece(a, b, Polygons.contains(other, mid)))
        }
        return pieces
    }

    /** Maximal runs of pieces that lie outside the clip. */
    private fun outsideRuns(pieces: List<Piece>): List<List<Vec2>> {
        val n = pieces.size
        if (n == 0) return emptyList()
        var start = -1
        for (i in 0 until n) {
            val previous = pieces[(i + n - 1) % n]
            if (!pieces[i].inside && previous.inside) {
                start = i
                break
            }
        }
        if (start < 0) return emptyList()

        val runs = ArrayList<List<Vec2>>()
        var current = ArrayList<Vec2>()
        for (k in 0 until n) {
            val piece = pieces[(start + k) % n]
            if (!piece.inside) {
                if (current.isEmpty()) current.add(piece.a)
                current.add(piece.b)
            } else if (current.isNotEmpty()) {
                runs.add(Polygons.cleanRing(current))
                current = ArrayList()
            }
        }
        if (current.isNotEmpty()) runs.add(Polygons.cleanRing(current))
        return runs.filter { it.size >= 2 }
    }

    /**
     * Arc of the clip boundary from [from] to [to] that lies inside the
     * subject. Both endpoints are crossings, so there are exactly two arcs;
     * the inside one is the new cut edge.
     */
    private fun clipArc(pieces: List<Piece>, from: Vec2, to: Vec2): List<Vec2>? {
        val n = pieces.size
        if (n == 0) return null
        val starts = pieces.indices.filter {
            pieces[it].inside && Polygons.same(pieces[it].a, from)
        }
        for (start in starts) {
            for (dir in intArrayOf(1, -1)) {
                val points = ArrayList<Vec2>()
                var i = start
                var ok = false
                for (step in 0 until n) {
                    val piece = pieces[i]
                    if (!piece.inside) break
                    if (Polygons.same(piece.b, to)) {
                        ok = true
                        break
                    }
                    points.add(piece.b)
                    i = (i + dir + n) % n
                }
                if (ok) return points
            }
        }
        return null
    }

    // --------------------------------------------------------- point helpers

    private fun uniquePoints(points: List<StrokePoint>): List<StrokePoint> {
        if (points.size < 2) return points
        val first = points.first()
        val last = points.last()
        return if (abs(first.position.x - last.position.x) < 1e-5f &&
            abs(first.position.y - last.position.y) < 1e-5f
        ) {
            points.dropLast(1)
        } else {
            points
        }
    }

    private data class CutRun(
        val points: List<StrokePoint>,
        val head: List<StrokePoint>,
        val tail: List<StrokePoint>,
    )

    /** Runs outside the lasso, with the removed path attached to each cut end. */
    private fun cutRuns(
        pointsIn: List<StrokePoint>,
        insideIn: List<Boolean>,
        closed: Boolean,
    ): List<CutRun> {
        var points = pointsIn
        var inside = insideIn
        if (closed) {
            val pivot = inside.indexOfFirst { it }
            if (pivot < 0) return emptyList()
            if (pivot != 0) {
                points = pointsIn.subList(pivot, pointsIn.size) + pointsIn.subList(0, pivot)
                inside = insideIn.subList(pivot, insideIn.size) + insideIn.subList(0, pivot)
            }
        }

        val out = ArrayList<CutRun>()
        var i = 0
        while (i < points.size) {
            if (inside[i]) {
                i++
                continue
            }
            val start = i
            while (i < points.size && !inside[i]) i++
            val end = i - 1
            if (end - start + 1 >= 2) {
                out.add(
                    CutRun(
                        points = points.subList(start, end + 1).toList(),
                        head = points.subList(0, start).reversed(),
                        tail = points.subList(end + 1, points.size),
                    )
                )
            }
        }
        return out
    }

    /** Simple outside runs for open strokes (Carver), cut at the lasso edge. */
    private fun straightRuns(
        points: List<StrokePoint>,
        inside: List<Boolean>,
        clip: List<Vec2>,
    ): List<List<StrokePoint>> {
        val out = ArrayList<List<StrokePoint>>()
        var current = ArrayList<StrokePoint>()
        for (i in points.indices) {
            if (!inside[i]) {
                if (current.isEmpty() && i > 0 && inside[i - 1]) {
                    boundaryCrossing(points[i - 1], points[i], clip)?.let { hit ->
                        current.add(
                            StrokePoint(Vec3(hit.x, hit.y, points[i].position.z), points[i].pressure)
                        )
                    }
                }
                current.add(points[i])
            } else if (current.isNotEmpty()) {
                boundaryCrossing(points[i - 1], points[i], clip)?.let { hit ->
                    current.add(
                        StrokePoint(Vec3(hit.x, hit.y, points[i].position.z), points[i - 1].pressure)
                    )
                }
                if (current.size >= 2) out.add(current)
                current = ArrayList()
            }
        }
        if (current.size >= 2) out.add(current)
        return out
    }
}
