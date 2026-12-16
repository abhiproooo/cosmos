package com.abhiproooo.cosmos.core

/**
 * Welds separate open strokes end to end into a single stroke.
 *
 * Two ways of welding are supported, matching how Cosmos stores strokes:
 *
 * - **Polyline strokes only** stay plain polylines: their points are chained
 *   and the shared endpoints are merged, so Tweak point editing is unchanged.
 * - **Any curve stroke present** promotes the whole result to a Bezier curve.
 *   Plain polylines become straight Bezier segments (Vector handles), so the
 *   result stays editable in the Curve tool.
 *
 * The chain is built greedily from the first selected stroke: each step picks
 * the remaining stroke whose endpoint is nearest to either free end of the
 * chain, reverses it when its far end is the closer one, and welds the pair.
 * Every weld must be within [join]'s tolerance; otherwise nothing is joined.
 * After all strokes are attached, if the two free ends of the chain are also
 * within tolerance they are welded and the result is cyclic (closed), which
 * turns e.g. two arcs into a fillable closed outline.
 *
 * The maths is purely geometric: endpoint welding averages the two positions
 * and keeps each side's outgoing/incoming handle shifted to the merged point,
 * so the source curves keep their shape right up to the weld. Handles of two
 * Vector endpoints stay Vector (straight), two auto endpoints become Auto
 * Clamped (a smooth join recomputed from the new neighbours), and any other
 * pair becomes Aligned with the stored handles preserved.
 */
object CurveJoin {

    enum class Failure {
        NONE,
        TOO_FEW_STROKES,
        CLOSED_STROKE,
        UNSUPPORTED_CURVE,
        ENDS_TOO_FAR,
        DEGENERATE,
    }

    data class Result(
        val points: List<StrokePoint> = emptyList(),
        val settings: StrokeSettings = StrokeSettings(),
        val closed: Boolean = false,
        val curve: CurveData? = null,
        val failure: Failure = Failure.NONE,
    ) {
        val ok: Boolean get() = failure == Failure.NONE
    }

    /**
     * Welds [strokes] in selection order. [tolerance] is the largest world
     * distance allowed between two endpoints that are to be welded, for every
     * join including the final closing weld.
     */
    fun join(strokes: List<Stroke>, tolerance: Float): Result {
        if (strokes.size < 2) return Result(failure = Failure.TOO_FEW_STROKES)
        for (stroke in strokes) {
            if (stroke.closed || stroke.fillOnly || stroke.curve?.isClosed == true) {
                return Result(failure = Failure.CLOSED_STROKE)
            }
            if (stroke.curve?.kind == CurveKind.NURBS) {
                return Result(failure = Failure.UNSUPPORTED_CURVE)
            }
            if (stroke.points.size < 2 || (stroke.curve?.points?.size ?: 2) < 2) {
                return Result(failure = Failure.DEGENERATE)
            }
        }
        val tol = tolerance.coerceAtLeast(0f)
        return if (strokes.any { it.curve != null }) {
            joinCurves(strokes, tol)
        } else {
            joinPolylines(strokes, tol)
        }
    }

    // ------------------------------------------------------------- chaining

    private class Chain<T>(val points: List<T>, val closed: Boolean)

