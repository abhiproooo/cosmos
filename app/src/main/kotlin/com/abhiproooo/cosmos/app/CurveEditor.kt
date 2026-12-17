package com.abhiproooo.cosmos.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.abhiproooo.cosmos.core.CurveData
import com.abhiproooo.cosmos.core.CurveEvaluator
import com.abhiproooo.cosmos.core.CurveFill
import com.abhiproooo.cosmos.core.CurveKind
import com.abhiproooo.cosmos.core.CurvePoint
import com.abhiproooo.cosmos.core.CurvePrimitive
import com.abhiproooo.cosmos.core.CurvePrimitives
import com.abhiproooo.cosmos.core.CurveSample
import com.abhiproooo.cosmos.core.HandleType
import com.abhiproooo.cosmos.core.Stroke
import com.abhiproooo.cosmos.core.StrokeClose
import com.abhiproooo.cosmos.core.Vec2
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.sqrt

/**
 * Editable state of the Curve tool: control points, selection, handle
 * dragging and its own undo stack.
 *
 * All geometry lives in [CurveData]; the editor only stores the transient
 * interaction state (pick, drag origin, modes). Undo snapshots are immutable
 * [CurveData] values, capped at [UNDO_LIMIT] steps.
 */
class CurveEditor {

    private var dataState by mutableStateOf(CurveData())

    /**
     * The editable curve. Every assignment bumps [revision], which is the one
     * signal the live preview watches: control points, handles, handle types,
     * kind, cyclic, resolution, order, fill, radius and tilt all live inside
     * this value, so no edit can change the curve without a new revision.
     */
    var data: CurveData
        get() = dataState
        private set(value) {
            if (value == dataState) return
            dataState = value
            revision++
        }

    /** Incremented on every curve edit; read by the canvas preview. */
    @Volatile
    var revision: Int = 0
        private set

    var selected by mutableStateOf<Set<Int>>(emptySet())
        private set

    /** The point whose handles are active, or null. */
    var activeIndex by mutableStateOf<Int?>(null)
        private set

    /** 0 = left handle, 1 = right handle, null = none. */
    var activeHandle by mutableStateOf<Int?>(null)
        private set

    var boxMode by mutableStateOf(false)
        private set

    /** While on, tapping empty canvas places a new control point. */
    var addMode by mutableStateOf(false)
        private set

    var snapToGrid by mutableStateOf(false)
    var gridSpacing by mutableFloatStateOf(32f)
    var proportional by mutableStateOf(false)
    var proportionalRadius by mutableFloatStateOf(96f)
    var showIndices by mutableStateOf(false)

    /**
     * The committed stroke this curve was loaded from, or null for a new
     * curve. Commit replaces that stroke instead of adding a second one.
     */
    var editingStrokeId by mutableStateOf<Long?>(null)
        private set

    private val undoStack = ArrayDeque<CurveData>()
    private val redoStack = ArrayDeque<CurveData>()

    private var dragBase: CurveData? = null
    private var dragOrigin: Vec2? = null
    private var dragPoint: Int? = null
    private var dragHandle: Int? = null
    private var dragWeldId: Long? = null

    /** One anchor of another curve on the active drawing: a live snap target. */
    data class WeldTarget(val position: Vec2, val weldId: Long? = null)

    private var weldTargets: List<WeldTarget> = emptyList()

    /** Screen-consistent snap distance, maintained by the canvas zoom. */
    var weldTolerance: Float = 0f

    /** World position of the weld target the dragged endpoint snapped to, or null. */
    var weldSnapAt by mutableStateOf<Vec2?>(null)
        private set

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val hasCurve: Boolean get() = data.points.isNotEmpty()
    val activePoint: CurvePoint? get() = activeIndex?.let { data.points.getOrNull(it) }

    /** The curve as a sampled polyline, with auto handles resolved. */
    fun sampled(): List<Vec2> = CurveEvaluator.sample(data)

    /** Samples with the per-point radius that drives stroke thickness. */
    fun samples(): List<CurveSample> = CurveEvaluator.samples(data)

