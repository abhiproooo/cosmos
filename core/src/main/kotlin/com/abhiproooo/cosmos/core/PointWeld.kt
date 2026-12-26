package com.abhiproooo.cosmos.core

import kotlin.math.sqrt

/**
 * Point welding for plain (non-curve) strokes in Edit Mode.
 *
 * Curves have automatic weld topology in [WeldTopology]. Plain strokes — Box,
 * Line, Polyline and freehand strokes — are point-edited instead, so a weld
 * there is an explicit Edit Mode gesture: dragging one point and dropping it
 * within tolerance of another point welds them, and the Edit bar's Weld action
 * merges several picked points or joins selected strokes.
 *
 * - Across two strokes: both points snap to the target position and share a
 *   [StrokePoint.weldId]. The strokes stay separate, and dragging any welded
 *   point later moves every peer in the group.
 * - On the same stroke: the dragged point is merged into the target point
 *   (removed), so the outline is simplified without leaving a hidden duplicate.
 *   A stroke left with fewer than two points is removed.
 *
 * Only plain strokes are touched; curve-backed strokes are handled by the Curve
 * tool and [WeldTopology]. Locked materials are ignored as both sources and
 * targets.
 */
object PointWeld {

    data class Target(
        val strokeId: Long,
        val pointIndex: Int,
        val position: Vec3,
        val distance: Float,
    )

    data class Result(
        val strokes: List<Stroke>,
        val merged: Boolean,
        val targetStrokeId: Long,
        val targetPointIndex: Int,
        val removedStroke: Boolean,
        val weldId: Long?,
    )

    /**
     * Nearest plain-stroke point around the dragged point. The dragged point
     * itself is excluded. Distances are measured on the drawing plane (XY).
     */
    fun findTarget(
        strokes: List<Stroke>,
        dragStrokeId: Long,
        dragIndex: Int,
        tolerance: Float,
        locked: (Stroke) -> Boolean = { false },
    ): Target? {
        if (tolerance <= 0f) return null
        val dragStroke = strokes.firstOrNull { it.id == dragStrokeId } ?: return null
        if (dragStroke.curve != null || locked(dragStroke)) return null
        val dragPoint = dragStroke.points.getOrNull(dragIndex) ?: return null
        val tol2 = tolerance * tolerance
        var best: Target? = null
        var bestDist2 = tol2
        for (stroke in strokes) {
            if (stroke.curve != null || locked(stroke)) continue
            for (i in stroke.points.indices) {
                if (stroke.id == dragStrokeId && i == dragIndex) continue
                val p = stroke.points[i]
                val dx = p.position.x - dragPoint.position.x
                val dy = p.position.y - dragPoint.position.y
                val d2 = dx * dx + dy * dy
                if (d2 <= bestDist2) {
                    bestDist2 = d2
                    best = Target(stroke.id, i, p.position, sqrt(d2))
                }
            }
        }
        return best
    }