    /**
     * Chains [edges] end to end, returning null when some edge's nearest end
     * is farther than [tolerance] from the chain. Marked closed when the final
     * chain has at least three anchors and its free ends are within tolerance
     * (three ensures a cyclic curve still has two anchors after the weld).
     */
    private fun <T> chainEdges(
        edges: List<List<T>>,
        reverse: (List<T>) -> List<T>,
        firstPos: (T) -> Vec2,
        lastPos: (T) -> Vec2,
        weld: (T, T) -> T,
        tolerance: Float,
    ): Chain<T>? {
        val remaining = edges.drop(1).toMutableList()
        var chain = edges.first()
        while (remaining.isNotEmpty()) {
            var bestIndex = -1
            var bestAtEnd = true
            var bestReverse = false
            var bestGap = Float.MAX_VALUE
            for (i in remaining.indices) {
                val edge = remaining[i]
                val end = lastPos(chain.last())
                val start = firstPos(chain.first())

                val appendNatural = squaredDistance(end, firstPos(edge.first()))
                if (appendNatural < bestGap) {
                    bestGap = appendNatural; bestIndex = i; bestAtEnd = true; bestReverse = false
                }
                val appendReversed = squaredDistance(end, lastPos(edge.last()))
                if (appendReversed < bestGap) {
                    bestGap = appendReversed; bestIndex = i; bestAtEnd = true; bestReverse = true
                }
                val prependNatural = squaredDistance(start, lastPos(edge.last()))
                if (prependNatural < bestGap) {
                    bestGap = prependNatural; bestIndex = i; bestAtEnd = false; bestReverse = false
                }
                val prependReversed = squaredDistance(start, firstPos(edge.first()))
                if (prependReversed < bestGap) {
                    bestGap = prependReversed; bestIndex = i; bestAtEnd = false; bestReverse = true
                }
            }
            if (bestIndex < 0 || bestGap > tolerance * tolerance) return null
            val picked = remaining.removeAt(bestIndex)
            val oriented = if (bestReverse) reverse(picked) else picked
            chain = if (bestAtEnd) {
                val merged = weld(chain.last(), oriented.first())
                chain.dropLast(1) + merged + oriented.drop(1)
            } else {
                // oriented's last anchor is the one meeting chain.first().
                val merged = weld(oriented.last(), chain.first())
                oriented.dropLast(1) + merged + chain.drop(1)
            }
        }

        var closed = false
        if (chain.size >= 3 &&
            squaredDistance(lastPos(chain.last()), firstPos(chain.first())) <= tolerance * tolerance
        ) {
            val merged = weld(chain.last(), chain.first())
            chain = listOf(merged) + chain.subList(1, chain.size - 1)
            closed = true
        }
        return Chain(chain, closed)
    }