    /**
     * Loads an existing curve stroke for editing. Returns false when the
     * stroke carries no curve (freehand strokes are edited as points instead).
     */
    fun load(stroke: Stroke): Boolean {
        val curve = stroke.curve ?: return false
        data = curve
        editingStrokeId = stroke.id
        selected = emptySet()
        activeIndex = null
        activeHandle = null
        undoStack.clear()
        redoStack.clear()
        dragBase = null
        dragOrigin = null
        dragPoint = null
        dragHandle = null
        dragWeldId = null
        weldSnapAt = null
        addMode = false
        boxMode = false
        return true
    }

    /**
     * Replaces the curve with a primitive centred on [center]. The previous
     * curve stays on the undo stack, so a stray primitive is one undo away.
     */
    fun addPrimitive(primitive: CurvePrimitive, center: Vec2, radius: Float) {
        pushUndo()
        data = CurveEvaluator.resolved(
            CurvePrimitives.of(primitive, center, radius.coerceAtLeast(4f))
        )
        selected = if (data.points.isEmpty()) emptySet() else setOf(0)
        activeIndex = selected.firstOrNull()
        activeHandle = null
    }

    /** Sets the other curves' anchors this curve's free ends may snap to. */
    fun setWeldContext(targets: List<WeldTarget>, tolerance: Float) {
        weldTargets = targets
        weldTolerance = tolerance.coerceAtLeast(0f)
    }

    fun updateWeldTolerance(tolerance: Float) {
        weldTolerance = tolerance.coerceAtLeast(0f)
    }

    fun toggleBoxMode() {
        boxMode = !boxMode
        if (boxMode) addMode = false
    }

    fun toggleAddMode() {
        addMode = !addMode
        if (addMode) boxMode = false
    }

    fun addModeOff() {
        addMode = false
    }

    fun toggleSnap() {
        snapToGrid = !snapToGrid
    }

    fun toggleProportional() {
        proportional = !proportional
    }

    // ------------------------------------------------------------ selection

    fun selectOnly(index: Int) {
        selected = setOf(index)
        activeIndex = index
        activeHandle = null
    }

    fun selectAll() {
        selected = data.points.indices.toSet()
        activeIndex = selected.firstOrNull()
        activeHandle = null
    }

    fun clearSelection() {
        selected = emptySet()
        activeIndex = null
        activeHandle = null
    }

    /** Selects every point inside the world rectangle [a]..[b]. */
    fun selectInBox(a: Vec2, b: Vec2) {
        val minX = minOf(a.x, b.x)
        val maxX = maxOf(a.x, b.x)
        val minY = minOf(a.y, b.y)
        val maxY = maxOf(a.y, b.y)
        val hits = data.points.indices.filter {
            val p = data.points[it].position
            p.x in minX..maxX && p.y in minY..maxY
        }.toSet()
        selected = hits
        activeIndex = hits.firstOrNull()
        activeHandle = null
    }

    /** Nearest control point to [world] within [radius]. */
    fun hitPoint(world: Vec2, radius: Float): Int? {
        var best: Int? = null
        var bestDistance = radius * radius
        for (i in data.points.indices) {
            val p = data.points[i].position
            val dx = p.x - world.x
            val dy = p.y - world.y
            val d = dx * dx + dy * dy
            if (d <= bestDistance) {
                bestDistance = d
                best = i
            }
        }
        return best
    }

    /** Handle (0 left, 1 right) of the active point near [world], or null. */
    fun hitHandle(world: Vec2, radius: Float): Int? {
        val index = activeIndex ?: return null
        val point = data.points.getOrNull(index) ?: return null
        val radiusSq = radius * radius
        val leftDx = point.left.x - world.x
        val leftDy = point.left.y - world.y
        val left = leftDx * leftDx + leftDy * leftDy
        val rightDx = point.right.x - world.x
        val rightDy = point.right.y - world.y
        val right = rightDx * rightDx + rightDy * rightDy
        return when {
            left <= radiusSq && left <= right -> 0
            right <= radiusSq -> 1
            else -> null
        }
    }

