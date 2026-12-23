package com.abhiproooo.cosmos.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.abhiproooo.cosmos.core.CurveEvaluator
import com.abhiproooo.cosmos.core.CurveData
import com.abhiproooo.cosmos.core.CurveFill
import com.abhiproooo.cosmos.core.CurveJoin
import com.abhiproooo.cosmos.core.CurveKind
import com.abhiproooo.cosmos.core.CurvePrimitive
import com.abhiproooo.cosmos.core.CurvePrimitives
import com.abhiproooo.cosmos.core.CurveStroke
import com.abhiproooo.cosmos.core.Document
import com.abhiproooo.cosmos.core.ImageRef
import com.abhiproooo.cosmos.core.FlipMode
import com.abhiproooo.cosmos.core.InterpolationSettings
import com.abhiproooo.cosmos.core.Layer
import com.abhiproooo.cosmos.core.LayerBlendMode
import com.abhiproooo.cosmos.core.LayerCollection
import com.abhiproooo.cosmos.core.LayerGroup
import com.abhiproooo.cosmos.core.LayerMask
import com.abhiproooo.cosmos.core.MAX_LAYER_MASKS
import com.abhiproooo.cosmos.core.Material
import com.abhiproooo.cosmos.core.MaterialSlotObject
import com.abhiproooo.cosmos.core.OnionSkinSettings
import com.abhiproooo.cosmos.core.OpacityKey
import com.abhiproooo.cosmos.core.PointWeld
import com.abhiproooo.cosmos.core.Polygons
import com.abhiproooo.cosmos.core.ProjectFile
import com.abhiproooo.cosmos.core.RegionFill
import com.abhiproooo.cosmos.core.Stroke
import com.abhiproooo.cosmos.core.StrokeClose
import com.abhiproooo.cosmos.core.StrokeMode
import com.abhiproooo.cosmos.core.StrokePoint
import com.abhiproooo.cosmos.core.StrokeSimplifier
import com.abhiproooo.cosmos.core.Vec2
import com.abhiproooo.cosmos.core.Vec3
import com.abhiproooo.cosmos.core.WeldTopology
import com.abhiproooo.cosmos.core.expandedAnchored
import com.abhiproooo.cosmos.core.expandedPoints
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One built-in Draw brush. Selecting it copies these values into the live
 * brush controls; the per-stroke values are then captured on [StrokeSettings].
 */
data class BrushPreset(
    val name: String,
    val size: Float,
    val strength: Float = 1f,
    val roughness: Float = 0f,
    val bleed: Float = 0f,
)

/**
 * Which objects the Materials tab lists. [All] keeps the flat shared-material
 * list; [Uncollected] and [Collection] show a derived roll-up grouped by
 * object (each collection view includes its nested child collections).
 */
sealed interface MaterialScope {
    data object All : MaterialScope
    data object Uncollected : MaterialScope
    data class Collection(val id: Long) : MaterialScope
}

/**
 * Holds the document plus editor state (active tool, material, frame, panels).
 *
 * [revision] is bumped on every document change so Compose can observe the
 * otherwise immutable document without diffing it.
 */
class EditorState {

    var document by mutableStateOf(Document())
        private set

    /** Name shown in the header and used by Save. */
    var projectName by mutableStateOf("Untitled")
        private set

    /** Gallery file this session belongs to, or null for a new unsaved project. */
    var projectId by mutableStateOf<String?>(null)
        private set

    /**
     * The document snapshot last written to storage. Pointer comparison works
     * because Document is immutable: undo back to the saved snapshot is clean.
     */
    private var savedDocument by mutableStateOf<Document?>(document)

    val isDirty: Boolean
        get() = document !== savedDocument

    /** Live state of the Curve tool (points, handles, its own undo). */
    val curve = CurveEditor()

    /**
     * World distance within which free ends snap and crossings weld. The
     * canvas keeps this screen-consistent by dividing a dp distance by zoom.
     */
    var curveWeldTolerance by mutableFloatStateOf(16f)
        private set

    /**
     * Tighter world distance for plain-stroke point welding. 10 dp instead of
     * the curve snap's 16 dp keeps drag-to-weld deliberate on a touch screen.
     */
    var pointWeldTolerance by mutableFloatStateOf(10f)
        private set

    fun updateCurveWeldTolerance(tolerance: Float) {
        val t = tolerance.coerceAtLeast(0.01f)
        curveWeldTolerance = t
        pointWeldTolerance = t * (10f / 16f)
        curve.updateWeldTolerance(t)
    }

    /** Viewport centre in world units; curve primitives are inserted here. */
    var viewCenterWorld by mutableStateOf(Vec2.ZERO)

    var revision by mutableIntStateOf(0)
        private set

    var activeLayerId by mutableLongStateOf(1L)
        private set

    var activeTool by mutableStateOf(Tool.BRUSH)
        private set

    var editMode by mutableStateOf(false)
        private set

    var activeSelectTool by mutableStateOf(Tool.SELECT_TWEAK)

    var activeShapeTool by mutableStateOf(Tool.SHAPE_BOX)

    var activeMaterialId by mutableLongStateOf(1L)
        private set

    /** Materials-tab view: flat list or a collection's derived object roll-up. */
    var materialScope by mutableStateOf<MaterialScope>(MaterialScope.All)
        private set

    var activeBrushName by mutableStateOf("Pencil")
        private set

    /** Stroke width in world units (px at zoom 1). */
    var brushSize by mutableFloatStateOf(6f)

    /** 0..1 alpha multiplier for new strokes. */
    var brushStrength by mutableFloatStateOf(1f)

    /** 0..1 irregular width along the stroke (bleeding ink pen roughness). */
    var brushRoughness by mutableFloatStateOf(0f)

    /** 0..1 feathered ink spill outside the stroke core. */
    var brushBleed by mutableFloatStateOf(0f)

    var pressureEnabled by mutableStateOf(true)

    /** Which part of the material the brush affects when drawing: Stroke / Fill / Both. */
    var strokeMode by mutableStateOf(StrokeMode.BOTH)

    /** Toggle to stabilize stroke while drawing, reducing jitter from finger/stylus input. */
    var stabilizeStroke by mutableStateOf(false)

    /** Minimum distance (world units) from the last stabilized point before the stroke continues. */
    var stabilizeRadius by mutableFloatStateOf(10f)

    /** Smooth factor 0..1. Higher = smoother stroke but more "pulling" sensation. */
    var stabilizeFactor by mutableFloatStateOf(0.5f)

    var selectedStrokeIds by mutableStateOf<Set<Long>>(emptySet())
        private set

    var currentFrame by mutableIntStateOf(1)

    var startFrame by mutableIntStateOf(1)
    var endFrame by mutableIntStateOf(250)
    var playing by mutableStateOf(false)

    var propertiesTab by mutableStateOf(PropertiesTab.LAYER)
    var propertiesVisible by mutableStateOf(true)
    var propertiesWidthDp by mutableFloatStateOf(268f)
    var canvasBackground by mutableStateOf(CanvasBackground.BLACK)
    var timelineHeightDp by mutableFloatStateOf(58f)
    var fullCanvas by mutableStateOf(false)
    var cursorWorld by mutableStateOf<Vec2?>(null)
    var notice by mutableStateOf<String?>(null)

    /** Live screen-space marquee for selection and the trim/carver lasso. */
    var marquee by mutableStateOf<List<Vec2>?>(null)
    var marqueeClosed by mutableStateOf(false)

    // ------------------------------------------------------- tool settings

    /** Trim: finish the cut with flat caps instead of the brush's round caps. */
    var trimFlatCaps by mutableStateOf(false)

    /** Trim: how far past the lasso edge to look for another stroke, in world units. */
    var trimThreshold by mutableFloatStateOf(12f)

    /** Snap constraint for shape and polyline tools. */
    var shapeSnap by mutableStateOf(ShapeSnap.OFF)

    /** Carver: restrict carving to the active layer, like the tool's Active Layer option. */
    var carverActiveLayerOnly by mutableStateOf(true)

    /** Fill: bridges breaks up to this distance (world units) in open outlines. */
    var fillGap by mutableFloatStateOf(0f)

    /** Outline of the region a Fill release would create, for the live overlay. */
    var fillPreview by mutableStateOf<List<Vec2>?>(null)
        private set

    var interpolateAllLayers by mutableStateOf(false)
    var interpolateOnlySelected by mutableStateOf(false)
    var interpolateExcludeBreakdowns by mutableStateOf(true)
    var interpolateFlipMode by mutableStateOf(FlipMode.AUTO)
    var interpolateSmooth by mutableStateOf(false)
    var interpolateIterations by mutableIntStateOf(2)

    private var _interpolationFactor = 0f
    /** Interpolation factor 0 (previous key) .. 1 (next key), set while dragging. */
    val interpolationFactor: Float get() = _interpolationFactor

    var interpolating by mutableStateOf(false)
        private set

    /** Non-destructive preview of the drawing being interpolated. */
    var previewDocument by mutableStateOf<Document?>(null)
        private set

    private var hiddenCache: Document? = null
    private var hiddenCacheSource: Document? = null
    private var hiddenCacheStroke: Long? = null

    /** What the viewport and renderer should show right now. */
    val displayDocument: Document
        get() {
            previewDocument?.let { return it }
            // While a committed curve is open, the live preview is its only
            // visible copy. Keeping the old stroke on screen would leave a
            // ghost behind every anchor drag (the "onion skin" effect).
            val editing = curve.editingStrokeId
            if (activeTool == Tool.SHAPE_CURVE && editing != null && curve.hasCurve) {
                val source = document
                val cached = hiddenCache
                if (cached != null && hiddenCacheSource === source && hiddenCacheStroke == editing) {
                    return cached
                }
                // The viewport asks for this every frame, so the hidden-stroke
                // copy is cached per document snapshot and edited stroke id.
                val hidden = source.withoutStroke(editing)
                hiddenCache = hidden
                hiddenCacheSource = source
                hiddenCacheStroke = editing
                return hidden
            }
            hiddenCache = null
            hiddenCacheSource = null
            hiddenCacheStroke = null
            return document
        }

    private val undoStack = ArrayDeque<Document>()
    private val redoStack = ArrayDeque<Document>()
    private var nextStrokeId = 1L
    private var nextLayerId = 2L
    private var nextMaterialId = 5L

    private data class InterpolationPlan(
        val layerId: Long,
        val from: List<Stroke>,
        val to: List<Stroke>,
        val fromFrame: Int,
        val toFrame: Int,
    )

    private var interpolationPlan: List<InterpolationPlan> = emptyList()
    private var tweakBase: Document? = null
    private var tweakOrigin: Vec2? = null

    // ------------------------------------------------------- point editing

    /** The stroke whose path is open for point/segment editing, or null when none. */
    var editStrokeId by mutableStateOf<Long?>(null)
        private set

    /** Blender's Edit Mode selection granularity: Points, Strokes or Segments. */
    var editSelectMode by mutableStateOf(EditSelectMode.POINTS)
        private set

    /** The point that started the current drag, or null when only selecting. */
    var editPointIndex by mutableStateOf<Int?>(null)
        private set

    /** Points picked inside the open path. Dragging moves all of them. */
    var editSelectedPoints by mutableStateOf<Set<Int>>(emptySet())
        private set

    /** Segments picked in Segment select mode, as indices of their first anchor. */
    var editSelectedSegments by mutableStateOf<Set<Int>>(emptySet())
        private set

    /** When on, taps on the open path insert new points. */
    var editAddPointMode by mutableStateOf(false)
        private set

    /** World position of the point the dragged point would weld to, if any. */
    var pointWeldAt by mutableStateOf<Vec2?>(null)
        private set

    private var pointEditBase: Document? = null
    private var editOrigin: Vec2? = null
    private var pointEditWasSelected = false

    /** The stroke currently open for point editing, or null. */
    fun editStroke(): Stroke? {
        val strokeId = editStrokeId ?: return null
        val layer = activeLayer() ?: return null
        return strokesOf(layer).firstOrNull { it.id == strokeId }
    }

    /**
     * Switches Edit Mode between Point, Stroke and Segment selection. Existing
     * geometry is carried over when it can be: an open point-edited stroke
     * becomes the selected stroke, and one selected stroke opens for point or
     * segment editing.
     */
    fun selectEditMode(mode: EditSelectMode) {
        if (editSelectMode == mode) return
        editSelectMode = mode
        editPointIndex = null
        editOrigin = null
        pointEditBase = null
        pointWeldAt = null
        editAddPointMode = false
        when (mode) {
            EditSelectMode.STROKES -> {
                val openId = editStrokeId
                editStrokeId = null
                editSelectedPoints = emptySet()
                editSelectedSegments = emptySet()
                if (openId != null) selectedStrokeIds = setOf(openId)
                notice = "Stroke select · tap a stroke to select it · drag moves selected strokes"
            }
            EditSelectMode.POINTS, EditSelectMode.SEGMENTS -> {
                val single = selectedStrokeIds.singleOrNull()
                selectedStrokeIds = emptySet()
                if (single != null && editStrokeId == null) {
                    beginStrokeEdit(single)
                }
                editSelectedPoints = emptySet()
                editSelectedSegments = emptySet()
                if (activeTool.isSelect && (single == null || editStrokeId != null)) {
                    notice = if (mode == EditSelectMode.POINTS) {
                        "Point select · tap points to pick · drag moves picked points"
                    } else {
                        "Segment select · tap a segment to pick its two endpoints · drag moves them"
                    }
                }
            }
        }
    }

    /** True while a point or segment drag owns the current document snapshot. */
    fun isPointDragActive(): Boolean = pointEditBase != null

    /** True when any editable point or segment is picked in Edit Mode. */
    fun hasEditSelection(): Boolean =
        editStrokeId != null || selectedStrokeIds.isNotEmpty() || editSelectedPoints.isNotEmpty() ||
            editSelectedSegments.isNotEmpty()

    /**
     * Opens [strokeId] for point editing and shows every control point on it.
     * Dense legacy freehand strokes are simplified once on first open; closed
     * primitives, polylines and curve-backed strokes are left untouched.
     */
    fun beginStrokeEdit(strokeId: Long): Boolean {
        val layer = activeLayer() ?: return false
        if (layerLocked(layer)) {
            notice = "Layer is locked"
            return false
        }
        if (layer.isReference) {
            notice = "Reference layer — draw on a drawing layer"
            return false
        }
        var stroke = strokesOf(layer).firstOrNull { it.id == strokeId } ?: return false
        if (stroke.curve != null) {
            // A curve is edited as a curve, never as its sampled points.
            if (curve.hasCurve) commitCurve()
            if (!curve.load(stroke)) return false
            refreshCurveWeldTargets()
            selectTool(Tool.SHAPE_CURVE)
            notice = "Editing curve · Done saves, X discards"
            return true
        }
        var simplified = false
        if (shouldAutoSimplifyLegacy(stroke)) {
            val compact = StrokeSimplifier.simplify(
                stroke,
                legacySimplifyTolerance(stroke.settings.width),
            )
            if (compact.smooth || compact.points.size < stroke.points.size) {
                val replacement = compact.copy(id = stroke.id)
                mutate { doc ->
                    doc.editDrawing(layer.id, currentFrame) { list ->
                        list.map { if (it.id == stroke.id) replacement else it }
                    }
                }
                stroke = replacement
                simplified = true
            }
        }
        if (stroke.points.size < 2) return false
        editStrokeId = strokeId
        editPointIndex = null
        editSelectedPoints = emptySet()
        editSelectedSegments = emptySet()
        editAddPointMode = false
        pointEditBase = null
        editOrigin = null
        pointEditWasSelected = false
        pointWeldAt = null
        val modeHint = when (editSelectMode) {
            EditSelectMode.STROKES -> "Tap a stroke to select it · drag moves selected strokes"
            EditSelectMode.SEGMENTS -> "Tap a segment to pick its two endpoints · drag moves them"
            EditSelectMode.POINTS -> "Tap points to pick more · drag moves the picked points · Weld merges them"
        }
        notice = if (simplified) {
            "Simplified to ${stroke.points.size} points · $modeHint"
        } else {
            modeHint
        }
        return true
    }