    private fun squaredDistance(a: Vec2, b: Vec2): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return dx * dx + dy * dy
    }

    // ------------------------------------------------------------- polylines

    private fun joinPolylines(strokes: List<Stroke>, tolerance: Float): Result {
        val chain = chainEdges(
            edges = strokes.map { it.points },
            reverse = { it.asReversed() },
            firstPos = { it.xy() },
            lastPos = { it.xy() },
            weld = ::weldStrokePoint,
            tolerance = tolerance,
        ) ?: return Result(failure = Failure.ENDS_TOO_FAR)
        return Result(
            points = chain.points,
            settings = strokes.first().settings,
            closed = chain.closed,
            curve = null,
        )
    }

    private fun weldStrokePoint(incoming: StrokePoint, outgoing: StrokePoint): StrokePoint {
        val mid = Vec2(
            (incoming.position.x + outgoing.position.x) * 0.5f,
            (incoming.position.y + outgoing.position.y) * 0.5f,
        )
        val z = (incoming.position.z + outgoing.position.z) * 0.5f
        return StrokePoint(
            position = Vec3(mid.x, mid.y, z),
            pressure = (incoming.pressure + outgoing.pressure) * 0.5f,
        )
    }

    // ---------------------------------------------------------------- curves

    /**
     * Brush width that [CurveStroke.of] would have been given to build the
     * stroke: curve strokes store `width = 8 * brushWidth` already, plain
     * strokes store the brush width directly.
     */
    private fun baseBrushWidth(stroke: Stroke): Float =
        if (stroke.curve != null) stroke.settings.width / CurveStroke.MAX_RADIUS
        else stroke.settings.width

    private fun joinCurves(strokes: List<Stroke>, tolerance: Float): Result {
        val baseWidth = baseBrushWidth(strokes.first()).let { if (it > 1e-4f) it else 1f }
        val edges = strokes.map { toAnchors(it, baseWidth) }
        val chain = chainEdges(
            edges = edges,
            reverse = ::reverseAnchors,
            firstPos = { it.position },
            lastPos = { it.position },
            weld = ::weldCurveAnchor,
            tolerance = tolerance,
        ) ?: return Result(failure = Failure.ENDS_TOO_FAR)
        val firstCurve = strokes.firstNotNullOfOrNull { it.curve }
        val curve = CurveData(
            kind = CurveKind.BEZIER,
            // The joined stroke is a fresh authoring unit; topology is
            // re-resolved when it is committed.
            points = chain.points.map { it.copy(weldId = null) },
            cyclic = chain.closed,
            resolution = firstCurve?.resolution ?: 12,
            order = firstCurve?.order ?: 4,
            fill = CurveFill.NONE,
        )
        val base = strokes.first().settings.copy(width = baseWidth)
        val built = CurveStroke.of(CurveEvaluator.samples(curve), base)
        return Result(
            points = built.points,
            settings = built.settings,
            closed = chain.closed,
            curve = curve,
        )
    }

    /**
     * Turns an open stroke into Bezier anchors. Curve strokes keep their
     * anchors, handles and radius; plain strokes become one straight segment
     * per point pair with Vector handles. Radii are rescaled from each stroke's
     * own brush width to [baseWidth], so welding strokes of different widths
     * keeps every piece's drawn thickness.
     */
    private fun toAnchors(stroke: Stroke, baseWidth: Float): List<CurvePoint> {
        val curve = stroke.curve
        if (curve != null) {
            val sourceWidth = (stroke.settings.width / CurveStroke.MAX_RADIUS).let {
                if (it > 1e-4f) it else 1f
            }
            val scale = sourceWidth / baseWidth
            return if (curve.kind == CurveKind.POLY) {
                // Poly curves carry no handles; promote each anchor to a
                // straight Vector segment so the Bezier result stays straight.
                curve.points.map { p ->
                    p.copy(
                        left = p.position,
                        right = p.position,
                        handleType = HandleType.VECTOR,
                        radius = p.radius * scale,
                    )
                }
            } else {
                curve.points.map { it.copy(radius = it.radius * scale) }
            }
        }
        val widthRatio = if (stroke.settings.width > 1e-4f) stroke.settings.width / baseWidth else 1f
        val minScale = stroke.settings.minPressureScale.coerceIn(0f, 1f)
        return stroke.points.map { p ->
            val pos = p.xy()
            val pressure = p.pressure.coerceIn(0f, 1f)
            CurvePoint(
                position = pos,
                left = pos,
                right = pos,
                handleType = HandleType.VECTOR,
                radius = (minScale + (1f - minScale) * pressure) * widthRatio,
            )
        }
    }

    /** Reversing a Bezier path swaps each anchor's incoming and outgoing handles. */
    private fun reverseAnchors(points: List<CurvePoint>): List<CurvePoint> =
        points.asReversed().map { it.copy(left = it.right, right = it.left) }

    private fun weldCurveAnchor(incoming: CurvePoint, outgoing: CurvePoint): CurvePoint {
        val position = Vec2(
            (incoming.position.x + outgoing.position.x) * 0.5f,
            (incoming.position.y + outgoing.position.y) * 0.5f,
        )
        val inDx = position.x - incoming.position.x
        val inDy = position.y - incoming.position.y
        val outDx = position.x - outgoing.position.x
        val outDy = position.y - outgoing.position.y
        val left = Vec2(incoming.left.x + inDx, incoming.left.y + inDy)
        val right = Vec2(outgoing.right.x + outDx, outgoing.right.y + outDy)

        val incomingType = incoming.handleType
        val outgoingType = outgoing.handleType
        val handleType = when {
            incomingType == HandleType.VECTOR && outgoingType == HandleType.VECTOR -> HandleType.VECTOR
            incomingType.isAuto() && outgoingType.isAuto() -> HandleType.AUTO_CLAMPED
            else -> HandleType.ALIGNED
        }
        return CurvePoint(
            position = position,
            left = left,
            right = right,
            handleType = handleType,
            weight = (incoming.weight + outgoing.weight) * 0.5f,
            radius = (incoming.radius + outgoing.radius) * 0.5f,
            tilt = (incoming.tilt + outgoing.tilt) * 0.5f,
        )
    }

    private fun HandleType.isAuto(): Boolean =
        this == HandleType.AUTO || this == HandleType.AUTO_CLAMPED
}