    /** Distance from [world] to the sampled curve, in world units. */
    fun distanceToCurve(world: Vec2): Float {
        val samples = sampled()
        if (samples.size < 2) return Float.MAX_VALUE
        var best = Float.MAX_VALUE
        for (i in 0 until samples.size - 1) {
            val a = samples[i]
            val b = samples[i + 1]
            val abx = b.x - a.x
            val aby = b.y - a.y
            val lengthSq = abx * abx + aby * aby
            val t = if (lengthSq < 1e-6f) 0f else {
                (((world.x - a.x) * abx + (world.y - a.y) * aby) / lengthSq).coerceIn(0f, 1f)
            }
            val dx = world.x - (a.x + abx * t)
            val dy = world.y - (a.y + aby * t)
            val d = dx * dx + dy * dy
            if (d < best) best = d
        }
        return sqrt(best)
    }

    // ---------------------------------------------------------------- edits

    /** Adds a point at [world] and makes it the active one. */
    fun addPoint(world: Vec2) {
        pushUndo()
        val next = CurveEvaluator.resolved(data.copy(points = data.points + CurvePoint(position = snap(world))))
        data = next
        selectOnly(data.points.lastIndex)
    }

    fun deletePoint(index: Int) {
        if (index !in data.points.indices) return
        selected = setOf(index)
        deleteSelected()
    }

    fun deleteSelected() {
        if (selected.isEmpty()) return
        pushUndo()
        val remaining = data.points.filterIndexed { index, _ -> index !in selected }
        data = CurveEvaluator.resolved(data.copy(points = remaining))
        clearSelection()
    }

    /** Point on the segment a→b at [t]: Bezier cubic or straight line. */
    private fun segmentPoint(a: CurvePoint, b: CurvePoint, kind: CurveKind, t: Float): Vec2 =
        if (kind == CurveKind.BEZIER) {
            CurveEvaluator.bezier(a.position, a.right, b.left, b.position, t)
        } else {
            Vec2(
                a.position.x + (b.position.x - a.position.x) * t,
                a.position.y + (b.position.y - a.position.y) * t,
            )
        }

    /**
     * Closest point on segment a→b to [world] as (t, squaredDistance). A
     * coarse 16-step scan finds the right basin, then a ternary search
     * refines t inside that bracket; this keeps insertion accurate even on a
     * long segment whose curve is much longer than the tap radius.
     */
    private fun nearestOnSegment(
        a: CurvePoint,
        b: CurvePoint,
        kind: CurveKind,
        world: Vec2,
    ): Pair<Float, Float> {
        val coarse = 16
        var bestT = 0f
        var bestD = Float.MAX_VALUE
        for (s in 0..coarse) {
            val t = s.toFloat() / coarse
            val p = segmentPoint(a, b, kind, t)
            val dx = p.x - world.x
            val dy = p.y - world.y
            val d = dx * dx + dy * dy
            if (d < bestD) {
                bestD = d
                bestT = t
            }
        }
        var lo = (bestT - 1f / coarse).coerceAtLeast(0f)
        var hi = (bestT + 1f / coarse).coerceAtMost(1f)
        repeat(18) {
            val m1 = lo + (hi - lo) / 3f
            val m2 = hi - (hi - lo) / 3f
            val p1 = segmentPoint(a, b, kind, m1)
            val p2 = segmentPoint(a, b, kind, m2)
            val d1 = (p1.x - world.x) * (p1.x - world.x) + (p1.y - world.y) * (p1.y - world.y)
            val d2 = (p2.x - world.x) * (p2.x - world.x) + (p2.y - world.y) * (p2.y - world.y)
            if (d1 < d2) hi = m2 else lo = m1
        }
        val refinedT = (lo + hi) * 0.5f
        val p = segmentPoint(a, b, kind, refinedT)
        val dx = p.x - world.x
        val dy = p.y - world.y
        val refinedD = dx * dx + dy * dy
        return if (refinedD < bestD) refinedT to refinedD else bestT to bestD
    }