    /** Dense open plain strokes are simplified automatically the first time they are edited. */
    private fun shouldAutoSimplifyLegacy(stroke: Stroke): Boolean {
        if (stroke.curve != null || stroke.fillOnly || stroke.closed || stroke.smooth) return false
        val pts = stroke.points
        if (pts.size <= 6) return false
        // A sparse polyline has long straight spans; freehand input is densely sampled.
        val spacing = maxOf(5f, stroke.settings.width * 1.2f)
        val spacingSq = spacing * spacing
        var closePairs = 0
        for (i in 1 until pts.size) {
            val a = pts[i - 1].position
            val b = pts[i].position
            val dx = b.x - a.x
            val dy = b.y - a.y
            if (dx * dx + dy * dy <= spacingSq) closePairs++
        }
        return closePairs * 4 >= (pts.size - 1) * 3
    }

    private fun legacySimplifyTolerance(width: Float): Float =
        maxOf(width * 0.35f, 2.5f)

    /**
     * Grabs point [pointIndex] of [strokeId] for a drag. Grabbing a point on
     * another stroke switches the open path first; tapping another point adds
     * it to the pick, so several picked points can be welded or dragged
     * together. None clears the pick.
     */
    fun beginPointEdit(strokeId: Long, pointIndex: Int, origin: Vec2): Boolean {
        val layer = activeLayer() ?: return false
        if (strokesOf(layer).firstOrNull { it.id == strokeId }?.curve != null) return false
        val alreadyOpen = editStrokeId == strokeId
        if (!alreadyOpen && !beginStrokeEdit(strokeId)) return false
        val stroke = editStroke() ?: return false
        // Opening may have simplified a dense legacy stroke, changing indices;
        // pick the nearest control point to the finger when that happened.
        val targetIndex = if (!alreadyOpen || pointIndex !in stroke.points.indices) {
            nearestPointIndex(stroke, origin) ?: return false
        } else {
            pointIndex
        }
        pointEditWasSelected = targetIndex in editSelectedPoints
        if (editSelectedPoints.isEmpty()) {
            editSelectedPoints = setOf(targetIndex)
        }
        editSelectedSegments = emptySet()
        editPointIndex = targetIndex
        editOrigin = origin
        pointEditBase = document
        pointWeldAt = null
        return true
    }

    private fun nearestPointIndex(stroke: Stroke, world: Vec2): Int? {
        var best = -1
        var bestDist = Float.MAX_VALUE
        for (i in stroke.points.indices) {
            val p = stroke.points[i].position
            val dx = p.x - world.x
            val dy = p.y - world.y
            val d = dx * dx + dy * dy
            if (d < bestDist) {
                bestDist = d
                best = i
            }
        }
        return if (best >= 0) best else null
    }

    /** Number of selectable segments on a stroke (closed rings include the seam). */
    private fun segmentCount(stroke: Stroke): Int {
        val n = stroke.points.size
        if (n < 2) return 0
        if (!stroke.closed) return n - 1
        val unique = if (n > 2 && samePoint2D(stroke.points.first(), stroke.points.last())) n - 1 else n
        return unique
    }

    private fun segmentEndpoints(stroke: Stroke, segment: Int): Pair<Int, Int> {
        val count = segmentCount(stroke)
        if (segment !in 0 until count) return 0 to 0
        if (!stroke.closed) return segment to segment + 1
        val n = stroke.points.size
        val unique = if (n > 2 && samePoint2D(stroke.points.first(), stroke.points.last())) n - 1 else n
        return segment to (segment + 1) % unique
    }

    private fun samePoint2D(a: StrokePoint, b: StrokePoint): Boolean {
        val dx = a.position.x - b.position.x
        val dy = a.position.y - b.position.y
        return dx * dx + dy * dy <= 1e-6f
    }

    /**
     * Picks segment [segmentIndex] of [strokeId] for selection and dragging.
     * The two adjacent points become the pick, so dragging moves the whole
     * segment. If the path was just opened, [origin] locates the segment after
     * any automatic simplification.
     */
    fun beginSegmentEdit(strokeId: Long, segmentIndex: Int, origin: Vec2): Boolean {
        val layer = activeLayer() ?: return false
        val source = strokesOf(layer).firstOrNull { it.id == strokeId } ?: return false
        if (source.curve != null) return false
        val opened = editStrokeId != strokeId
        if (opened && !beginStrokeEdit(strokeId)) return false
        val stroke = editStroke() ?: return false
        val seg = if (opened) {
            nearestSegmentIndex(stroke, origin) ?: return false
        } else {
            segmentIndex
        }
        if (seg !in 0 until segmentCount(stroke)) return false
        if (seg !in editSelectedSegments || editSelectMode != EditSelectMode.SEGMENTS) {
            val (a, b) = segmentEndpoints(stroke, seg)
            editSelectedSegments = setOf(seg)
            editSelectedPoints = setOf(a, b)
        }
        editPointIndex = null
        editOrigin = origin
        pointEditBase = document
        pointEditWasSelected = true
        pointWeldAt = null
        notice = "Segment picked · drag moves its two points · Delete removes them"
        return true
    }

    private fun nearestSegmentIndex(stroke: Stroke, world: Vec2): Int? {
        val samples = stroke.expandedAnchored()
        if (samples.size < 2) return null
        val count = segmentCount(stroke)
        if (count <= 0) return null
        val pairs = if (stroke.closed) samples.size else samples.size - 1
        var best: Int? = null
        var bestDist = Float.MAX_VALUE
        for (j in 0 until pairs) {
            val a = samples[j].point.position
            val b = samples[(j + 1) % samples.size].point.position
            val d = segmentDistanceSq(world, a, b)
            if (d < bestDist) {
                val seg = samples[j].anchorSegment
                if (seg in 0 until count) {
                    bestDist = d
                    best = seg
                }
            }
        }
        return best
    }

    /**
     * Nearest plain-stroke segment on the active layer within [radius] of
     * [world], or null. Curve-backed strokes open in the Curve tool instead.
     */
    fun findSegmentAt(world: Vec2, radius: Float): Pair<Long, Int>? {
        val layer = activeLayer() ?: return null
        var bestStroke: Long? = null
        var bestSegment = -1
        var bestDist = Float.MAX_VALUE
        for (stroke in strokesOf(layer).asReversed()) {
            if (stroke.curve != null || stroke.fillOnly) continue
            val count = segmentCount(stroke)
            if (count <= 0) continue
            val samples = stroke.expandedAnchored()
            if (samples.size < 2) continue
            val limit = radius + stroke.settings.width * 0.5f
            val limitSq = limit * limit
            val pairs = if (stroke.closed) samples.size else samples.size - 1
            for (j in 0 until pairs) {
                val a = samples[j].point.position
                val b = samples[(j + 1) % samples.size].point.position
                val d = segmentDistanceSq(world, a, b)
                if (d <= limitSq && d < bestDist) {
                    val seg = samples[j].anchorSegment
                    if (seg in 0 until count) {
                        bestDist = d
                        bestStroke = stroke.id
                        bestSegment = seg
                    }
                }
            }
        }
        return bestStroke?.let { it to bestSegment }
    }

    /** Adds or removes one point from the pick. */
    fun togglePointSelection(index: Int) {
        editSelectedSegments = emptySet()
        editSelectedPoints = if (index in editSelectedPoints) {
            editSelectedPoints - index
        } else {
            editSelectedPoints + index
        }
    }

    /** Picks every point of the open path (Blender's Select All). */
    fun selectAllPoints() {
        val stroke = editStroke() ?: return
        if (editSelectMode == EditSelectMode.SEGMENTS) {
            val count = segmentCount(stroke)
            val segments = (0 until count).toSet()
            val endpoints = LinkedHashSet<Int>()
            for (seg in segments) {
                val (a, b) = segmentEndpoints(stroke, seg)
                endpoints.add(a)
                endpoints.add(b)
            }
            editSelectedSegments = segments
            editSelectedPoints = endpoints
            notice = "${segments.size} segment(s) selected"
        } else {
            editSelectedSegments = emptySet()
            editSelectedPoints = stroke.points.indices.toSet()
        }
    }

    /** Drops the point pick but keeps the path open. */
    fun clearPointSelection() {
        editSelectedPoints = emptySet()
        editSelectedSegments = emptySet()
        editPointIndex = null
    }

    /** Turns insert-by-tap on or off for the open path. */
    fun toggleAddPointMode() {
        editAddPointMode = !editAddPointMode
    }

    /** Moves every picked point by the drag delta, in one undo step. */
    fun dragSelectedPoints(world: Vec2) {
        val base = pointEditBase ?: return
        val origin = editOrigin ?: return
        val strokeId = editStrokeId ?: return
        if (editSelectedPoints.isEmpty()) return

        val dx = world.x - origin.x
        val dy = world.y - origin.y
        if (abs(dx) < 1e-4f && abs(dy) < 1e-4f) return

        val layer = activeLayer() ?: return

        // Always drag from the document captured on press. Reading the live
        // stroke and adding the total delta again applies the movement once per
        // move event, which flings the point across the canvas on a small drag.
        // Plain-stroke weld peers on other strokes move in the same pass.
        val grabbed = editPointIndex
        val picks = if (grabbed != null && grabbed !in editSelectedPoints) {
            editSelectedPoints + grabbed
        } else {
            editSelectedPoints
        }
        document = base.editDrawing(layer.id, currentFrame) { list ->
            PointWeld.translate(list, strokeId, picks, dx, dy)
        }
        revision++
        updatePointWeldCue(strokeId)
    }

    /** Updates the ring cue at the point a drop would weld to, if any. */
    private fun updatePointWeldCue(strokeId: Long) {
        val index = editPointIndex
        val layer = activeLayer()
        if (index == null || layer == null) {
            pointWeldAt = null
            return
        }
        val target = PointWeld.findTarget(
            strokes = strokesOf(layer),
            dragStrokeId = strokeId,
            dragIndex = index,
            tolerance = pointWeldTolerance,
        ) { stroke -> document.material(stroke.materialId)?.locked == true }
        pointWeldAt = target?.let { Vec2(it.position.x, it.position.y) }
    }

    /** Ends the drag but keeps the path open so its points stay visible. */
    fun endPointEdit() {
        val base = pointEditBase ?: return
        val dragged = document !== base
        val sourceStrokeId = editStrokeId
        val sourcePoint = editPointIndex
        pointWeldAt = null
        var weldedNotice: String? = null

        if (dragged && sourceStrokeId != null && sourcePoint != null) {
            val layer = activeLayer()
            if (layer != null && !layerLocked(layer) && !layer.isReference) {
                val locked: (Stroke) -> Boolean = { stroke ->
                    document.material(stroke.materialId)?.locked == true
                }
                val strokes = strokesOf(layer)
                val target = PointWeld.findTarget(
                    strokes = strokes,
                    dragStrokeId = sourceStrokeId,
                    dragIndex = sourcePoint,
                    tolerance = pointWeldTolerance,
                    locked = locked,
                )
                if (target != null) {
                    val result = PointWeld.weld(
                        strokes = strokes,
                        dragStrokeId = sourceStrokeId,
                        dragIndex = sourcePoint,
                        targetStrokeId = target.strokeId,
                        targetPointIndex = target.pointIndex,
                        newWeldId = newStrokeId(),
                        locked = locked,
                    )
                    if (result != null) {
                        document = document.editDrawing(layer.id, currentFrame) { result.strokes }
                        if (result.merged) {
                            if (result.removedStroke) {
                                clearPointEditSelection()
                                weldedNotice = "Welded · point merged; emptied path removed"
                            } else {
                                editSelectedPoints = setOf(result.targetPointIndex)
                                weldedNotice = "Welded · point merged into its neighbour"
                            }
                        } else {
                            editSelectedPoints = setOf(sourcePoint)
                            weldedNotice = "Welded · points now move together"
                        }
                    }
                }
                // A drag that started on an unselected point moves only that
                // point, so the earlier pick is released unless a weld kept it.
                if (!pointEditWasSelected && weldedNotice == null && editStrokeId != null) {
                    editSelectedPoints = setOf(sourcePoint)
                }
            }
        } else if (!dragged && sourcePoint != null && editStrokeId != null) {
            // Tapping an unselected point adds it to the pick; tapping an
            // already picked point removes it, so several points can be chosen
            // and then merged with Weld.
            editSelectedPoints = if (pointEditWasSelected) {
                editSelectedPoints - sourcePoint
            } else {
                editSelectedPoints + sourcePoint
            }
        }
        editPointIndex = null
        editOrigin = null
        pointEditBase = null
        pointEditWasSelected = false
        if (document !== base) pushUndo(base)
        if (weldedNotice != null) notice = weldedNotice
    }

    /** The stroke that Close acts on: the open point edit, or one selected stroke. */
    private fun closeTargetStroke(): Stroke? {
        editStroke()?.let { return it }
        if (selectedStrokeIds.size != 1) return null
        val layer = activeLayer() ?: return null
        val id = selectedStrokeIds.first()
        return strokesOf(layer).firstOrNull { it.id == id }
    }

    /** True when Close would close an open plain stroke, curve stroke or edited curve. */
    fun canCloseOpenStroke(): Boolean {
        val layer = activeLayer() ?: return false
        if (layerLocked(layer) || layer.isReference) return false
        if (curve.hasCurve) {
            return !curve.data.cyclic && curve.data.points.size >= 3
        }
        val stroke = closeTargetStroke() ?: return false
        if (document.material(stroke.materialId)?.locked == true) return false
        return !stroke.closed && (stroke.curve?.cyclic != true) && stroke.points.size >= 3
    }

    /** True when Weld would merge picked points or join selected strokes. */
    fun canWeldSelection(): Boolean {
        val layer = activeLayer() ?: return false
        if (layerLocked(layer) || layer.isReference) return false
        if (editStrokeId != null && editSelectedPoints.size >= 2) {
            val stroke = editStroke() ?: return false
            if (stroke.curve == null && editSelectedPoints.size < stroke.points.size) return true
        }
        if (selectedStrokeIds.size >= 2) {
            val selected = strokesOf(layer).filter { it.id in selectedStrokeIds }
            if (selected.size >= 2 &&
                selected.none { document.material(it.materialId)?.locked == true }
            ) {
                return true
            }
        }
        return false
    }