    /**
     * Welds the dragged point into [targetStrokeId]/[targetPointIndex]. Returns
     * null when either point is missing, locked, a curve, or the same point.
     * [newWeldId] is only used when neither point already belongs to a weld
     * group; an existing group keeps its id so larger groups stay unified.
     */
    fun weld(
        strokes: List<Stroke>,
        dragStrokeId: Long,
        dragIndex: Int,
        targetStrokeId: Long,
        targetPointIndex: Int,
        newWeldId: Long,
        locked: (Stroke) -> Boolean = { false },
    ): Result? {
        val dragStroke = strokes.firstOrNull { it.id == dragStrokeId } ?: return null
        val targetStroke = strokes.firstOrNull { it.id == targetStrokeId } ?: return null
        if (dragStroke.curve != null || targetStroke.curve != null) return null
        if (locked(dragStroke) || locked(targetStroke)) return null
        val dragPoint = dragStroke.points.getOrNull(dragIndex) ?: return null
        val targetPoint = targetStroke.points.getOrNull(targetPointIndex) ?: return null
        if (dragStrokeId == targetStrokeId && dragIndex == targetPointIndex) return null

        if (dragStrokeId == targetStrokeId) {
            val draggedWeld = dragPoint.weldId
            val targetPosition = targetPoint.position
            val updated = ArrayList<Stroke>(strokes.size)
            var removed = false
            for (stroke in strokes) {
                if (stroke.curve != null || locked(stroke)) {
                    updated.add(stroke)
                    continue
                }
                var changed = false
                val points = ArrayList<StrokePoint>(stroke.points.size)
                for (i in stroke.points.indices) {
                    val p = stroke.points[i]
                    if (stroke.id == dragStrokeId && i == dragIndex) {
                        changed = true
                        continue
                    }
                    if (draggedWeld != null && p.weldId == draggedWeld) {
                        changed = true
                        points.add(p.copy(position = targetPosition))
                    } else {
                        points.add(p)
                    }
                }
                if (stroke.id == dragStrokeId && points.size < 2) {
                    removed = true
                    continue
                }
                updated.add(if (changed) stroke.copy(points = points) else stroke)
            }
            val normalized = normalizeOrphans(updated, locked)
            val adjustedTarget =
                if (dragIndex < targetPointIndex) targetPointIndex - 1 else targetPointIndex
            return Result(
                strokes = normalized,
                merged = true,
                targetStrokeId = targetStrokeId,
                targetPointIndex = adjustedTarget,
                removedStroke = removed,
                weldId = draggedWeld,
            )
        }

        val oldIds = listOfNotNull(dragPoint.weldId, targetPoint.weldId).toSet()
        val weldId = oldIds.minOrNull() ?: freshId(strokes, newWeldId)
        val targetPosition = targetPoint.position
        val updated = strokes.map { stroke ->
            if (stroke.curve != null || locked(stroke)) {
                stroke
            } else {
                var changed = false
                val points = stroke.points.mapIndexed { i, p ->
                    val joins = (stroke.id == dragStrokeId && i == dragIndex) ||
                        (stroke.id == targetStrokeId && i == targetPointIndex) ||
                        (p.weldId != null && p.weldId in oldIds)
                    if (joins) {
                        changed = true
                        p.copy(position = targetPosition, weldId = weldId)
                    } else {
                        p
                    }
                }
                if (changed) stroke.copy(points = points) else stroke
            }
        }
        return Result(
            strokes = updated,
            merged = false,
            targetStrokeId = targetStrokeId,
            targetPointIndex = targetPointIndex,
            removedStroke = false,
            weldId = weldId,
        )
    }

    /**
     * Merges several picked points of one stroke into [targetIndex]. Used by
     * the Edit bar's **Weld** action. The target point keeps its position and
     * all other picked points are removed; a stroke left with fewer than two
     * points is removed. Existing weld groups touched by the selection are
     * moved onto the target and unified, so their peers stay attached.
     */
    fun mergeSelected(
        strokes: List<Stroke>,
        strokeId: Long,
        pointIndices: Set<Int>,
        targetIndex: Int,
        newWeldId: Long,
        locked: (Stroke) -> Boolean = { false },
    ): Result? {
        val source = strokes.firstOrNull { it.id == strokeId } ?: return null
        if (source.curve != null || locked(source)) return null
        if (pointIndices.size < 2 || targetIndex !in pointIndices) return null
        if (targetIndex !in source.points.indices) return null
        val targetPoint = source.points[targetIndex]
        val oldIds = pointIndices.mapNotNull { source.points.getOrNull(it)?.weldId }.toSet()
        val weldId = oldIds.minOrNull() ?: freshId(strokes, newWeldId)
        var removed = false
        var adjustedTarget = targetIndex
        val updated = ArrayList<Stroke>(strokes.size)
        for (stroke in strokes) {
            if (stroke.curve != null || locked(stroke)) {
                updated.add(stroke)
                continue
            }
            var changed = false
            val points = ArrayList<StrokePoint>(stroke.points.size)
            for (i in stroke.points.indices) {
                val p = stroke.points[i]
                if (stroke.id == strokeId && i in pointIndices) {
                    changed = true
                    if (i == targetIndex) {
                        points.add(
                            if (oldIds.isEmpty()) {
                                p.copy(position = targetPoint.position)
                            } else {
                                p.copy(position = targetPoint.position, weldId = weldId)
                            },
                        )
                        adjustedTarget = points.size - 1
                    }
                } else if (oldIds.isNotEmpty() && p.weldId != null && p.weldId in oldIds) {
                    changed = true
                    points.add(p.copy(position = targetPoint.position, weldId = weldId))
                } else {
                    points.add(p)
                }
            }
            if (stroke.id == strokeId && points.size < 2) {
                removed = true
                continue
            }
            updated.add(if (changed) stroke.copy(points = points) else stroke)
        }
        return Result(
            strokes = normalizeOrphans(updated, locked),
            merged = true,
            targetStrokeId = strokeId,
            targetPointIndex = adjustedTarget,
            removedStroke = removed,
            weldId = if (oldIds.isEmpty()) null else weldId,
        )
    }