    /** Inserts a point on the nearest segment to [world] within [radius]. */
    fun insertAt(world: Vec2, radius: Float): Boolean {
        if (data.points.size < 2) return false
        // Split the evaluated curve. Its Auto/Vector handles are resolved
        // first so the search uses the drawn shape, and the two neighbours of
        // the split are materialised to Aligned below before resolving again;
        // otherwise inserting a point would re-derive their handles from the
        // new neighbour and visibly change the curve.
        val source = if (data.kind == CurveKind.BEZIER) CurveEvaluator.resolved(data) else data
        val segments = if (source.cyclic) source.points.size else source.points.size - 1
        var bestSegment = -1
        var bestT = 0f
        var bestDistance = radius * radius

        for (i in 0 until segments) {
            val a = source.points[i]
            val b = source.points[(i + 1) % source.points.size]
            val (t, d) = nearestOnSegment(a, b, source.kind, world)
            if (d <= bestDistance) {
                bestDistance = d
                bestSegment = i
                bestT = t
            }
        }
        if (bestSegment < 0) return false

        pushUndo()
        val a = source.points[bestSegment]
        val b = source.points[(bestSegment + 1) % source.points.size]
        val points = source.points.toMutableList()
        val insertIndex = bestSegment + 1
        if (source.kind == CurveKind.BEZIER) {
            val split = CurveEvaluator.splitBezier(a, b, bestT)
            points[bestSegment] = preserveHandles(a).copy(right = split.previousRight)
            val nextIndex = insertIndex % points.size
            points[nextIndex] = preserveHandles(b).copy(left = split.nextLeft)
            points.add(
                insertIndex,
                CurvePoint(split.position, split.left, split.right, HandleType.ALIGNED),
            )
        } else {
            points.add(
                insertIndex,
                CurvePoint(
                    Vec2(
                        a.position.x + (b.position.x - a.position.x) * bestT,
                        a.position.y + (b.position.y - a.position.y) * bestT,
                    )
                ),
            )
        }
        data = CurveEvaluator.resolved(source.copy(points = points))
        selectOnly(insertIndex)
        return true
    }

    /** Derived handles become Aligned with their current values preserved. */
    private fun preserveHandles(p: CurvePoint): CurvePoint =
        if (p.handleType == HandleType.AUTO ||
            p.handleType == HandleType.AUTO_CLAMPED ||
            p.handleType == HandleType.VECTOR
        ) {
            p.copy(handleType = HandleType.ALIGNED)
        } else {
            p
        }

    /** Cycles the active point through Free, Aligned, Vector and Auto. */
    fun cycleHandleType() {
        val index = activeIndex ?: return
        val point = data.points.getOrNull(index) ?: return
        setHandleType(point.handleType.let { HandleType.values()[(it.ordinal + 1) % HandleType.values().size] })
    }

    fun setHandleType(type: HandleType) {
        val indices = if (selected.isEmpty()) listOfNotNull(activeIndex) else selected.toList()
        if (indices.isEmpty()) return
        pushUndo()
        val points = data.points.toMutableList()
        for (index in indices) {
            points[index] = points[index].copy(handleType = type)
        }
        data = CurveEvaluator.resolved(data.copy(points = points))
    }

    // ------------------------------------------------------- drag handling

    /**
     * Starts dragging a handle (of the active point) or a control point.
     * Points in the current selection move together.
     */
    fun beginDrag(world: Vec2, pointRadius: Float, handleRadius: Float = pointRadius): Boolean {
        val handle = hitHandle(world, handleRadius)
        val point = if (handle != null) activeIndex else hitPoint(world, pointRadius)
        if (point == null) return false
        if (handle == null && point !in selected) selectOnly(point)
        if (handle != null) activeHandle = handle
        dragBase = data
        dragOrigin = world
        dragPoint = point
        dragHandle = handle
        dragWeldId = if (handle == null) data.points[point].weldId else null
        weldSnapAt = null
        return true
    }