    /**
     * Closes the open path targeted by the Close action: the curve open in
     * the Curve tool, the point-edited stroke, or the single selected stroke.
     * Near ends merge first; far ends get the closing segment without moving.
     */
    fun closeOpenStroke(): Boolean {
        val layer = activeLayer() ?: return false
        if (layerLocked(layer)) {
            notice = "Layer is locked"
            return false
        }
        if (layer.isReference) {
            notice = "Reference layer — draw on a drawing layer"
            return false
        }
        if (curve.hasCurve) {
            val before = curve.data.points.size
            if (curve.data.cyclic) {
                notice = "Path is already closed"
                return false
            }
            if (before < 3) {
                notice = "Need at least 3 points to close"
                return false
            }
            if (!curve.closeCurve(curveWeldTolerance)) {
                notice = "Could not close this curve"
                return false
            }
            notice = if (curve.data.points.size < before) {
                "Closed the curve · endpoints merged"
            } else {
                "Closed the curve"
            }
            return true
        }
        val stroke = closeTargetStroke()
        if (stroke == null) {
            notice = "Select one open stroke to close"
            return false
        }
        if (document.material(stroke.materialId)?.locked == true) {
            notice = "Stroke is material-locked"
            return false
        }
        if (stroke.closed || stroke.curve?.cyclic == true) {
            notice = "Path is already closed"
            return false
        }
        if (stroke.points.size < 3) {
            notice = "Need at least 3 points to close"
            return false
        }
        val closed = StrokeClose.close(stroke, pointWeldTolerance)
        if (closed == null) {
            notice = "Could not close this path"
            return false
        }
        val closedCurve = closed.curve
        val sourceCurve = stroke.curve
        val mergedEnds = closed.points.size < stroke.points.size ||
            (closedCurve != null && sourceCurve != null &&
                closedCurve.points.size < sourceCurve.points.size)
        mutate { doc ->
            val replaced = doc.editDrawing(layer.id, currentFrame) { list ->
                list.map { if (it.id == stroke.id) closed else it }
            }
            if (closed.curve != null) {
                resolveWeldTopology(replaced, layer.id, currentFrame)
            } else {
                replaced
            }
        }
        refreshCurveWeldTargets()
        if (editStrokeId == stroke.id) {
            editSelectedPoints = editSelectedPoints
                .filter { it in closed.points.indices }
                .toSet()
            editSelectedSegments = emptySet()
            if (editSelectedPoints.isEmpty()) editSelectedPoints = setOf(0)
        } else {
            selectedStrokeIds = setOf(stroke.id)
        }
        notice = if (mergedEnds) {
            "Closed the path · endpoints merged"
        } else {
            "Closed the path"
        }
        return true
    }

    /** One Weld action using the default 24 dp screen-consistent join distance. */
    fun weldSelection(): Boolean = weldSelection(curveWeldTolerance * 1.5f)

    /** One Weld action: picked points merge, two or more selected strokes join. */
    fun weldSelection(tolerance: Float): Boolean {
        if (editStrokeId != null && editSelectedPoints.size >= 2) {
            return weldSelectedPoints()
        }
        if (selectedStrokeIds.size >= 2) {
            return weldSelectedStrokes(tolerance)
        }
        notice = "Pick two or more points, or select two or more strokes, to weld"
        return false
    }

    private fun weldSelectedPoints(): Boolean {
        val layer = activeLayer() ?: return false
        if (layerLocked(layer)) {
            notice = "Layer is locked"
            return false
        }
        if (layer.isReference) {
            notice = "Reference layer — draw on a drawing layer"
            return false
        }
        val stroke = editStroke() ?: return false
        if (stroke.curve != null) {
            notice = "Use the Curve tool to weld curve anchors"
            return false
        }
        if (editSelectedPoints.size < 2) {
            notice = "Pick at least two points to weld"
            return false
        }
        if (editSelectedPoints.size >= stroke.points.size) {
            notice = "Leave at least one point outside the selection"
            return false
        }
        if (document.material(stroke.materialId)?.locked == true) {
            notice = "Stroke is material-locked"
            return false
        }
        val count = editSelectedPoints.size
        val targetIndex = editPointIndex
            ?.takeIf { it in editSelectedPoints }
            ?: editSelectedPoints.min()
        val locked: (Stroke) -> Boolean = { s ->
            document.material(s.materialId)?.locked == true
        }
        val result = PointWeld.mergeSelected(
            strokes = strokesOf(layer),
            strokeId = stroke.id,
            pointIndices = editSelectedPoints,
            targetIndex = targetIndex,
            newWeldId = newStrokeId(),
            locked = locked,
        )
        if (result == null) {
            notice = "Could not weld the picked points"
            return false
        }
        val base = document
        document = document.editDrawing(layer.id, currentFrame) { result.strokes }
        revision++
        if (result.removedStroke) {
            clearPointEditSelection()
            pushUndo(base)
            notice = "Welded points · path removed"
            return true
        }
        editSelectedPoints = setOf(result.targetPointIndex)
        editSelectedSegments = emptySet()
        editPointIndex = result.targetPointIndex
        pointWeldAt = null
        pushUndo(base)
        notice = "Welded $count points into one"
        return true
    }

    /** Inserts a new point at the tap, picking it for the next drag. */
    fun addPointOnSegment(world: Vec2, radius: Float): Boolean {
        val layer = activeLayer() ?: return false
        if (layerLocked(layer)) {
            notice = "Layer is locked"
            return false
        }
        val stroke = editStroke() ?: return false
        val points = stroke.points
        if (points.size < 2) return false

        val radiusSq = radius * radius
        var bestSegment = -1
        var bestT = 0f
        var bestDist = radiusSq
        val segments = if (stroke.closed) points.size else points.size - 1
        for (i in 0 until segments) {
            val a = points[i].position
            val b = points[(i + 1) % points.size].position
            val abx = b.x - a.x
            val aby = b.y - a.y
            val len2 = abx * abx + aby * aby
            val t = if (len2 < 1e-6f) 0f else {
                (((world.x - a.x) * abx + (world.y - a.y) * aby) / len2).coerceIn(0f, 1f)
            }
            val cx = a.x + abx * t
            val cy = a.y + aby * t
            val dx = world.x - cx
            val dy = world.y - cy
            val dist = dx * dx + dy * dy
            if (dist <= bestDist) {
                bestDist = dist
                bestSegment = i
                bestT = t
            }
        }
        if (bestSegment < 0) {
            notice = "Tap on the path to insert a point"
            return false
        }

        val a = points[bestSegment]
        val b = points[(bestSegment + 1) % points.size]
        val inserted = StrokePoint(
            position = Vec3(
                a.position.x + (b.position.x - a.position.x) * bestT,
                a.position.y + (b.position.y - a.position.y) * bestT,
                a.position.z + (b.position.z - a.position.z) * bestT,
            ),
            pressure = a.pressure + (b.pressure - a.pressure) * bestT,
        )
        val insertAt = bestSegment + 1
        val updated = points.toMutableList()
        updated.add(insertAt, inserted)
        mutate { it.editDrawing(layer.id, currentFrame) { list ->
            list.map { s -> if (s.id == stroke.id) s.withPoints(updated) else s }
        } }
        editSelectedPoints = setOf(insertAt)
        editSelectedSegments = emptySet()
        editPointIndex = null
        pointEditBase = null
        editOrigin = null
        return true
    }

    /** Deletes every picked point; drops the stroke when too little is left. */
    fun deleteSelectedPoints() {
        if (editSelectedPoints.isEmpty()) {
            notice = "Pick points to delete"
            return
        }
        val layer = activeLayer() ?: return
        if (layerLocked(layer)) {
            notice = "Layer is locked"
            return
        }
        val stroke = editStroke() ?: return
        val remaining = stroke.points.filterIndexed { index, _ -> index !in editSelectedPoints }
        if (remaining.size < 2) {
            val strokeId = stroke.id
            mutate { it.editDrawing(layer.id, currentFrame) { list ->
                list.filterNot { s -> s.id == strokeId }
            } }
            clearPointEditSelection()
            notice = "Path deleted"
            return
        }
        mutate { it.editDrawing(layer.id, currentFrame) { list ->
            list.map { s -> if (s.id == stroke.id) s.withPoints(remaining) else s }
        } }
        editSelectedPoints = emptySet()
        editSelectedSegments = emptySet()
        editPointIndex = null
        pointEditBase = null
        editOrigin = null
        notice = if (editSelectMode == EditSelectMode.SEGMENTS) "Segment deleted" else "Point deleted"
    }

    /** Drops the open path without touching geometry. */
    fun clearPointEditSelection() {
        editStrokeId = null
        editPointIndex = null
        editSelectedPoints = emptySet()
        editSelectedSegments = emptySet()
        editAddPointMode = false
        editOrigin = null
        pointEditBase = null
        pointEditWasSelected = false
        pointWeldAt = null
    }

    /** Restores the pre-drag document and closes the path. */
    fun cancelPointEdit() {
        val base = pointEditBase
        editStrokeId = null
        editPointIndex = null
        editSelectedPoints = emptySet()
        editSelectedSegments = emptySet()
        editAddPointMode = false
        editOrigin = null
        pointEditBase = null
        pointEditWasSelected = false
        pointWeldAt = null
        if (base != null) {
            document = base
            revision++
        }
    }

    // ------------------------------------------------------- shape tweak

    /**
     * A drag shape kept live after release for adjustment. [points] are the
     * editable handles: opposite corners for box and circle, and the two ends
     * for line.
     */
    data class ShapeTweak(
        val tool: Tool,
        val points: List<Vec2>,
    )

    /** The drag shape being adjusted, or null when none. */
    var shapeTweak by mutableStateOf<ShapeTweak?>(null)
        private set

    /** Index of the handle under the finger, or null. */
    var shapeTweakHandle by mutableStateOf<Int?>(null)
        private set

    /** Starts the post-draw tweak for a just-dragged shape. */
    fun beginShapeTweak(tool: Tool, start: Vec2, end: Vec2): Boolean {
        if (tool != Tool.SHAPE_BOX && tool != Tool.SHAPE_CIRCLE &&
            tool != Tool.SHAPE_LINE
        ) {
            return false
        }
        shapeTweak = ShapeTweak(tool, listOf(start, end))
        shapeTweakHandle = null
        return true
    }

    /** World points of the shape being tweaked, or empty when none. */
    fun shapeTweakPoints(): List<Vec2> {
        val tweak = shapeTweak ?: return emptyList()
        val pts = tweak.points
        return when (tweak.tool) {
            Tool.SHAPE_LINE -> pts
            Tool.SHAPE_BOX -> {
                val a = pts[0]
                val b = pts[1]
                listOf(a, Vec2(b.x, a.y), b, Vec2(a.x, b.y), a)
            }
            Tool.SHAPE_CIRCLE -> {
                val a = pts[0]
                val b = pts[1]
                val cx = (a.x + b.x) * 0.5f
                val cy = (a.y + b.y) * 0.5f
                val rx = abs(b.x - a.x) * 0.5f
                val ry = abs(b.y - a.y) * 0.5f
                val ring = (0 until 40).map { i ->
                    val angle = (i.toFloat() / 40f) * (Math.PI * 2).toFloat()
                    Vec2(cx + cos(angle) * rx, cy + sin(angle) * ry)
                }
                ring + ring.first()
            }
            else -> emptyList()
        }
    }

    /** Box and circle tweaks are closed shapes. */
    fun shapeTweakClosed(): Boolean =
        shapeTweak?.tool == Tool.SHAPE_BOX || shapeTweak?.tool == Tool.SHAPE_CIRCLE

    /** Nearest tweak handle to [world] within [radius], or null. */
    fun shapeHandleAt(world: Vec2, radius: Float): Int? {
        val tweak = shapeTweak ?: return null
        var best: Int? = null
        var bestDist = radius * radius
        tweak.points.forEachIndexed { index, p ->
            val dx = p.x - world.x
            val dy = p.y - world.y
            val d = dx * dx + dy * dy
            if (d <= bestDist) {
                bestDist = d
                best = index
            }
        }
        return best
    }

    /** Grabs a shape handle for dragging; false when the tap missed. */
    fun beginShapeHandleDrag(world: Vec2, radius: Float): Boolean {
        val hit = shapeHandleAt(world, radius) ?: return false
        shapeTweakHandle = hit
        return true
    }

    /** Moves the grabbed handle to [world], reshaping the live preview. */
    fun dragShapeHandle(world: Vec2) {
        val tweak = shapeTweak ?: return
        val index = shapeTweakHandle ?: return
        if (index !in tweak.points.indices) return
        val updated = tweak.points.toMutableList()
        updated[index] = world
        shapeTweak = tweak.copy(points = updated)
    }

    fun endShapeHandleDrag() {
        shapeTweakHandle = null
    }