    /**
     * Moves the points at [pointIndices] on [strokeId] by `(dx, dy)` and moves
     * every welded peer on any plain stroke by the same delta, so shared weld
     * points stay together during a live point drag.
     */
    fun translate(
        strokes: List<Stroke>,
        strokeId: Long,
        pointIndices: Set<Int>,
        dx: Float,
        dy: Float,
    ): List<Stroke> {
        if (pointIndices.isEmpty()) return strokes
        val source = strokes.firstOrNull { it.id == strokeId } ?: return strokes
        val weldIds = pointIndices.mapNotNull { source.points.getOrNull(it)?.weldId }.toSet()
        return strokes.map { stroke ->
            if (stroke.curve != null) {
                stroke
            } else {
                var changed = false
                val points = stroke.points.mapIndexed { i, p ->
                    val selected = stroke.id == strokeId && i in pointIndices
                    val peer = p.weldId != null && p.weldId in weldIds
                    if (selected || peer) {
                        changed = true
                        p.copy(
                            position = Vec3(
                                p.position.x + dx,
                                p.position.y + dy,
                                p.position.z,
                            ),
                        )
                    } else {
                        p
                    }
                }
                if (changed) stroke.copy(points = points) else stroke
            }
        }
    }

    /**
     * Proportional-edit variant of [translate]: each picked point [i] moves
     * by `(dx * weights[i], dy * weights[i])`, so selected points (weight 1)
     * move with the full drag while neighbours get a distance-weighted share
     * via [proportionalWeight]. Welded peers move with the delta of the
     * picked point they are welded to.
     */
    fun translateWeighted(
        strokes: List<Stroke>,
        strokeId: Long,
        pointIndices: Set<Int>,
        weights: Map<Int, Float>,
        dx: Float,
        dy: Float,
    ): List<Stroke> {
        if (pointIndices.isEmpty()) return strokes
        val source = strokes.firstOrNull { it.id == strokeId } ?: return strokes
        val deltas = HashMap<Int, Pair<Float, Float>>()
        val weldDelta = HashMap<Long, Pair<Float, Float>>()
        for (i in pointIndices) {
            val w = weights[i] ?: 1f
            val d = Pair(dx * w, dy * w)
            deltas[i] = d
            source.points.getOrNull(i)?.weldId?.let { weldDelta[it] = d }
        }
        return strokes.map { stroke ->
            if (stroke.curve != null) {
                stroke
            } else {
                var changed = false
                val points = stroke.points.mapIndexed { i, p ->
                    val selected = stroke.id == strokeId && i in pointIndices
                    val d: Pair<Float, Float>? = when {
                        selected -> deltas[i]
                        p.weldId != null && weldDelta.containsKey(p.weldId) -> weldDelta[p.weldId]
                        else -> null
                    }
                    if (d != null) {
                        changed = true
                        p.copy(
                            position = Vec3(
                                p.position.x + d.first,
                                p.position.y + d.second,
                                p.position.z,
                            ),
                        )
                    } else {
                        p
                    }
                }
                if (changed) stroke.copy(points = points) else stroke
            }
        }
    }

    private fun freshId(strokes: List<Stroke>, candidate: Long): Long {
        var id = candidate.coerceAtLeast(1L)
        while (strokes.any { stroke ->
                stroke.points.any { it.weldId == id }
            }
        ) {
            id++
        }
        return id
    }

    /** Clears weld ids that no longer link at least two plain points. */
    private fun normalizeOrphans(
        strokes: List<Stroke>,
        locked: (Stroke) -> Boolean,
    ): List<Stroke> {
        val counts = HashMap<Long, Int>()
        for (stroke in strokes) {
            if (stroke.curve != null || locked(stroke)) continue
            for (p in stroke.points) {
                val id = p.weldId ?: continue
                counts[id] = (counts[id] ?: 0) + 1
            }
        }
        if (counts.none { it.value < 2 }) return strokes
        return strokes.map { stroke ->
            if (stroke.curve != null || locked(stroke)) {
                stroke
            } else {
                var changed = false
                val points = stroke.points.map { p ->
                    val id = p.weldId
                    if (id != null && (counts[id] ?: 0) < 2) {
                        changed = true
                        p.copy(weldId = null)
                    } else {
                        p
                    }
                }
                if (changed) stroke.copy(points = points) else stroke
            }
        }
    }
}