    /** Updates the drag from [world]; the base curve is never compounded. */
    fun dragTo(world: Vec2) {
        val base = dragBase ?: return
        val origin = dragOrigin ?: return
        val primary = dragPoint ?: return
        var dx = world.x - origin.x
        var dy = world.y - origin.y

        val handle = dragHandle
        if (handle != null) {
            weldSnapAt = null
            val basePoint = base.points[primary]
            val start = if (handle == 0) basePoint.left else basePoint.right
            val target = snap(Vec2(start.x + dx, start.y + dy))
            val points = base.points.toMutableList()
            points[primary] = handleDrag(basePoint, handle, target)
            data = CurveEvaluator.resolved(base.copy(points = points))
            return
        }

        if (snapToGrid) {
            val target = snap(Vec2(base.points[primary].position.x + dx, base.points[primary].position.y + dy))
            dx = target.x - base.points[primary].position.x
            dy = target.y - base.points[primary].position.y
        }

        val center = base.points[primary].position
        val points = base.points.toMutableList()
        val welded = dragWeldId
        for (i in base.points.indices) {
            val p = base.points[i]
            var weight = when {
                i in selected -> 1f
                proportional -> {
                    val distance = (p.position - center).length()
                    if (distance >= proportionalRadius) {
                        0f
                    } else {
                        val t = 1f - distance / proportionalRadius
                        t * t * (3f - 2f * t)
                    }
                }
                else -> 0f
            }
            // Anchors sharing a weld move as one point, even inside one curve.
            if (welded != null && i != primary && p.weldId == welded) weight = 1f
            if (weight <= 0f) continue
            val move = Vec2(dx * weight, dy * weight)
            points[i] = p.copy(
                position = p.position + move,
                left = p.left + move,
                right = p.right + move,
            )
        }

        // Live endpoint snap: a free end that comes within tolerance of an
        // anchor on another curve (or of the curve's own opposite free end)
        // sticks to that position. Commit resolves and records the weld.
        val movedPrimary = points[primary].position
        val isEndpoint = primary == 0 || primary == base.points.size - 1
        var snapAt: Vec2? = null
        if (selected.size <= 1 && !base.cyclic && base.points.size >= 2 &&
            isEndpoint && weldTolerance > 0f
        ) {
            var bestD = weldTolerance * weldTolerance
            var best: Vec2? = null
            if (base.points.size >= 3) {
                val other = if (primary == base.points.size - 1) {
                    base.points.first().position
                } else {
                    base.points.last().position
                }
                val ddx = movedPrimary.x - other.x
                val ddy = movedPrimary.y - other.y
                val d = ddx * ddx + ddy * ddy
                if (d <= bestD) {
                    bestD = d
                    best = other
                }
            }
            for (target in weldTargets) {
                if (welded != null && target.weldId == welded) continue
                val ddx = movedPrimary.x - target.position.x
                val ddy = movedPrimary.y - target.position.y
                val d = ddx * ddx + ddy * ddy
                if (d <= bestD) {
                    bestD = d
                    best = target.position
                }
            }
            if (best != null) {
                snapAt = best
                val sdx = best.x - movedPrimary.x
                val sdy = best.y - movedPrimary.y
                if (abs(sdx) > 1e-6f || abs(sdy) > 1e-6f) {
                    for (i in points.indices) {
                        if (i != primary && !(welded != null && base.points[i].weldId == welded)) continue
                        val p = points[i]
                        points[i] = p.copy(
                            position = Vec2(p.position.x + sdx, p.position.y + sdy),
                            left = Vec2(p.left.x + sdx, p.left.y + sdy),
                            right = Vec2(p.right.x + sdx, p.right.y + sdy),
                        )
                    }
                }
            }
        }
        weldSnapAt = snapAt
        data = CurveEvaluator.resolved(base.copy(points = points))
    }

    /** Ends a drag and records it as one undo step. */
    fun endDrag() {
        val base = dragBase
        dragBase = null
        dragOrigin = null
        dragPoint = null
        dragHandle = null
        dragWeldId = null
        weldSnapAt = null
        if (base != null && base != data) {
            undoStack.addLast(base)
            while (undoStack.size > UNDO_LIMIT) undoStack.removeFirst()
            redoStack.clear()
        }
    }