    /**
     * Commits the tweaked shape as a stroke.
     *
     * Box and line keep their sampled points. Circle is committed as a
     * curve-backed stroke with four control points, so a later Tweak tap
     * reopens the Curve tool instead of exposing the 40 samples the preview
     * uses. The sampled points remain the render cache, exactly as for a curve
     * drawn with the Curve tool.
     */
    fun confirmShapeTweak() {
        val tweak = shapeTweak ?: return
        val handles = tweak.points
        val curveData = when (tweak.tool) {
            Tool.SHAPE_CIRCLE -> {
                val a = handles[0]
                val b = handles[1]
                CurvePrimitives.bezierEllipse(
                    center = Vec2((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f),
                    radiusX = abs(b.x - a.x) * 0.5f,
                    radiusY = abs(b.y - a.y) * 0.5f,
                )
            }
            else -> null
        }
        if (curveData != null) {
            val built = CurveStroke.of(CurveEvaluator.samples(curveData), strokeSettings())
            addStroke(
                Stroke(
                    id = newStrokeId(),
                    points = built.points,
                    settings = built.settings,
                    materialId = activeMaterial()?.id ?: 1L,
                    closed = curveData.isClosed,
                    curve = curveData,
                )
            )
            notice = "Saved · Tweak → tap the shape to edit its curve"
        } else {
            val points = shapeTweakPoints()
            if (points.size >= 2) {
                addStroke(
                    Stroke(
                        id = newStrokeId(),
                        points = points.map { StrokePoint(Vec3(it.x, it.y, 0f), 1f) },
                        settings = strokeSettings(),
                        materialId = activeMaterial()?.id ?: 1L,
                        closed = shapeTweakClosed(),
                    )
                )
                notice = "Saved · Edit Mode → Tweak → tap the stroke to edit its points"
            }
        }
        clearShapeTweak()
    }

    /** Discards the tweaked shape. */
    fun cancelShapeTweak() {
        clearShapeTweak()
    }

    private fun clearShapeTweak() {
        shapeTweak = null
        shapeTweakHandle = null
    }

    // --------------------------------------------------------------- curve

    /** Inserts a curve primitive in the middle of the viewport. */
    fun addCurvePrimitive(primitive: CurvePrimitive) {
        curve.addPrimitive(primitive, viewCenterWorld, PRIMITIVE_RADIUS)
        refreshCurveWeldTargets()
    }

    /** Recomputes the anchors of other curves that live endpoint snap can use. */
    fun refreshCurveWeldTargets() {
        val layer = activeLayer()
        if (layer == null) {
            curve.setWeldContext(emptyList(), curveWeldTolerance)
            return
        }
        val editing = curve.editingStrokeId
        val targets = ArrayList<CurveEditor.WeldTarget>()
        for (stroke in strokesOf(layer)) {
            if (stroke.id == editing) continue
            if (document.material(stroke.materialId)?.locked == true) continue
            val c = stroke.curve ?: continue
            if (stroke.fillOnly || c.kind == CurveKind.NURBS) continue
            for (p in c.points) targets.add(CurveEditor.WeldTarget(p.position, p.weldId))
        }
        curve.setWeldContext(targets, curveWeldTolerance)
    }

    /**
     * Recomputes automatic weld topology on [layerId]'s drawing at [frame].
     * Returns [doc] untouched when there is nothing to weld or split.
     */
    private fun resolveWeldTopology(doc: Document, layerId: Long, frame: Int): Document {
        val layer = doc.layer(layerId) ?: return doc
        val result = WeldTopology.resolve(
            strokes = layer.drawingAt(frame),
            tolerance = curveWeldTolerance,
        ) { stroke -> doc.material(stroke.materialId)?.locked == true }
        if (!result.changed) return doc
        return doc.editDrawing(layerId, frame) { result.strokes }
    }

    /**
     * Before an edited curve is committed, moves peer anchors sharing its weld
     * ids to the edited anchors' committed positions. This is what makes a
     * welded point move every attached curve.
     */
    private fun propagateEditedWelds(
        doc: Document,
        layerId: Long,
        frame: Int,
        editingStrokeId: Long?,
        editedCurve: CurveData,
    ): Document {
        if (editingStrokeId == null) return doc
        val destinations = LinkedHashMap<Long, Vec2>()
        for (p in editedCurve.points) {
            val id = p.weldId ?: continue
            if (id !in destinations) destinations[id] = p.position
        }
        if (destinations.isEmpty()) return doc
        var work = doc
        for ((id, pos) in destinations) {
            val current = work.layer(layerId)?.drawingAt(frame) ?: break
            val placed = WeldTopology.placeWeld(
                strokes = current,
                weldId = id,
                position = pos,
                skipStrokeId = editingStrokeId,
            ) { stroke -> work.material(stroke.materialId)?.locked == true }
            if (placed != current) {
                work = work.editDrawing(layerId, frame) { placed }
            }
        }
        return work
    }

    /**
     * Commits the curve editor into a curve stroke: [curve], its sampled
     * [Stroke.points] cache and the settings that reproduce its thickness are
     * written together as one immutable snapshot. Editing an existing stroke
     * replaces it in place (same id, same layer); a new curve is added to the
     * active layer.
     */
    fun commitCurve() {
        val curveData = curve.data
        val editingId = curve.editingStrokeId
        val sampled = curve.samples()
        val closedLoop = curveData.isClosed && sampled.size >= 2 &&
            (sampled.first().position - sampled.last().position).length() > 1e-3f
        val all = if (closedLoop) sampled + sampled.first() else sampled
        if (all.size >= 2) {
            val stroke = CurveStroke.of(all, strokeSettings())
            val owner = if (editingId == null) {
                null
            } else {
                document.layers.firstOrNull { layer -> strokesOf(layer).any { it.id == editingId } }
            }
            val built = Stroke(
                id = editingId ?: newStrokeId(),
                points = stroke.points,
                settings = stroke.settings,
                materialId = activeMaterial()?.id ?: 1L,
                closed = curveData.isClosed,
                fillOnly = curveData.fill == CurveFill.BACK,
                curve = curveData,
            )
            if (editingId != null && owner != null) {
                if (document.isLayerLocked(owner)) {
                    notice = "Layer is locked"
                } else {
                    mutate { doc ->
                        val propagated = propagateEditedWelds(
                            doc = doc,
                            layerId = owner.id,
                            frame = currentFrame,
                            editingStrokeId = editingId,
                            editedCurve = curveData,
                        )
                        val replaced = propagated.editDrawing(owner.id, currentFrame) { list ->
                            list.map { if (it.id == editingId) built else it }
                        }
                        resolveWeldTopology(replaced, owner.id, currentFrame)
                    }
                    notice = "Curve saved"
                }
            } else {
                addStroke(built)
                notice = "Saved · Tweak → tap the curve to edit it again"
            }
        }
        curve.clear()
    }

    /**
     * Opens a committed curve stroke under [world] in the Curve tool.
     * Returns false when the touch is not on a curve stroke.
     */
    fun openCurveStrokeAt(world: Vec2, radius: Float): Boolean {
        val layer = activeLayer() ?: return false
        if (layerLocked(layer)) return false
        val radiusSq = radius * radius
        val hit = strokesOf(layer).asReversed().firstOrNull { stroke ->
            stroke.curve != null && stroke.points.any { p ->
                val dx = p.position.x - world.x
                val dy = p.position.y - world.y
                dx * dx + dy * dy <= radiusSq
            }
        } ?: return false
        if (curve.hasCurve) commitCurve()
        if (!curve.load(hit)) return false
        refreshCurveWeldTargets()
        selectTool(Tool.SHAPE_CURVE)
        notice = "Editing curve · Done saves, X discards"
        return true
    }

    /** Discards the curve being edited. */
    fun cancelCurve() {
        curve.clear()
    }

    /**
     * One undo context at a time: while a curve is being edited, Undo/Redo
     * drive the curve editor; otherwise they drive the document. This keeps
     * the Edit menu, the header undo and the Curve bar in agreement.
     */
    private val curveUndoContext: Boolean
        get() = activeTool == Tool.SHAPE_CURVE &&
            (curve.hasCurve || curve.canUndo || curve.canRedo)

    val canUndo: Boolean
        get() = if (curveUndoContext) curve.canUndo else undoStack.isNotEmpty()

    val canRedo: Boolean
        get() = if (curveUndoContext) curve.canRedo else redoStack.isNotEmpty()

    val brushes: List<BrushPreset> = listOf(
        BrushPreset("Pencil", size = 6f),
        BrushPreset("Ink", size = 3f),
        BrushPreset("Bleeding Ink", size = 8f, strength = 1f, roughness = 0.6f, bleed = 0.4f),
        BrushPreset("Marker", size = 14f),
    )

    fun activeLayer(): Layer? =
        document.layer(activeLayerId) ?: document.activeLayer

    /** True when the layer or its object-like group is locked. */
    private fun layerLocked(layer: Layer): Boolean = document.isLayerLocked(layer)

    fun activeMaterial(): Material? =
        document.material(activeMaterialId) ?: document.materials.firstOrNull()

    /**
     * Assigns the active material to the selected strokes, or to the stroke
     * open for point editing.
     *
     * Materials are shared data-blocks (the same model Blender uses), so every
     * shape drawn with one material changes together. Giving one shape its own
     * colour means giving it its own material - this is that step.
     */
    fun assignActiveMaterialToSelected(): Boolean {
        val material = activeMaterial() ?: return false
        val layer = activeLayer() ?: return false
        if (layerLocked(layer)) {
            notice = "Layer is locked"
            return false
        }
        if (layer.isReference) {
            notice = "Reference layer - draw on a drawing layer"
            return false
        }
        val targets = selectedStrokeIds + setOfNotNull(editStrokeId)
        if (targets.isEmpty()) {
            notice = "Select strokes first, then assign"
            return false
        }
        val pending = strokesOf(layer).count { it.id in targets && it.materialId != material.id }
        if (pending == 0) {
            notice = "Selection already uses ${material.name}"
            return false
        }
        mutate { doc ->
            doc.editDrawing(layer.id, currentFrame) { list ->
                list.map { s ->
                    if (s.id in targets && s.materialId != material.id) {
                        s.copy(materialId = material.id)
                    } else {
                        s
                    }
                }
            }
        }
        notice = "Assigned ${material.name} to $pending stroke(s)"
        return true
    }

    fun newStrokeId(): Long = nextStrokeId++

    /** Strokes displayed on [layer] at the playhead. */
    fun strokesOf(layer: Layer): List<Stroke> = layer.drawingAt(currentFrame)

    fun activeStrokes(): List<Stroke> = activeLayer()?.let { strokesOf(it) } ?: emptyList()

    fun mutate(block: (Document) -> Document) {
        pushUndo(document)
        document = block(document)
        revision++
    }

    private fun pushUndo(previous: Document) {
        undoStack.addLast(previous)
        while (undoStack.size > 60) undoStack.removeFirst()
        redoStack.clear()
    }

    fun undo() {
        if (curveUndoContext) {
            curve.undo()
            return
        }
        val previous = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(document)
        document = previous
        revision++
        ensureValidRefs()
    }

    fun redo() {
        if (curveUndoContext) {
            curve.redo()
            return
        }
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(document)
        document = next
        revision++
        ensureValidRefs()
    }

    // ---------------------------------------------------------------- tools

    fun selectTool(tool: Tool) {
        if (interpolating) cancelInterpolation()
        if (curve.hasCurve && tool != Tool.SHAPE_CURVE) commitCurve()
        if (tool != Tool.SHAPE_CURVE) curve.addModeOff()
        if (shapeTweak != null && tool != shapeTweak?.tool) confirmShapeTweak()
        if (tool != Tool.SELECT_TWEAK && !(tool.isSelect && editStrokeId != null)) {
            clearPointEditSelection()
        }
        when {
            tool.isSelect -> activeSelectTool = tool
            tool.isShape -> activeShapeTool = tool
        }
        activeTool = tool
        editMode = tool.isSelect
        selectedStrokeIds = emptySet()
        notice = when (tool) {
            Tool.SHAPE_POLYLINE -> "Tap points · tap the first point to close · double-tap to finish"
            Tool.SELECT_TWEAK -> when (editSelectMode) {
                EditSelectMode.POINTS -> "Tap a stroke or point to edit · drag moves picked points"
                EditSelectMode.STROKES -> "Tap a stroke to select it · drag moves selected strokes"
                EditSelectMode.SEGMENTS -> "Tap a segment to pick its two endpoints · drag moves them"
            }
            Tool.SELECT_BOX -> "Drag a box around strokes or points"
            Tool.SELECT_CIRCLE -> "Drag a circle around strokes"
            Tool.SELECT_LASSO -> "Drag a loop around strokes"
            Tool.TRIM -> "Draw a dotted loop over the strokes to trim"
            Tool.CARVER -> "Draw a loop to carve strokes and fills"
            Tool.INTERPOLATE -> "Put the playhead between two drawing keys, then drag left to right"
            else -> null
        }
    }

    fun setEditorMode(edit: Boolean) {
        selectTool(if (edit) activeSelectTool else Tool.BRUSH)
    }

    fun newDocument() {
        cancelInterpolation()
        curve.clear()
        clearShapeTweak()
        clearPointEditSelection()
        resetTransformState()
        tweakBase = null
        tweakOrigin = null
        colorEditBase = null
        mutate { Document() }
        activeLayerId = 1L
        activeMaterialId = 1L
        materialScope = MaterialScope.All
        selectedStrokeIds = emptySet()
        currentFrame = 1
        startFrame = 1
        endFrame = 250
        playing = false
        activeTool = Tool.BRUSH
        editMode = false
        nextStrokeId = 1L
        nextLayerId = 2L
        nextMaterialId = 5L
        projectName = "Untitled"
        projectId = null
        undoStack.clear()
        redoStack.clear()
        savedDocument = document
        revision++
        notice = "New project"
    }

    /** Commits an open curve or shape tweak so Save writes what is on screen. */
    fun commitPendingEdits() {
        cancelInterpolation()
        if (shapeTweak != null) confirmShapeTweak()
        if (curve.hasCurve) commitCurve()
    }

    /** Immutable snapshot for writing a project file without blocking edits. */
    fun projectSnapshot(name: String = projectName, savedAt: Long = System.currentTimeMillis()): ProjectFile =
        ProjectFile(name.trim().take(64).ifEmpty { "Untitled" }, savedAt, document)

    /**
     * Replaces the editor document with a project loaded from storage. Undo,
     * transient edits and selection are cleared; id counters continue past
     * everything in the loaded document so new strokes never collide.
     */
    fun loadProject(project: ProjectFile, id: String?, dirty: Boolean = false) {
        cancelInterpolation()
        curve.clear()
        clearShapeTweak()
        clearPointEditSelection()
        resetTransformState()
        tweakBase = null
        tweakOrigin = null
        colorEditBase = null
        interpolationPlan = emptyList()
        marquee = null
        fillPreview = null
        playing = false
        selectedStrokeIds = emptySet()

        val loaded = project.document
        undoStack.clear()
        redoStack.clear()
        document = loaded
        savedDocument = if (dirty) null else loaded
        projectName = project.name.trim().take(64).ifEmpty { "Untitled" }
        projectId = id

        activeLayerId = loaded.layers.lastOrNull()?.id ?: 1L
        activeMaterialId = loaded.materials.firstOrNull()?.id ?: 1L
        materialScope = MaterialScope.All
        currentFrame = 1
        startFrame = 1
        endFrame = 250
        activeTool = Tool.BRUSH
        editMode = false
        editSelectMode = EditSelectMode.POINTS

        var maxStrokeId = 0L
        var maxWeldId = 0L
        fun scan(stroke: Stroke) {
            if (stroke.id > maxStrokeId) maxStrokeId = stroke.id
            for (p in stroke.points) p.weldId?.let { if (it > maxWeldId) maxWeldId = it }
            for (hole in stroke.holes) {
                for (p in hole) p.weldId?.let { if (it > maxWeldId) maxWeldId = it }
            }
            stroke.curve?.points?.forEach { p ->
                p.weldId?.let { if (it > maxWeldId) maxWeldId = it }
            }
        }
        for (layer in loaded.layers) {
            layer.strokes.forEach(::scan)
            layer.drawings.forEach { key -> key.strokes.forEach(::scan) }
        }
        nextStrokeId = maxOf(maxStrokeId, maxWeldId) + 1L
        nextLayerId = (loaded.layers.maxOfOrNull { it.id } ?: 0L) + 1L
        nextMaterialId = (loaded.materials.maxOfOrNull { it.id } ?: 0L) + 1L
        if (nextLayerId < 2L) nextLayerId = 2L
        if (nextMaterialId < 1L) nextMaterialId = 1L
        revision++
        notice = "Opened $projectName"
    }

    /** Records that a snapshot of [saved] was written under [name]. */
    fun markSaved(name: String, id: String?, saved: Document = document) {
        projectName = name.trim().take(64).ifEmpty { "Untitled" }
        projectId = id
        savedDocument = saved
    }

    fun activateGroupFace(tool: Tool) {
        activeTool = tool
        selectedStrokeIds = emptySet()
    }

    fun setBrush(name: String) {
        activeBrushName = name
        val preset = brushes.firstOrNull { it.name == name } ?: return
        brushSize = preset.size
        brushStrength = preset.strength
        brushRoughness = preset.roughness
        brushBleed = preset.bleed
    }

    fun cycleBrush() {
        val names = brushes.map { it.name }
        val index = names.indexOf(activeBrushName)
        setBrush(names[(index + 1) % names.size])
    }

    // ------------------------------------------------------------ materials

    fun setActiveMaterial(id: Long) {
        if (document.material(id) != null) activeMaterialId = id
    }

    fun cycleMaterial(delta: Int) {
        val list = document.materials
        if (list.isEmpty()) return
        val index = list.indexOfFirst { it.id == activeMaterialId }.coerceAtLeast(0)
        val target = ((index + delta) % list.size + list.size) % list.size
        activeMaterialId = list[target].id
    }

    fun updateActiveMaterial(block: (Material) -> Material) {
        val material = activeMaterial() ?: return
        mutate { it.updateMaterial(material.id, block) }
    }

    private var colorEditBase: Document? = null

    /**
     * Live colour edit (wheel drag): the first change snapshots the document,
     * and [endColorEdit] commits the whole drag as one undo step.
     */
    fun updateActiveMaterialColor(block: (Material) -> Material) {
        val material = activeMaterial() ?: return
        if (colorEditBase == null) colorEditBase = document
        document = document.updateMaterial(material.id, block)
        revision++
    }

    /** Commits a run of [updateActiveMaterialColor] changes as one undo step. */
    fun endColorEdit() {
        val base = colorEditBase ?: return
        colorEditBase = null
        if (document !== base) pushUndo(base)
    }

    fun addMaterial() {
        val base = activeMaterial() ?: return
        val id = nextMaterialId++
        val copy = base.copy(id = id, name = "Material $id")
        mutate { it.addMaterial(copy) }
        activeMaterialId = id
        notice = "Created ${copy.name}"
    }

    fun removeActiveMaterial() {
        val material = activeMaterial() ?: return
        if (document.materials.size <= 1) {
            notice = "A document needs at least one material"
            return
        }
        mutate { it.removeMaterial(material.id) }
        activeMaterialId = document.materials.first().id
    }

    fun moveMaterial(delta: Int) {
        val material = activeMaterial() ?: return
        val list = document.materials.toMutableList()
        val index = list.indexOfFirst { it.id == material.id }
        if (index < 0) return
        val target = (index + delta).coerceIn(0, list.size - 1)
        if (target == index) return
        val moved = list.removeAt(index)
        list.add(target, moved)
        mutate { it.copy(materials = list) }
    }

    // ---------------------------------------------------- object material slots

    /** Changes the Materials-tab view; a missing collection falls back to All. */
    fun chooseMaterialScope(scope: MaterialScope) {
        materialScope = when (scope) {
            MaterialScope.All, MaterialScope.Uncollected -> scope
            is MaterialScope.Collection ->
                if (document.collection(scope.id) != null) scope else MaterialScope.All
        }
    }

    /** Name of the object owning the active layer's slots (its group or itself). */
    fun activeMaterialObjectName(): String {
        val layer = activeLayer() ?: return ""
        return document.groupOf(layer)?.name ?: layer.name
    }

    /** Ordered, valid slots of the active object, including materials used by strokes. */
    fun activeMaterialSlots(): List<Long> =
        activeLayer()?.let { document.effectiveMaterialSlots(it) }.orEmpty()

    /** Selects the layer/object behind a Materials roll-up row. */
    fun selectMaterialObject(target: MaterialSlotObject) {
        val layer = if (target.isGroup) {
            document.layers.firstOrNull { it.groupId == target.id }
        } else {
            document.layer(target.id)
        } ?: return
        selectLayer(layer.id)
    }

    /**
     * Rewrites the active object's stored slots from its effective list. Used
     * materials become explicit entries when a slot is reordered, so moving a
     * palette slot never loses a material the object's strokes still use.
     */
    private fun updateActiveObjectMaterialSlots(transform: (List<Long>) -> List<Long>): Boolean {
        val layer = activeLayer() ?: return false
        val group = document.groupOf(layer)
        val current = document.effectiveMaterialSlots(layer)
        val next = transform(current)
            .filter { document.material(it) != null }
            .distinct()
        val previousStored = if (group != null) group.materialIds else layer.materialIds
        if (next == previousStored) return false
        mutate { doc ->
            if (group != null) {
                doc.copy(
                    layerGroups = doc.layerGroups.map {
                        if (it.id == group.id) it.copy(materialIds = next) else it
                    },
                )
            } else {
                doc.updateLayer(layer.id) { it.copy(materialIds = next) }
            }
        }
        return true
    }

    /** Appends a shared material to the active object's ordered slots. */
    fun addActiveMaterialSlot(materialId: Long): Boolean {
        val material = document.material(materialId) ?: return false
        val layer = activeLayer() ?: return false
        val current = document.effectiveMaterialSlots(layer)
        if (materialId in current) {
            notice = "${material.name} is already in ${activeMaterialObjectName()} slots"
            return false
        }
        val changed = updateActiveObjectMaterialSlots { it + materialId }
        if (changed) notice = "Added ${material.name} to ${activeMaterialObjectName()}"
        return changed
    }

    /** Removes an unused slot from the active object. */
    fun removeActiveMaterialSlot(materialId: Long): Boolean {
        val layer = activeLayer() ?: return false
        val material = document.material(materialId) ?: return false
        val current = document.effectiveMaterialSlots(layer)
        if (materialId !in current) return false
        if (document.objectUsesMaterial(layer, materialId)) {
            notice = "${material.name} is used by strokes — reassign them first"
            return false
        }
        val changed = updateActiveObjectMaterialSlots { ids -> ids.filterNot { it == materialId } }
        if (changed) notice = "Removed ${material.name} slot from ${activeMaterialObjectName()}"
        return changed
    }

    /** Moves a slot up/down in the active object's ordered slot list. */
    fun moveActiveMaterialSlot(materialId: Long, delta: Int): Boolean {
        val layer = activeLayer() ?: return false
        val current = document.effectiveMaterialSlots(layer)
        val index = current.indexOf(materialId)
        if (index < 0) return false
        val target = (index + delta).coerceIn(0, current.lastIndex)
        if (target == index) return false
        val changed = updateActiveObjectMaterialSlots { ids ->
            val moved = ids.toMutableList()
            val item = moved.removeAt(index)
            moved.add(target, item)
            moved
        }
        if (changed) {
            val name = document.material(materialId)?.name ?: "Slot"
            notice = "Moved $name in ${activeMaterialObjectName()}"
        }
        return changed
    }

    /** New strokes inherit the active material's colour and pressure settings. */
    fun strokeSettings(): com.abhiproooo.cosmos.core.StrokeSettings {
        val material = activeMaterial()
        val alpha = brushStrength.coerceIn(0f, 1f)
        return com.abhiproooo.cosmos.core.StrokeSettings(
            width = brushSize,
            colorArgb = material?.strokeColorArgb ?: 0xFF141414.toInt(),
            minPressureScale = if (pressureEnabled) 0.2f else 1f,
            opacity = alpha,
            roughness = brushRoughness.coerceIn(0f, 1f),
            bleed = brushBleed.coerceIn(0f, 1f),
        )
    }

    // --------------------------------------------------------------- layers

    fun selectLayer(id: Long) {
        if (document.layer(id) != null) {
            activeLayerId = id
            selectedStrokeIds = emptySet()
        }
    }

    fun addLayer() {
        val id = nextLayerId++
        val name = "Layer $id"
        mutate { it.addLayer(name, id) }
        activeLayerId = id
    }

    /**
     * Adds a tracing reference below every drawing layer. The layer is not
     * drawable; artwork goes on a normal layer above it.
     */
    fun addImageLayer(
        path: String,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
    ) {
        val id = nextLayerId++
        val name = "Reference $id"
        val ref = ImageRef(path = path, x = x, y = y, width = width, height = height)
        mutate { it.addImageLayer(name, id, ref) }
        notice = "Reference added under your layers — draw on a drawing layer"
    }

    /** Edits the active reference layer's placement or size. */
    fun updateReference(block: (ImageRef) -> ImageRef) {
        val layer = activeLayer() ?: return
        val image = layer.image ?: return
        mutate { it.updateLayer(layer.id) { l -> l.copy(image = block(image)) } }
    }

    fun removeActiveLayer() {
        val layer = activeLayer() ?: return
        if (document.layers.size <= 1) {
            notice = "A document needs at least one layer"
            return
        }
        mutate { it.removeLayer(layer.id) }
        activeLayerId = document.layers.last().id
        selectedStrokeIds = emptySet()
    }

    fun moveActiveLayer(delta: Int) {
        val layer = activeLayer() ?: return
        mutate { it.moveLayer(layer.id, delta) }
    }

    // ---------------------------------------------------------- layer groups

    /** Creates a folder and puts the active layer in it. */
    fun addLayerGroup() {
        val layer = activeLayer() ?: return
        val id = (document.layerGroups.maxOfOrNull { it.id } ?: 0L) + 1L
        val collectionId = document.collectionOf(layer)?.id
        mutate { doc ->
            doc.copy(
                layerGroups = doc.layerGroups +
                    LayerGroup(
                        id = id,
                        name = "Group $id",
                        collectionId = collectionId,
                        materialIds = layer.materialIds,
                    ),
            )
                .updateLayer(layer.id) {
                    it.copy(groupId = id, collectionId = null, materialIds = emptyList())
                }
        }
    }

    /** Deletes a folder; its layers stay and become ungrouped. */
    fun removeLayerGroup(id: Long) {
        mutate { doc ->
            val old = doc.layerGroup(id)
            doc.copy(
                layerGroups = doc.layerGroups.filterNot { it.id == id },
                layers = doc.layers.map {
                    if (it.groupId == id) {
                        it.copy(
                            groupId = null,
                            collectionId = old?.collectionId,
                            materialIds = old?.materialIds ?: it.materialIds,
                        )
                    } else {
                        it
                    }
                },
            )
        }
    }

    fun toggleLayerGroupCollapsed(id: Long) {
        mutate { doc ->
            doc.copy(
                layerGroups = doc.layerGroups.map {
                    if (it.id == id) it.copy(collapsed = !it.collapsed) else it
                },
            )
        }
    }

    /** Hides/shows every layer in a group, like hiding a Grease Pencil object. */
    fun toggleLayerGroupVisible(id: Long) {
        mutate { doc ->
            doc.copy(
                layerGroups = doc.layerGroups.map {
                    if (it.id == id) it.copy(visible = !it.visible) else it
                },
            )
        }
    }

    /** Locks/unlocks every layer in a group for editing. */
    fun toggleLayerGroupLocked(id: Long) {
        mutate { doc ->
            doc.copy(
                layerGroups = doc.layerGroups.map {
                    if (it.id == id) it.copy(locked = !it.locked) else it
                },
            )
        }
    }

    /** The object-like group containing the active layer, if any. */
    fun activeGroup(): LayerGroup? = activeLayer()?.let { document.groupOf(it) }

    fun groupBounds(groupId: Long): Polygons.Bounds? = document.groupBounds(groupId)

    /**
     * One undo step that transforms every stroke of every layer in the active
     * layer's group. The group's own lock blocks it just like a layer lock.
     */
    private fun transformActiveGroup(
        origin: Vec2,
        scaleX: Float = 1f,
        scaleY: Float = 1f,
        rotationDegrees: Float = 0f,
        dx: Float = 0f,
        dy: Float = 0f,
        label: String,
    ): Boolean {
        val group = activeGroup() ?: return false
        if (group.locked) {
            notice = "Group is locked"
            return false
        }
        val next = document.transformGroup(
            groupId = group.id,
            origin = origin,
            scaleX = scaleX,
            scaleY = scaleY,
            rotationDegrees = rotationDegrees,
            dx = dx,
            dy = dy,
        )
        if (next === document) return false
        mutate { next }
        notice = "$label ${group.name}"
        return true
    }

    fun rotateActiveGroup(degrees: Float): Boolean {
        val bounds = activeGroup()?.let { groupBounds(it.id) } ?: return false
        return transformActiveGroup(bounds.center, rotationDegrees = degrees, label = "Rotated")
    }

    fun flipActiveGroup(horizontal: Boolean): Boolean {
        val bounds = activeGroup()?.let { groupBounds(it.id) } ?: return false
        return transformActiveGroup(
            bounds.center,
            scaleX = if (horizontal) -1f else 1f,
            scaleY = if (horizontal) 1f else -1f,
            label = if (horizontal) "Flipped horizontally" else "Flipped vertically",
        )
    }

    /** Moves the group so its content bounds centre lands on ([x], [y]). */
    fun moveActiveGroupTo(x: Float, y: Float): Boolean {
        val bounds = activeGroup()?.let { groupBounds(it.id) } ?: return false
        val center = bounds.center
        return transformActiveGroup(
            origin = center,
            dx = x - center.x,
            dy = y - center.y,
            label = "Moved",
        )
    }

    /** Scales the group around its bounds centre to the requested size. */
    fun resizeActiveGroup(width: Float, height: Float): Boolean {
        val bounds = activeGroup()?.let { groupBounds(it.id) } ?: return false
        val sx = if (bounds.width > 0.001f) (width / bounds.width).coerceIn(0.01f, 100f) else 1f
        val sy = if (bounds.height > 0.001f) (height / bounds.height).coerceIn(0.01f, 100f) else 1f
        return transformActiveGroup(
            origin = bounds.center,
            scaleX = sx,
            scaleY = sy,
            label = "Resized",
        )
    }

    /** Puts the active layer in [groupId], or removes it from its folder. */
    fun setActiveLayerGroup(groupId: Long?) {
        val layer = activeLayer() ?: return
        val oldGroup = document.groupOf(layer)
        val target = groupId?.let { document.layerGroup(it) }
        val nextGroupId = target?.id
        if (oldGroup?.id == nextGroupId) return
        mutate { doc ->
            // Moving a loose layer into an empty group carries its palette over;
            // leaving a group copies that group's shared slots onto the layer.
            val carryIntoGroup = oldGroup == null &&
                target != null &&
                target.materialIds.isEmpty() &&
                layer.materialIds.isNotEmpty()
            val groups = if (carryIntoGroup && target != null) {
                doc.layerGroups.map {
                    if (it.id == target.id) it.copy(materialIds = layer.materialIds) else it
                }
            } else {
                doc.layerGroups
            }
            doc.copy(layerGroups = groups).updateLayer(layer.id) { l ->
                l.copy(
                    groupId = nextGroupId,
                    collectionId = if (nextGroupId == null) {
                        l.collectionId ?: oldGroup?.collectionId
                    } else {
                        null
                    },
                    materialIds = when {
                        nextGroupId == null -> oldGroup?.materialIds ?: l.materialIds
                        else -> emptyList()
                    },
                )
            }
        }
    }

    // ------------------------------------------------------------- collections

    /** The Outliner-style collection containing the active layer/group, if any. */
    fun activeCollection(): LayerCollection? =
        activeLayer()?.let { document.collectionOf(it) }

    /**
     * Creates a collection and moves the active layer (or its object group)
     * into it. [parentId] nests the new collection under another collection.
     */
    fun addCollection(parentId: Long? = null) {
        val layer = activeLayer() ?: return
        val id = (document.collections.maxOfOrNull { it.id } ?: 0L) + 1L
        val parent = parentId?.takeIf { document.collection(it) != null }
        mutate { doc ->
            val group = doc.groupOf(layer)
            val added = doc.copy(
                collections = doc.collections + LayerCollection(
                    id = id,
                    name = "Collection $id",
                    parentId = parent,
                ),
            )
            if (group != null) {
                added.copy(
                    layerGroups = added.layerGroups.map {
                        if (it.id == group.id) it.copy(collectionId = id) else it
                    },
                )
            } else {
                added.updateLayer(layer.id) { it.copy(collectionId = id) }
            }
        }
        notice = "Added Collection $id"
    }

    /**
     * Deletes a collection: its objects move to its parent collection (or out
     * of collections at root), and any child collections are reparented too.
     */
    fun removeCollection(id: Long) {
        val target = document.collection(id) ?: return
        if (materialScope == MaterialScope.Collection(id)) materialScope = MaterialScope.All
        mutate { doc ->
            val parent = target.parentId
            doc.copy(
                collections = doc.collections
                    .filterNot { it.id == id }
                    .map { if (it.parentId == id) it.copy(parentId = parent) else it },
                layerGroups = doc.layerGroups.map {
                    if (it.collectionId == id) it.copy(collectionId = parent) else it
                },
                layers = doc.layers.map {
                    if (it.collectionId == id) it.copy(collectionId = parent) else it
                },
            )
        }
    }

    fun toggleCollectionCollapsed(id: Long) {
        mutate { doc ->
            doc.copy(
                collections = doc.collections.map {
                    if (it.id == id) it.copy(collapsed = !it.collapsed) else it
                },
            )
        }
    }

    fun toggleCollectionVisible(id: Long) {
        mutate { doc ->
            doc.copy(
                collections = doc.collections.map {
                    if (it.id == id) it.copy(visible = !it.visible) else it
                },
            )
        }
    }

    fun toggleCollectionLocked(id: Long) {
        mutate { doc ->
            doc.copy(
                collections = doc.collections.map {
                    if (it.id == id) it.copy(locked = !it.locked) else it
                },
            )
        }
    }

    /** Assigns the active object group (or ungrouped layer) to a collection. */
    fun setActiveLayerCollection(collectionId: Long?) {
        val layer = activeLayer() ?: return
        val validId = collectionId?.takeIf { document.collection(it) != null }
        mutate { doc ->
            val group = doc.groupOf(layer)
            if (group != null) {
                doc.copy(
                    layerGroups = doc.layerGroups.map {
                        if (it.id == group.id) it.copy(collectionId = validId) else it
                    },
                )
            } else {
                doc.updateLayer(layer.id) { it.copy(collectionId = validId) }
            }
        }
    }

    // --------------------------------------------------------------- rename

    fun renameLayer(id: Long, name: String) {
        val clean = name.trim().take(64)
        if (clean.isEmpty() || document.layer(id) == null) return
        if (document.layer(id)?.name == clean) return
        mutate { it.updateLayer(id) { layer -> layer.copy(name = clean) } }
        notice = "Renamed to $clean"
    }

    fun renameLayerGroup(id: Long, name: String) {
        val clean = name.trim().take(64)
        if (clean.isEmpty() || document.layerGroup(id) == null) return
        if (document.layerGroup(id)?.name == clean) return
        mutate { doc ->
            doc.copy(
                layerGroups = doc.layerGroups.map {
                    if (it.id == id) it.copy(name = clean) else it
                },
            )
        }
        notice = "Renamed to $clean"
    }

    fun renameCollection(id: Long, name: String) {
        val clean = name.trim().take(64)
        if (clean.isEmpty() || document.collection(id) == null) return
        if (document.collection(id)?.name == clean) return
        mutate { doc ->
            doc.copy(
                collections = doc.collections.map {
                    if (it.id == id) it.copy(name = clean) else it
                },
            )
        }
        notice = "Renamed to $clean"
    }

    fun renameMaterial(id: Long, name: String) {
        val clean = name.trim().take(64)
        if (clean.isEmpty() || document.material(id) == null) return
        if (document.material(id)?.name == clean) return
        mutate { doc ->
            doc.updateMaterial(id) { it.copy(name = clean) }
        }
        notice = "Renamed to $clean"
    }

    fun setActiveLayerVisible(visible: Boolean) {
        val layer = activeLayer() ?: return
        mutate { it.updateLayer(layer.id) { l -> l.copy(visible = visible) } }
    }

    fun setActiveLayerLocked(locked: Boolean) {
        val layer = activeLayer() ?: return
        mutate { it.updateLayer(layer.id) { l -> l.copy(locked = locked) } }
    }

    fun setActiveLayerOpacity(value: Float) {
        val layer = activeLayer() ?: return
        val v = value.coerceIn(0f, 1f)
        mutate {
            it.updateLayer(layer.id) { l ->
                if (l.opacityKeys.isEmpty()) {
                    l.copy(opacity = v)
                } else {
                    l.copy(
                        opacity = v,
                        opacityKeys = (l.opacityKeys.filterNot { k -> k.frame == currentFrame } +
                            OpacityKey(currentFrame, v)).sortedBy { k -> k.frame },
                    )
                }
            }
        }
    }

    fun setActiveLayerLineOpacity(value: Float) {
        val layer = activeLayer() ?: return
        val v = value.coerceIn(0f, 1f)
        mutate { it.updateLayer(layer.id) { l -> l.copy(lineOpacity = v) } }
    }

    fun setActiveLayerFillOpacity(value: Float) {
        val layer = activeLayer() ?: return
        val v = value.coerceIn(0f, 1f)
        mutate { it.updateLayer(layer.id) { l -> l.copy(fillOpacity = v) } }
    }

    fun setActiveLayerBlend(mode: LayerBlendMode) {
        val layer = activeLayer() ?: return
        mutate { it.updateLayer(layer.id) { l -> l.copy(blendMode = mode) } }
    }

    private fun updateActiveLayerMasks(block: (List<LayerMask>) -> List<LayerMask>) {
        val layer = activeLayer() ?: return
        mutate { it.updateLayer(layer.id) { l -> l.copy(masks = block(l.masks)) } }
    }

    /** Adds [maskLayerId] to the active layer's mask list (no duplicates). */
    fun addLayerMask(maskLayerId: Long) {
        val layer = activeLayer() ?: return
        if (maskLayerId == layer.id) return
        updateActiveLayerMasks { masks ->
            if (masks.any { it.layerId == maskLayerId }) {
                masks
            } else {
                (masks + LayerMask(maskLayerId)).take(MAX_LAYER_MASKS)
            }
        }
    }

    /** Removes [maskLayerId] from the active layer's mask list. */
    fun removeLayerMask(maskLayerId: Long) {
        updateActiveLayerMasks { masks -> masks.filterNot { it.layerId == maskLayerId } }
    }

    /** Flips the Invert flag of one mask entry. */
    fun toggleLayerMaskInvert(maskLayerId: Long) {
        updateActiveLayerMasks { masks ->
            masks.map { if (it.layerId == maskLayerId) it.copy(invert = !it.invert) else it }
        }
    }

    /** Flips the Hide (enabled) flag of one mask entry. */
    fun toggleLayerMaskEnabled(maskLayerId: Long) {
        updateActiveLayerMasks { masks ->
            masks.map { if (it.layerId == maskLayerId) it.copy(enabled = !it.enabled) else it }
        }
    }

    /** Removes every mask from the active layer. */
    fun clearActiveLayerMasks() {
        updateActiveLayerMasks { emptyList() }
    }

    // ------------------------------------------------------------ onion skin

    /** Viewport onion skinning: ghost neighbouring drawing keys. Not saved. */
    var onionSkinEnabled by mutableStateOf(false)

    /** Number of drawing keys ghosted before the current one (0..8). */
    var onionSkinBefore by mutableStateOf(1)

    /** Number of drawing keys ghosted after the current one (0..8). */
    var onionSkinAfter by mutableStateOf(1)

    /** Alpha of the nearest ghost; further ghosts fade by key distance. */
    var onionSkinOpacity by mutableStateOf(0.3f)

    /** Immutable snapshot of the onion-skin controls for the renderer. */
    fun onionSkinSettings(): OnionSkinSettings = OnionSkinSettings(
        enabled = onionSkinEnabled,
        before = onionSkinBefore.coerceIn(0, OnionSkinSettings.MAX_KEYS),
        after = onionSkinAfter.coerceIn(0, OnionSkinSettings.MAX_KEYS),
        opacity = onionSkinOpacity.coerceIn(0f, 1f),
    )

    // --------------------------------------------------------------- strokes

    fun addStroke(stroke: Stroke) {
        val layer = activeLayer() ?: return
        if (layerLocked(layer)) {
            notice = "Layer is locked"
            return
        }
        if (layer.isReference) {
            notice = "Reference layer — draw on a drawing layer"
            return
        }
        if (document.material(stroke.materialId)?.locked == true) {
            notice = "Material is locked"
            return
        }
        mutate { doc ->
            val added = doc.addStroke(stroke, layer.id, currentFrame)
            if (stroke.curve != null) resolveWeldTopology(added, layer.id, currentFrame) else added
        }
    }

    /** Manual Merge by Distance over curve anchors on the active drawing. */
    fun mergeByDistance(): Boolean {
        val layer = activeLayer() ?: return false
        if (layerLocked(layer)) {
            notice = "Layer is locked"
            return false
        }
        if (layer.isReference) {
            notice = "Reference layer — draw on a drawing layer"
            return false
        }
        val result = WeldTopology.mergeByDistance(
            strokes = strokesOf(layer),
            tolerance = curveWeldTolerance,
        ) { stroke -> document.material(stroke.materialId)?.locked == true }
        if (!result.changed) {
            notice = "Nothing within the weld distance to merge"
            return false
        }
        mutate { it.editDrawing(layer.id, currentFrame) { result.strokes } }
        refreshCurveWeldTargets()
        notice = "Merged nearby anchors into ${result.welds} shared weld point(s)"
        return true
    }

    fun clearActiveLayer() {
        val layer = activeLayer() ?: return
        if (layerLocked(layer)) {
            notice = "Layer is locked"
            return
        }
        if (layer.isReference) {
            notice = "Reference layer — draw on a drawing layer"
            return
        }
        mutate { it.clearLayer(layer.id, currentFrame) }
        selectedStrokeIds = emptySet()
    }

    fun deleteSelected() {
        val layer = activeLayer() ?: return
        if (selectedStrokeIds.isEmpty()) return
        if (layerLocked(layer)) {
            notice = "Layer is locked"
            return
        }
        val drawing = layer.drawingAt(currentFrame)
        val ids = selectedStrokeIds.filter { id ->
            val stroke = drawing.firstOrNull { it.id == id }
            val material = stroke?.let { document.material(it.materialId) }
            material?.locked != true
        }.toSet()
        if (ids.isEmpty()) {
            notice = "Selected strokes are material-locked"
            return
        }
        mutate { doc ->
            val removed = doc.removeStrokes(ids, layer.id, currentFrame)
            resolveWeldTopology(removed, layer.id, currentFrame)
        }
        selectedStrokeIds = emptySet()
        notice = "Deleted ${ids.size} stroke(s)"
    }

    /**
     * Welds the selected open strokes end to end into one stroke in a single
     * undo step. Proximity to [tolerance] world units is required for every
     * weld; when the two free ends of the chain also meet they are welded and
     * the result is closed. The result replaces the selection on the active
     * drawing and stays selected, so it can be edited in the Curve tool.
     */
    fun weldSelectedStrokes(tolerance: Float): Boolean {
        val layer = activeLayer() ?: return false
        if (layerLocked(layer)) {
            notice = "Layer is locked"
            return false
        }
        if (layer.isReference) {
            notice = "Reference layer — draw on a drawing layer"
            return false
        }
        if (selectedStrokeIds.size < 2) {
            notice = "Select at least two open strokes to weld"
            return false
        }
        val selected = strokesOf(layer).filter { it.id in selectedStrokeIds }.map { stroke ->
            // Joined outlines stay plain polylines; bake simplified splines
            // to their expanded samples so the join follows what was drawn.
            if (stroke.smooth && stroke.curve == null) {
                stroke.copy(points = stroke.expandedPoints(), smooth = false)
            } else {
                stroke
            }
        }
        if (selected.size < 2) {
            notice = "Select at least two strokes on this drawing"
            return false
        }
        if (selected.any { document.material(it.materialId)?.locked == true }) {
            notice = "Selected strokes are material-locked"
            return false
        }
        val result = CurveJoin.join(selected, tolerance)
        if (!result.ok) {
            notice = when (result.failure) {
                CurveJoin.Failure.CLOSED_STROKE -> "Weld needs open strokes — closed shapes cannot join"
                CurveJoin.Failure.UNSUPPORTED_CURVE -> "Weld supports Bezier curves and paths, not NURBS"
                CurveJoin.Failure.ENDS_TOO_FAR -> "Ends are too far apart to weld — zoom in or move them closer"
                CurveJoin.Failure.TOO_FEW_STROKES -> "Select at least two open strokes to weld"
                CurveJoin.Failure.DEGENERATE -> "A selected stroke has too few points to weld"
                else -> "Could not weld the selected strokes"
            }
            return false
        }
        val joinedId = newStrokeId()
        val joined = Stroke(
            id = joinedId,
            points = result.points,
            settings = result.settings,
            materialId = selected.first().materialId,
            closed = result.closed,
            curve = result.curve,
        )
        val ids = selected.map { it.id }.toSet()
        mutate { doc ->
            val replaced = doc.editDrawing(layer.id, currentFrame) { list ->
                list.filterNot { it.id in ids } + joined
            }
            if (joined.curve != null) {
                resolveWeldTopology(replaced, layer.id, currentFrame)
            } else {
                replaced
            }
        }
        selectedStrokeIds = setOf(joinedId)
        notice = if (result.closed) {
            "Welded ${selected.size} strokes into a closed shape · tap it to edit"
        } else {
            "Welded ${selected.size} strokes into one stroke"
        }
        return true
    }

    fun selectAll() {
        val layer = activeLayer() ?: return
        selectedStrokeIds = strokesOf(layer).map { it.id }.toSet()
        notice = "${selectedStrokeIds.size} stroke(s) selected"
    }

    fun deselectAll() {
        selectedStrokeIds = emptySet()
    }

    /** Point-level erase: removes samples under the eraser and splits the rest. */
    fun eraseAt(world: Vec2, radius: Float) {
        val layer = activeLayer() ?: return
        if (layerLocked(layer)) {
            notice = "Layer is locked"
            return
        }
        if (layer.isReference) {
            notice = "Reference layer — draw on a drawing layer"
            return
        }
        var changed = false
        val rebuilt = ArrayList<Stroke>(strokesOf(layer).size)

        fun emitRun(source: Stroke, run: List<StrokePoint>) {
            if (run.size >= 2) {
                rebuilt.add(
                    source.copy(
                        id = newStrokeId(),
                        points = run,
                        closed = false,
                        curve = null,
                        smooth = false,
                    )
                )
            }
        }

        for (stroke in strokesOf(layer)) {
            val material = document.material(stroke.materialId)
            if (material?.locked == true) {
                rebuilt.add(stroke)
                continue
            }
            val points = stroke.expandedPoints()
            val keep = points.map { p ->
                val dx = p.position.x - world.x
                val dy = p.position.y - world.y
                dx * dx + dy * dy > radius * radius
            }
            if (keep.all { it }) {
                rebuilt.add(stroke)
                continue
            }
            changed = true
            var run = ArrayList<StrokePoint>()
            for (i in points.indices) {
                if (keep[i]) {
                    run.add(points[i])
                } else if (run.isNotEmpty()) {
                    emitRun(stroke, run)
                    run = ArrayList()
                }
            }
            emitRun(stroke, run)
        }

        if (changed) {
            val result = rebuilt.toList()
            mutate { it.editDrawing(layer.id, currentFrame) { result } }
            selectedStrokeIds = selectedStrokeIds.intersect(result.map { it.id }.toSet())
        }
    }

    /**
     * Geometry a Fill tap would create. Shared by [fillAt] and the live
     * preview so both always agree.
     */
    private data class FillTarget(
        val outer: List<StrokePoint>,
        val holes: List<List<StrokePoint>>,
        val insertAt: Int,
    )

    private fun fillTargetAt(world: Vec2): FillTarget? {
        val layer = activeLayer() ?: return null
        val drawing = strokesOf(layer)
        val boundaryHit = drawing.asReversed().firstOrNull { stroke ->
            if (stroke.fillOnly || !stroke.closed || stroke.points.size < 3) return@firstOrNull false
            val outline = stroke.expandedPoints()
            outline.size >= 3 && containsPoint(outline, world)
        }
        if (boundaryHit != null) {
            val outline = boundaryHit.expandedPoints()
            val z = outline.firstOrNull()?.position?.z ?: 0f
            return FillTarget(
                outer = outline.map { p ->
                    StrokePoint(Vec3(p.position.x, p.position.y, z), p.pressure)
                },
                holes = emptyList(),
                insertAt = drawing.indexOf(boundaryHit).coerceAtLeast(0),
            )
        }
        val regions = RegionFill.findRegions(
            strokes = drawing.filterNot { it.fillOnly },
            seed = world,
            precision = 256,
            gap = fillGap,
        )
        val region = regions.firstOrNull { it.outer.size >= 3 && !it.touchesBorder }
            ?: return null
        val z = drawing.firstOrNull()?.points?.firstOrNull()?.position?.z ?: 0f
        return FillTarget(
            outer = region.outer.map { StrokePoint(Vec3(it.x, it.y, z), 1f) },
            holes = region.holes.map { hole ->
                hole.map { StrokePoint(Vec3(it.x, it.y, z), 1f) }
            },
            insertAt = 0,
        )
    }

    /** Outlines the region under the cursor while the Fill tool is held. */
    fun previewFillAt(world: Vec2) {
        fillPreview = fillTargetAt(world)?.outer?.map { it.xy() }
    }

    fun clearFillPreview() {
        fillPreview = null
    }

    /**
     * Fill tool. A tap inside a single closed stroke reuses that outline; a tap
     * inside a region bounded by several strokes rasterises the visible
     * boundary and traces the enclosed region (Blender's pixel solver idea).
     * [fillGap] bridges small breaks so open outlines can fill too.
     */
    fun fillAt(world: Vec2): Boolean {
        val layer = activeLayer() ?: return false
        if (layerLocked(layer)) {
            notice = "Layer is locked"
            return false
        }
        if (layer.isReference) {
            notice = "Reference layer — draw on a drawing layer"
            return false
        }
        val material = activeMaterial() ?: return false
        if (material.locked) {
            notice = "Material is locked"
            return false
        }
        val target = fillTargetAt(world)
        if (target == null) {
            notice = "No closed region under cursor"
            return false
        }
        val drawing = strokesOf(layer)
        val fill = Stroke(
            id = newStrokeId(),
            points = target.outer,
            settings = com.abhiproooo.cosmos.core.StrokeSettings(
                width = 0f,
                colorArgb = material.fillColorArgb,
            ),
            materialId = material.id,
            closed = true,
            fillOnly = true,
            holes = target.holes,
        )
        if (drawing.any { it.fillOnly && it.points == fill.points && it.holes == fill.holes }) {
            notice = "Region already filled"
            return false
        }
        mutate { doc ->
            doc.editDrawing(layer.id, currentFrame) { strokes ->
                val list = strokes.toMutableList()
                if (list.none { it.id == fill.id }) {
                    list.add(target.insertAt.coerceIn(0, list.size), fill)
                }
                list
            }
        }
        notice = "Filled with ${material.name}"
        return true
    }

    /** Eyedropper: adopts the material of the topmost stroke near [world]. */
    fun pickMaterialAt(world: Vec2, radius: Float): Boolean {
        val layer = activeLayer() ?: return false
        val hit = strokesOf(layer).asReversed().firstOrNull { stroke ->
            stroke.expandedPoints().any { p ->
                val dx = p.position.x - world.x
                val dy = p.position.y - world.y
                dx * dx + dy * dy <= radius * radius
            }
        }
        if (hit == null) {
            notice = "No stroke under cursor"
            return false
        }
        activeMaterialId = hit.materialId
        notice = "Picked ${document.material(hit.materialId)?.name ?: "material"}"
        return true
    }

    /**
     * Applies a box, circle or lasso marquee. With a path open for point or
     * segment editing the marquee picks that path's points/segments; otherwise
     * it selects whole strokes as before.
     */
    private fun selectEditGeometryInRegion(
        inside: (Vec3) -> Boolean,
    ): Set<Long>? {
        if (editSelectMode == EditSelectMode.STROKES) return null
        val stroke = editStroke() ?: return null
        val pts = stroke.points
        if (editSelectMode == EditSelectMode.SEGMENTS) {
            val count = segmentCount(stroke)
            val segments = LinkedHashSet<Int>()
            val endpoints = LinkedHashSet<Int>()
            for (seg in 0 until count) {
                val (a, b) = segmentEndpoints(stroke, seg)
                val pa = pts.getOrNull(a)?.position ?: continue
                val pb = pts.getOrNull(b)?.position ?: continue
                val mid = Vec3((pa.x + pb.x) * 0.5f, (pa.y + pb.y) * 0.5f, (pa.z + pb.z) * 0.5f)
                if ((inside(pa) && inside(pb)) || inside(mid)) {
                    segments.add(seg)
                    endpoints.add(a)
                    endpoints.add(b)
                }
            }
            editSelectedSegments = segments
            editSelectedPoints = endpoints
            selectedStrokeIds = if (segments.isEmpty()) emptySet() else setOf(stroke.id)
            notice = "${segments.size} segment(s) selected"
            return selectedStrokeIds
        }
        val picked = pts.indices.filter { inside(pts[it].position) }.toSet()
        editSelectedSegments = emptySet()
        editSelectedPoints = picked
        selectedStrokeIds = if (picked.isEmpty()) emptySet() else setOf(stroke.id)
        notice = "${picked.size} point(s) selected"
        return selectedStrokeIds
    }

    fun selectInBox(a: Vec2, b: Vec2): Set<Long> {
        val layer = activeLayer() ?: return emptySet()
        val minX = minOf(a.x, b.x)
        val maxX = maxOf(a.x, b.x)
        val minY = minOf(a.y, b.y)
        val maxY = maxOf(a.y, b.y)
        selectEditGeometryInRegion { p ->
            p.x in minX..maxX && p.y in minY..maxY
        }?.let { return it }
        val ids = strokesOf(layer).filter { stroke ->
            stroke.expandedPoints().any { it.position.x in minX..maxX && it.position.y in minY..maxY }
        }.map { it.id }.toSet()
        selectedStrokeIds = ids
        editSelectedPoints = emptySet()
        editSelectedSegments = emptySet()
        notice = "${ids.size} stroke(s) selected"
        return ids
    }

    fun selectInCircle(center: Vec2, radius: Float): Set<Long> {
        val layer = activeLayer() ?: return emptySet()
        val r2 = radius * radius
        selectEditGeometryInRegion { p ->
            val dx = p.x - center.x
            val dy = p.y - center.y
            dx * dx + dy * dy <= r2
        }?.let { return it }
        val ids = strokesOf(layer).filter { stroke ->
            stroke.expandedPoints().any { p ->
                val dx = p.position.x - center.x
                val dy = p.position.y - center.y
                dx * dx + dy * dy <= r2
            }
        }.map { it.id }.toSet()
        selectedStrokeIds = ids
        editSelectedPoints = emptySet()
        editSelectedSegments = emptySet()
        notice = "${ids.size} stroke(s) selected"
        return ids
    }

    fun selectInPolygon(polygon: List<Vec2>): Set<Long> {
        val layer = activeLayer() ?: return emptySet()
        if (polygon.size < 3) return emptySet()
        selectEditGeometryInRegion { p -> pointInPolygon(polygon, p.x, p.y) }?.let { return it }
        val ids = strokesOf(layer).filter { stroke ->
            stroke.expandedPoints().any { p -> pointInPolygon(polygon, p.position.x, p.position.y) }
        }.map { it.id }.toSet()
        selectedStrokeIds = ids
        editSelectedPoints = emptySet()
        editSelectedSegments = emptySet()
        notice = "${ids.size} stroke(s) selected"
        return ids
    }

    /** Nearest path point across the active layer, or null if none within [radius]. */
    fun findPointAt(world: Vec2, radius: Float): Pair<Long, Int>? {
        val layer = activeLayer() ?: return null
        var best: Pair<Long, Int>? = null
        var bestDist = radius * radius
        for (stroke in strokesOf(layer).asReversed()) {
            for (i in stroke.points.indices) {
                val p = stroke.points[i]
                val dx = p.position.x - world.x
                val dy = p.position.y - world.y
                val d = dx * dx + dy * dy
                if (d <= bestDist) {
                    bestDist = d
                    best = stroke.id to i
                }
            }
        }
        return best
    }

    /** Nearest path outline across the active layer, or null if none within [radius]. */
    fun findStrokeAt(world: Vec2, radius: Float): Long? {
        val layer = activeLayer() ?: return null
        var best: Long? = null
        var bestDist = Float.MAX_VALUE
        for (stroke in strokesOf(layer).asReversed()) {
            val limit = radius + stroke.settings.width * 0.5f
            val limitSq = limit * limit
            var distSq = Float.MAX_VALUE
            val points = stroke.expandedPoints()
            if (points.size == 1) {
                val dx = points[0].position.x - world.x
                val dy = points[0].position.y - world.y
                distSq = dx * dx + dy * dy
            } else {
                val segments = if (stroke.closed) points.size else points.size - 1
                for (i in 0 until segments) {
                    val a = points[i].position
                    val b = points[(i + 1) % points.size].position
                    val d = segmentDistanceSq(world, a, b)
                    if (d < distSq) distSq = d
                }
            }
            if (distSq <= limitSq && distSq < bestDist) {
                bestDist = distSq
                best = stroke.id
            }
        }
        return best
    }

    /** Squared distance from [p] to the segment a-b. */
    private fun segmentDistanceSq(p: Vec2, a: Vec3, b: Vec3): Float {
        val abx = b.x - a.x
        val aby = b.y - a.y
        val len2 = abx * abx + aby * aby
        val t = if (len2 < 1e-6f) 0f else {
            (((p.x - a.x) * abx + (p.y - a.y) * aby) / len2).coerceIn(0f, 1f)
        }
        val dx = p.x - (a.x + abx * t)
        val dy = p.y - (a.y + aby * t)
        return dx * dx + dy * dy
    }

    /**
     * Tweak tap in Strokes mode: selects the stroke under the finger and
     * returns true so a drag can move the selection. A tap on empty canvas
     * clears the selection.
     */
    fun tapStrokeForMove(world: Vec2, radius: Float): Boolean {
        val hit = findStrokeAt(world, radius)
        if (hit == null) {
            deselectAll()
            return false
        }
        if (hit !in selectedStrokeIds) {
            selectedStrokeIds = setOf(hit)
        }
        notice = if (selectedStrokeIds.size > 1) {
            "${selectedStrokeIds.size} stroke(s) selected · drag moves them together"
        } else {
            "Stroke selected · drag moves it"
        }
        return true
    }

    fun selectTweakAt(world: Vec2, radius: Float) {
        val layer = activeLayer() ?: return
        var best: Long? = null
        var bestDist = Float.MAX_VALUE
        for (stroke in strokesOf(layer).asReversed()) {
            val limit = radius + stroke.settings.width * 0.5f
            val limitSq = limit * limit
            var distSq = Float.MAX_VALUE
            val points = stroke.expandedPoints()
            if (points.size == 1) {
                val dx = points[0].position.x - world.x
                val dy = points[0].position.y - world.y
                distSq = dx * dx + dy * dy
            } else {
                val segments = if (stroke.closed) points.size else points.size - 1
                for (i in 0 until segments) {
                    val a = points[i].position
                    val b = points[(i + 1) % points.size].position
                    val d = segmentDistanceSq(world, a, b)
                    if (d < distSq) distSq = d
                }
            }
            if (distSq <= limitSq && distSq < bestDist) {
                bestDist = distSq
                best = stroke.id
            }
        }
        selectedStrokeIds = best?.let { setOf(it) } ?: emptySet()
        if (best == null) notice = "Nothing selected"
    }

    // ---------------------------------------------------------- tweak drag

    /** Starts a one-undo-step drag of the selected strokes. */
    fun beginTweakDrag(world: Vec2): Boolean {
        if (selectedStrokeIds.isEmpty()) return false
        val layer = activeLayer() ?: return false
        if (layerLocked(layer)) {
            notice = "Layer is locked"
            return false
        }
        tweakBase = document
        tweakOrigin = world
        return true
    }

    fun dragTweak(world: Vec2) {
        val base = tweakBase ?: return
        val origin = tweakOrigin ?: return
        val dx = world.x - origin.x
        val dy = world.y - origin.y
        if (abs(dx) < 1e-4f && abs(dy) < 1e-4f) return

        // A keyed layer edits the drawing at the playhead; auto-key if needed.
        var keyed = base
        for (layer in base.layers) {
            if (layer.drawings.isNotEmpty() &&
                layer.drawingKeyAt(currentFrame) == null &&
                layer.drawingAt(currentFrame).any { it.id in selectedStrokeIds }
            ) {
                keyed = keyed.insertDrawingKey(layer.id, currentFrame)
            }
        }

        document = keyed.translateStrokesAt(selectedStrokeIds, dx, dy, currentFrame)
        revision++
    }

    fun endTweakDrag() {
        val base = tweakBase ?: return
        tweakBase = null
        tweakOrigin = null
        if (document === base) return
        var next = document
        val layer = activeLayer()
        if (layer != null && !layerLocked(layer) && !layer.isReference) {
            // Whole-stroke drags keep welded anchors together: move peer
            // anchors sharing a weld id with any moved curve, then resolve new
            // crossings/ends in one undo step.
            val destinations = LinkedHashMap<Long, Vec2>()
            for (stroke in strokesOf(layer)) {
                if (stroke.id !in selectedStrokeIds) continue
                val c = stroke.curve ?: continue
                if (stroke.fillOnly || c.kind == CurveKind.NURBS) continue
                for (p in c.points) {
                    val id = p.weldId ?: continue
                    if (id !in destinations) destinations[id] = p.position
                }
            }
            for ((id, pos) in destinations) {
                val current = next.layer(layer.id)?.drawingAt(currentFrame) ?: break
                val placed = WeldTopology.placeWeld(
                    strokes = current,
                    weldId = id,
                    position = pos,
                ) { stroke -> next.material(stroke.materialId)?.locked == true }
                if (placed != current) {
                    next = next.editDrawing(layer.id, currentFrame) { placed }
                }
            }
            next = resolveWeldTopology(next, layer.id, currentFrame)
        }
        pushUndo(base)
        if (next !== document) {
            document = next
            revision++
        }
    }

    // ------------------------------------------------------- transform box

    /** Axis-aligned world bounds of a selection. */
    data class Bounds(val minX: Float, val minY: Float, val maxX: Float, val maxY: Float) {
        val center: Vec2 get() = Vec2((minX + maxX) * 0.5f, (minY + maxY) * 0.5f)
        val width: Float get() = maxX - minX
        val height: Float get() = maxY - minY
        val isEmpty: Boolean get() = maxX < minX || maxY < minY
    }

    /** The part of the transform box a drag started on. */
    enum class TransformHandle { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, ROTATE }

    private var transformBase: Document? = null
    private var transformHandle: TransformHandle? = null
    private var transformAnchor: Vec2? = null
    private var transformStartVector: Vec2? = null

    /** Bounds of the selected strokes' rendered geometry, or null when none. */
    fun selectionBounds(): Bounds? {
        val layer = activeLayer() ?: return null
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (stroke in strokesOf(layer)) {
            if (stroke.id !in selectedStrokeIds) continue
            for (p in stroke.expandedPoints()) {
                if (p.position.x < minX) minX = p.position.x
                if (p.position.y < minY) minY = p.position.y
                if (p.position.x > maxX) maxX = p.position.x
                if (p.position.y > maxY) maxY = p.position.y
            }
        }
        return if (minX > maxX || minY > maxY) null else Bounds(minX, minY, maxX, maxY)
    }

    /**
     * Nearest transform-box handle to [world], or null. [rotateHandle] is the
     * world position of the rotation grip drawn by the overlay.
     */
    fun transformHandleAt(
        world: Vec2,
        radius: Float,
        rotateHandle: Vec2,
    ): TransformHandle? {
        val box = selectionBounds() ?: return null
        val r2 = radius * radius
        fun near(p: Vec2): Boolean {
            val dx = p.x - world.x
            val dy = p.y - world.y
            return dx * dx + dy * dy <= r2
        }
        return when {
            near(rotateHandle) -> TransformHandle.ROTATE
            near(Vec2(box.minX, box.minY)) -> TransformHandle.TOP_LEFT
            near(Vec2(box.maxX, box.minY)) -> TransformHandle.TOP_RIGHT
            near(Vec2(box.minX, box.maxY)) -> TransformHandle.BOTTOM_LEFT
            near(Vec2(box.maxX, box.maxY)) -> TransformHandle.BOTTOM_RIGHT
            else -> null
        }
    }

    fun isTransformActive(): Boolean = transformBase != null

    /**
     * Starts a scale (corner) or rotate (grip) drag of the selected strokes.
     * A corner scales away from the opposite corner; the rotate grip turns
     * around the box centre.
     */
    fun beginTransform(handle: TransformHandle, world: Vec2): Boolean {
        val box = selectionBounds() ?: return false
        val layer = activeLayer() ?: return false
        if (layerLocked(layer) || selectedStrokeIds.isEmpty()) return false
        val anchor = when (handle) {
            TransformHandle.TOP_LEFT -> Vec2(box.maxX, box.maxY)
            TransformHandle.TOP_RIGHT -> Vec2(box.minX, box.maxY)
            TransformHandle.BOTTOM_LEFT -> Vec2(box.maxX, box.minY)
            TransformHandle.BOTTOM_RIGHT -> Vec2(box.minX, box.minY)
            TransformHandle.ROTATE -> box.center
        }
        transformBase = document
        transformHandle = handle
        transformAnchor = anchor
        transformStartVector = Vec2(world.x - anchor.x, world.y - anchor.y)
        return true
    }

    /** Applies the drag's scale/rotation to the selection from the drag's snapshot. */
    fun dragTransform(world: Vec2) {
        val base = transformBase ?: return
        val handle = transformHandle ?: return
        val anchor = transformAnchor ?: return
        val startVec = transformStartVector ?: return
        val layer = activeLayer() ?: return
        val current = Vec2(world.x - anchor.x, world.y - anchor.y)
        var scaleX = 1f
        var scaleY = 1f
        var rotation = 0f
        if (handle == TransformHandle.ROTATE) {
            if (current.length() < 1e-3f || startVec.length() < 1e-3f) return
            val a0 = atan2(startVec.y, startVec.x)
            val a1 = atan2(current.y, current.x)
            rotation = Math.toDegrees((a1 - a0).toDouble()).toFloat()
        } else {
            scaleX = if (abs(startVec.x) < 1e-3f) 1f else current.x / startVec.x
            scaleY = if (abs(startVec.y) < 1e-3f) 1f else current.y / startVec.y
            // Keep the box from flipping through the anchor.
            scaleX = scaleX.coerceIn(0.02f, 50f)
            scaleY = scaleY.coerceIn(0.02f, 50f)
        }
        if (abs(scaleX - 1f) < 1e-4f && abs(scaleY - 1f) < 1e-4f && abs(rotation) < 1e-4f) return
        val ids = selectedStrokeIds
        document = base.editDrawing(layer.id, currentFrame) { list ->
            list.map { s ->
                if (s.id in ids && base.material(s.materialId)?.locked != true) {
                    s.transformed(anchor, scaleX, scaleY, rotation)
                } else {
                    s
                }
            }
        }
        revision++
    }

    /** Commits the transform as one undo step. */
    fun endTransform() {
        val base = transformBase ?: return
        resetTransformState()
        if (document !== base) pushUndo(base)
    }

    /** Restores the pre-drag document and drops the transform. */
    fun cancelTransform() {
        val base = transformBase ?: return
        resetTransformState()
        document = base
        revision++
    }

    private fun resetTransformState() {
        transformBase = null
        transformHandle = null
        transformAnchor = null
        transformStartVector = null
    }

    // ------------------------------------------------------- trim / carver

    /** Trim: deletes points inside the lasso, snapping both cuts to crossings. */
    fun trimAt(lasso: List<Vec2>) {
        val layer = activeLayer() ?: return
        if (layerLocked(layer)) {
            notice = "Layer is locked"
            return
        }
        val ring = Polygons.cleanRing(lasso)
        if (ring.size < 3) return
        val before = strokesOf(layer)
        if (before.isEmpty()) {
            notice = "Nothing to trim"
            return
        }
        val lassoX = FloatArray(ring.size) { ring[it].x }
        val lassoY = FloatArray(ring.size) { ring[it].y }
        val result = NativeLib.trimStrokes(
            strokes = before,
            lassoX = lassoX,
            lassoY = lassoY,
            threshold = trimThreshold.coerceAtLeast(0f),
            flatCaps = trimFlatCaps,
            locked = { document.material(it.materialId)?.locked == true },
        ).map { s -> s.copy(id = newStrokeId(), curve = null, smooth = false) }
        // Fills are separate objects in Cosmos. Drop a fill once its outline
        // has been trimmed, instead of leaving a stale filled shape behind.
        val outlinePoints = result.filterNot { it.fillOnly }.map { it.points }.toSet()
        val cleaned = result.filter { !it.fillOnly || it.points in outlinePoints }
        if (cleaned == before) {
            notice = "Nothing trimmed"
            return
        }
        mutate { it.editDrawing(layer.id, currentFrame) { cleaned } }
        selectedStrokeIds = selectedStrokeIds.intersect(cleaned.map { it.id }.toSet())
        notice = "Trimmed stroke points"
    }

    /** Carver: removes everything inside the lasso, including fill islands. */
    fun carveAt(lasso: List<Vec2>) {
        val ring = Polygons.cleanRing(lasso)
        if (ring.size < 3) return
        val candidates = if (carverActiveLayerOnly) {
            listOfNotNull(activeLayer())
        } else {
            document.layers.filter { document.isLayerVisible(it) && !document.isLayerLocked(it) }
        }
        if (candidates.isEmpty()) {
            notice = "No editable layer to carve"
            return
        }

        val edited = ArrayList<Pair<Long, List<Stroke>>>()
        for (layer in candidates) {
            val before = strokesOf(layer)
            if (before.isEmpty()) continue
            val lassoX = FloatArray(ring.size) { ring[it].x }
            val lassoY = FloatArray(ring.size) { ring[it].y }
            val result = NativeLib.carveStrokes(
                strokes = before,
                lassoX = lassoX,
                lassoY = lassoY,
                fills = { stroke ->
                    stroke.fillOnly || document.material(stroke.materialId)?.fillEnabled == true
                },
                outlines = { stroke ->
                    document.material(stroke.materialId)?.strokeEnabled == true
                },
                locked = { document.material(it.materialId)?.locked == true },
            ).map { s -> s.copy(id = newStrokeId(), curve = null, smooth = false) }
            if (result != before) edited.add(layer.id to result)
        }

        if (edited.isEmpty()) {
            notice = "Nothing carved"
            return
        }
        mutate { doc ->
            edited.fold(doc) { current, (layerId, strokes) ->
                current.editDrawing(layerId, currentFrame) { strokes }
            }
        }
        selectedStrokeIds = selectedStrokeIds.intersect(
            edited.flatMap { it.second }.map { it.id }.toSet()
        )
        notice = "Carved region at frame $currentFrame"
    }

    // ------------------------------------------------------- interpolation

    /**
     * Prepares a breakdown between the two drawing keys around the playhead.
     * The preview document is shown without touching the real document, so a
     * cancelled drag leaves no undo step.
     */
    fun beginInterpolation() {
        cancelInterpolation()
        val frame = currentFrame
        val candidates = if (interpolateAllLayers) {
            document.layers.filter { document.isLayerVisible(it) }
        } else {
            listOfNotNull(activeLayer())
        }

        val plans = ArrayList<InterpolationPlan>()
        for (layer in candidates) {
            if (document.isLayerLocked(layer)) continue
            if (layer.drawings.isEmpty()) continue
            if (layer.drawingKeyAt(frame) != null) continue
            val (previous, next) = layer.neighbors(frame, interpolateExcludeBreakdowns)
            if (previous == null || next == null) continue
            if (previous.strokes.isEmpty() && next.strokes.isEmpty()) continue
            plans.add(
                InterpolationPlan(
                    layerId = layer.id,
                    from = previous.strokes,
                    to = next.strokes,
                    fromFrame = previous.frame,
                    toFrame = next.frame,
                )
            )
        }

        if (plans.isEmpty()) {
            notice = "Put the playhead between two drawing keys"
            return
        }
        if (interpolateOnlySelected && selectedStrokeIds.isEmpty()) {
            notice = "Select strokes first, or turn off Only Selected"
            return
        }

        interpolationPlan = plans
        _interpolationFactor = 0f
        interpolating = true
        previewDocument = buildInterpolationPreview(0f)
        notice = "Drag left to right · release to key frame $frame"
    }

    fun setInterpolationFactor(factor: Float) {
        if (!interpolating) return
        _interpolationFactor = factor.coerceIn(0f, 1f)
        previewDocument = buildInterpolationPreview(_interpolationFactor)
    }

    fun commitInterpolation() {
        if (!interpolating) return
        val plans = interpolationPlan
        val factor = interpolationFactor
        var counter = 2_000_000_000L
        val built = plans.map { plan ->
            plan.layerId to interpolatedStrokes(plan, factor) { counter++ }
        }
        interpolating = false
        interpolationPlan = emptyList()
        previewDocument = null
        mutate { doc ->
            built.fold(doc) { current, (layerId, strokes) ->
                current.putDrawingKey(layerId, currentFrame, strokes, breakdown = true)
            }
        }
        notice = "Breakdown at frame $currentFrame"
    }

    fun cancelInterpolation() {
        if (!interpolating && previewDocument == null) return
        interpolating = false
        interpolationPlan = emptyList()
        previewDocument = null
    }

    private fun buildInterpolationPreview(factor: Float): Document {
        var doc = document
        var counter = 1_000_000_000L
        for (plan in interpolationPlan) {
            val strokes = interpolatedStrokes(plan, factor) { counter++ }
            doc = doc.putDrawingKey(plan.layerId, currentFrame, strokes, breakdown = true)
        }
        return doc
    }

    private fun interpolatedStrokes(
        plan: InterpolationPlan,
        factor: Float,
        newId: () -> Long,
    ): List<Stroke> {
        val selected = selectedStrokeIds
        val onlySelected = interpolateOnlySelected
        val from = if (onlySelected) plan.from.filter { it.id in selected } else plan.from
        val to = if (onlySelected) plan.to.filter { it.id in selected } else plan.to
        val settings = InterpolationSettings(
            flipMode = interpolateFlipMode,
            smooth = interpolateSmooth,
            iterations = interpolateIterations,
        )
        val fromNative = from.map { NativeStroke.fromStroke(it) }.toTypedArray()
        val toNative = to.map { NativeStroke.fromStroke(it) }.toTypedArray()
        val blendedNative = NativeLib.interpolate(
            from = fromNative,
            to = toNative,
            factor = factor,
            flipMode = interpolateFlipMode.ordinal,
            smooth = interpolateSmooth,
            iterations = interpolateIterations,
        )
        val blended = blendedNative.map { it.toStroke() }
        // Assign fresh IDs to result strokes.
        val withIds = blended.map { s -> s.copy(id = newId()) }
        if (!onlySelected) return withIds
        return withIds + plan.from.filterNot { it.id in selected }.map { it.copy(id = newId()) }
    }

    // --------------------------------------------------------------- frames

    fun insertKeyframe() {
        val layer = activeLayer() ?: return
        mutate { it.insertOpacityKey(layer.id, currentFrame) }
        notice = "Opacity key at frame $currentFrame"
    }

    fun deleteKeyframe() {
        val layer = activeLayer() ?: return
        mutate { it.deleteOpacityKey(layer.id, currentFrame) }
        notice = "Removed opacity key at frame $currentFrame"
    }

    fun insertDrawingKey() {
        val layer = activeLayer() ?: return
        if (layerLocked(layer)) {
            notice = "Layer is locked"
            return
        }
        mutate { it.insertDrawingKey(layer.id, currentFrame) }
        notice = "Drawing key at frame $currentFrame"
    }

    fun deleteDrawingKey() {
        val layer = activeLayer() ?: return
        if (layerLocked(layer)) {
            notice = "Layer is locked"
            return
        }
        if (layer.drawingKeyAt(currentFrame) == null) {
            notice = "No drawing key at frame $currentFrame"
            return
        }
        mutate { it.deleteDrawingKey(layer.id, currentFrame) }
        selectedStrokeIds = emptySet()
        notice = "Deleted drawing key at frame $currentFrame"
    }

    fun stepFrame(delta: Int) {
        playing = false
        goToFrame(currentFrame + delta)
    }

    fun goToFrame(frame: Int) {
        val target = frame.coerceIn(startFrame, endFrame)
        if (target == currentFrame) return
        currentFrame = target
        selectedStrokeIds = emptySet()
        cancelInterpolation()
    }

    fun togglePlayback() {
        playing = !playing
    }

    fun clearNotice() {
        notice = null
    }

    private fun ensureValidRefs() {
        if (document.layer(activeLayerId) == null) {
            activeLayerId = document.layers.lastOrNull()?.id ?: 1L
        }
        if (document.material(activeMaterialId) == null) {
            activeMaterialId = document.materials.firstOrNull()?.id ?: 1L
        }
        val scope = materialScope
        if (scope is MaterialScope.Collection && document.collection(scope.id) == null) {
            materialScope = MaterialScope.All
        }
        val live = document.layers.flatMap { strokesOf(it) }.map { it.id }.toSet()
        selectedStrokeIds = selectedStrokeIds.intersect(live)
    }

    /** Applies the shape snap constraint, keeping [to] on an axis or 45° ray from [from]. */
    fun snapShapePoint(from: Vec2, to: Vec2): Vec2 {
        if (shapeSnap == ShapeSnap.OFF) return to
        val dx = to.x - from.x
        val dy = to.y - from.y
        if (shapeSnap == ShapeSnap.AXIS) {
            return if (abs(dx) >= abs(dy)) Vec2(to.x, from.y) else Vec2(from.x, to.y)
        }
        val length = sqrt(dx * dx + dy * dy)
        if (length < 1e-4f) return to
        val step = (Math.PI / 4.0).toFloat()
        val angle = round(atan2(dy, dx) / step) * step
        return Vec2(from.x + cos(angle) * length, from.y + sin(angle) * length)
    }

    companion object {

        /** Default world radius of an inserted curve primitive. */
        const val PRIMITIVE_RADIUS = 120f

        fun containsPoint(points: List<StrokePoint>, world: Vec2): Boolean {
            if (points.size < 3) return false
            val polygon = points.map { Vec2(it.position.x, it.position.y) }
            return pointInPolygon(polygon, world.x, world.y)
        }

        fun pointInPolygon(polygon: List<Vec2>, x: Float, y: Float): Boolean {
            var inside = false
            var j = polygon.size - 1
            for (i in polygon.indices) {
                val xi = polygon[i].x
                val yi = polygon[i].y
                val xj = polygon[j].x
                val yj = polygon[j].y
                val intersect = (yi > y) != (yj > y) &&
                    x < (xj - xi) * (y - yi) / ((yj - yi).let { if (it == 0f) 1e-6f else it }) + xi
                if (intersect) inside = !inside
                j = i
            }
            return inside
        }

        /** Builds a sampled ellipse loop in world space. */
        fun ellipsePoints(center: Vec2, radiusX: Float, radiusY: Float, segments: Int = 40): List<Vec3> =
            (0 until segments).map { i ->
                val a = (i.toFloat() / segments) * (Math.PI * 2).toFloat()
                Vec3(center.x + cos(a) * radiusX, center.y + sin(a) * radiusY, 0f)
            }

        fun distance(a: Vec3, b: Vec2): Float =
            abs(sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y)))
    }
}