    /**
     * Applies the handle-type rules to a dragged handle.
     *
     * Grabbing a derived handle (Auto, Auto Clamped, Vector) keeps the point
     * smooth: it becomes Aligned, so the other side follows and the join does
     * not develop a kink.
     */
    private fun handleDrag(point: CurvePoint, handle: Int, target: Vec2): CurvePoint {
        val type = when (point.handleType) {
            HandleType.AUTO, HandleType.AUTO_CLAMPED, HandleType.VECTOR -> HandleType.ALIGNED
            else -> point.handleType
        }
        var updated = when (handle) {
            0 -> point.copy(left = target, handleType = type)
            else -> point.copy(right = target, handleType = type)
        }
        if (type == HandleType.ALIGNED) {
            val other = if (handle == 0) updated.right else updated.left
            val otherLength = (other - updated.position).length()
            val direction = target - updated.position
            if (direction.length() > 1e-4f) {
                val mirrored = updated.position - direction.normalized() * otherLength
                updated = if (handle == 0) updated.copy(right = mirrored) else updated.copy(left = mirrored)
            }
        }
        return updated
    }

    private fun snap(p: Vec2): Vec2 {
        if (!snapToGrid) return p
        val spacing = gridSpacing.coerceAtLeast(1f)
        return Vec2(round(p.x / spacing) * spacing, round(p.y / spacing) * spacing)
    }

    // --------------------------------------------------------------- undo

    fun undo() {
        if (undoStack.isEmpty()) return
        val previous = undoStack.removeLast()
        redoStack.addLast(data)
        data = previous
        sanitizeSelection()
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        val next = redoStack.removeLast()
        undoStack.addLast(data)
        data = next
        sanitizeSelection()
    }

    private fun pushUndo() {
        undoStack.addLast(data)
        while (undoStack.size > UNDO_LIMIT) undoStack.removeFirst()
        redoStack.clear()
    }

    private fun sanitizeSelection() {
        selected = selected.filter { it in data.points.indices }.toSet()
        val active = activeIndex
        if (active == null || active !in data.points.indices) {
            activeIndex = selected.firstOrNull()
        }
        if (activeHandle != null && activeIndex == null) activeHandle = null
    }

    // ---------------------------------------------------------- properties

    fun setKind(kind: CurveKind) {
        pushUndo()
        data = CurveEvaluator.resolved(data.copy(kind = kind))
    }

    fun setResolution(resolution: Int) {
        data = data.copy(resolution = resolution.coerceIn(2, 128))
    }

    fun setOrder(order: Int) {
        data = data.copy(order = order.coerceIn(2, 8))
    }

    fun toggleCyclic() {
        pushUndo()
        data = CurveEvaluator.resolved(data.copy(cyclic = !data.cyclic))
    }

    /**
     * Close action for the Curve tool: makes an open curve cyclic, merging
     * near endpoints first. One undo step; returns false when not applicable.
     */
    fun closeCurve(tolerance: Float): Boolean {
        val closed = StrokeClose.closeCurveData(data, tolerance) ?: return false
        pushUndo()
        data = CurveEvaluator.resolved(closed)
        sanitizeSelection()
        return true
    }

    fun setFill(fill: CurveFill) {
        pushUndo()
        data = data.copy(fill = fill)
    }

    /**
     * Sets the radius of every selected point, or of the active point when the
     * selection is empty. Radius stretches the thickness of the committed
     * stroke; it does not change the curve's shape.
     */
    fun setRadius(value: Float) {
        val targets = when {
            selected.isNotEmpty() -> selected
            activeIndex != null -> setOf(activeIndex!!)
            else -> return
        }
        val radius = value.coerceIn(0f, 8f)
        data = data.copy(
            points = data.points.mapIndexed { index, point ->
                if (index in targets) point.copy(radius = radius) else point
            }
        )
    }

    /** Resets everything for the next curve. */
    fun clear() {
        data = CurveData()
        editingStrokeId = null
        addMode = false
        boxMode = false
        selected = emptySet()
        activeIndex = null
        activeHandle = null
        undoStack.clear()
        redoStack.clear()
        dragBase = null
        dragOrigin = null
        dragPoint = null
        dragHandle = null
        dragWeldId = null
        weldSnapAt = null
        weldTargets = emptyList()
    }

    private companion object {
        const val UNDO_LIMIT = 60
    }
}
