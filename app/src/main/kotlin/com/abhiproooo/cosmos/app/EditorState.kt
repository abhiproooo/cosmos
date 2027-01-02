package com.abhiproooo.cosmos.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.abhiproooo.cosmos.core.BezierFitter
import com.abhiproooo.cosmos.core.CurveEvaluator
import com.abhiproooo.cosmos.core.CurveData
import com.abhiproooo.cosmos.core.CurveFill
import com.abhiproooo.cosmos.core.CurveJoin
import com.abhiproooo.cosmos.core.CurveKind
import com.abhiproooo.cosmos.core.CurvePrimitive
import com.abhiproooo.cosmos.core.CurvePrimitives
import com.abhiproooo.cosmos.core.CurveStroke
import com.abhiproooo.cosmos.core.Document
import com.abhiproooo.cosmos.core.EraserGeometry
import com.abhiproooo.cosmos.core.ImageRef
import com.abhiproooo.cosmos.core.FlipMode
import com.abhiproooo.cosmos.core.InterpolationSettings
import com.abhiproooo.cosmos.core.Layer
import com.abhiproooo.cosmos.core.LayerBlendMode
import com.abhiproooo.cosmos.core.GpObject
import com.abhiproooo.cosmos.core.LayerMask
import com.abhiproooo.cosmos.core.MAX_LAYER_MASKS
import com.abhiproooo.cosmos.core.LineType
import com.abhiproooo.cosmos.core.FillBoundary
import com.abhiproooo.cosmos.core.FillDirection
import com.abhiproooo.cosmos.core.FillLayers
import com.abhiproooo.cosmos.core.FillSolver
import com.abhiproooo.cosmos.core.FillStyle
import com.abhiproooo.cosmos.core.StrokeSurfaceStyle
import com.abhiproooo.cosmos.core.GradientStop
import com.abhiproooo.cosmos.core.FillToolSettings
import com.abhiproooo.cosmos.core.FillUnit
import com.abhiproooo.cosmos.core.FreehandFill
import com.abhiproooo.cosmos.core.GapClosureMode
import com.abhiproooo.cosmos.core.RegionFillOptions
import com.abhiproooo.cosmos.core.applyMaterialOverride
import com.abhiproooo.cosmos.core.Material
import com.abhiproooo.cosmos.core.MaterialBlend
import com.abhiproooo.cosmos.core.MaterialGroup
import com.abhiproooo.cosmos.core.MaterialOverride
import com.abhiproooo.cosmos.core.MaterialUsage
import com.abhiproooo.cosmos.core.OnionSkinSettings
import com.abhiproooo.cosmos.core.GuardResult
import com.abhiproooo.cosmos.core.LineTypeParams
import com.abhiproooo.cosmos.core.RemoveResult
import com.abhiproooo.cosmos.core.RenameResult
import com.abhiproooo.cosmos.core.StrokeStyle
import com.abhiproooo.cosmos.core.drawsFill
import com.abhiproooo.cosmos.core.drawsOutline
import com.abhiproooo.cosmos.core.materialDrawsAnything
import com.abhiproooo.cosmos.core.resolveMaterial
import com.abhiproooo.cosmos.core.resolveStrokeStyle
import com.abhiproooo.cosmos.core.OpacityKey
import com.abhiproooo.cosmos.core.PointWeld
import com.abhiproooo.cosmos.core.proportionalWeight
import com.abhiproooo.cosmos.core.duplicateStroke
import com.abhiproooo.cosmos.core.flipStroke
import com.abhiproooo.cosmos.core.mirrorStrokeX
import com.abhiproooo.cosmos.core.Polygons
import com.abhiproooo.cosmos.core.ProjectFile
import com.abhiproooo.cosmos.core.RegionFill
import com.abhiproooo.cosmos.core.Stroke
import com.abhiproooo.cosmos.core.StrokeClose
import com.abhiproooo.cosmos.core.StrokeMode
import com.abhiproooo.cosmos.core.StrokePoint
import com.abhiproooo.cosmos.core.StrokeSimplifier
import com.abhiproooo.cosmos.core.StrokeResampler
import com.abhiproooo.cosmos.core.StrokePointSmoothing
import com.abhiproooo.cosmos.core.Vec2
import com.abhiproooo.cosmos.core.Vec3
import com.abhiproooo.cosmos.core.WeldTopology
import com.abhiproooo.cosmos.core.expandedAnchored
import com.abhiproooo.cosmos.core.expandedPoints
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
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
    /** Minimum distance between samples as a % of brush size (0 = every sample). */
    val spacing: Float = 0f,
)

/**
 * Holds the document plus editor state (active tool, material, frame, panels).
 *
 * [revision] is bumped on every document change so Compose can observe the
 * otherwise immutable document without diffing it.
 */
class EditorState(
    private val preferences: AppPreferences? = null,
) {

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

    /** Selected Grease Pencil object (its layers are the Layer tab's scope). */
    var activeObjectId by mutableLongStateOf(1L)
        private set

    var activeTool by mutableStateOf(Tool.BRUSH)
        private set

    var editMode by mutableStateOf(false)
        private set

    var activeSelectTool by mutableStateOf(Tool.SELECT_TWEAK)

    var activeShapeTool by mutableStateOf(Tool.SHAPE_BOX)

    var activeMaterialId by mutableLongStateOf(1L)
        private set

    var activeBrushName by mutableStateOf("Pencil")
        private set

    /** UI-only set of object/collection ids whose rows are collapsed in the outliner. */
    var collapsedIds by mutableStateOf<Set<Long>>(emptySet())
        private set

    /** Stroke width in world units (px at zoom 1). */
    var brushSize by mutableFloatStateOf(6f)

    private val eraserSizeState = mutableFloatStateOf(preferences?.eraserSize ?: 16f)

    /** Eraser capsule radius in screen pixels at zoom 1; CanvasView converts by zoom. */
    var eraserSize: Float
        get() = eraserSizeState.floatValue
        set(value) {
            val clamped = value.coerceIn(1f, 240f)
            eraserSizeState.floatValue = clamped
            preferences?.eraserSize = clamped
            brushSizePreviewTokenState.intValue++
        }

    private val stylusOnlyState = mutableStateOf(preferences?.stylusOnlyDrawing ?: false)

    /** When enabled, finger input navigates; only stylus/eraser pointers edit. */
    var stylusOnlyDrawing: Boolean
        get() = stylusOnlyState.value
        set(value) {
            stylusOnlyState.value = value
            preferences?.stylusOnlyDrawing = value
        }

    private val brushSizePreviewTokenState = mutableIntStateOf(0)

    /** Increments when a canvas brush radius changes so the view can flash its outline. */
    val brushSizePreviewToken: Int
        get() = brushSizePreviewTokenState.intValue

    /** Minimum distance between samples as a % of brush size (0 = every sample). */
    var brushSpacing by mutableFloatStateOf(0f)

    /** 0..1 alpha multiplier for new strokes. */
    var brushStrength by mutableFloatStateOf(1f)

    /** 0..1 irregular width along the stroke (bleeding ink pen roughness). */
    var brushRoughness by mutableFloatStateOf(0f)

    /** 0..1 feathered ink spill outside the stroke core. */
    var brushBleed by mutableFloatStateOf(0f)

    /** Airbrush: particles sprayed per second (0 = off, 100 = dense). */
    var airbrushFlow by mutableFloatStateOf(30f)

    /** Airbrush: spray radius in world units. */
    var airbrushRadius by mutableFloatStateOf(20f)

    var pressureEnabled by mutableStateOf(true)

    /** Which part of the material the brush affects when drawing: Stroke / Fill / Both. */
    var strokeMode by mutableStateOf(StrokeMode.BOTH)

    /** Draw brush Cyclic: close the freehand stroke on release and connect its ends. */
    var cyclic by mutableStateOf(false)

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

    /** Blender 5.3 Fill tool settings (all fields live here). */
    var fillSettings by mutableStateOf(FillToolSettings())
        private set

    /** Fill: bridges breaks up to this distance (world units) in open outlines. */
    var fillGap: Float
        get() = fillSettings.gapSize
        set(value) {
            fillSettings = fillSettings.withGapSize(value)
            refreshFillAids()
        }

    /** Applies a settings edit and rebuilds visual aids when needed. */
    fun updateFillSettings(block: (FillToolSettings) -> FillToolSettings) {
        fillSettings = block(fillSettings)
        clearFillPreview()
        refreshFillAids()
    }

    /** Outline of the region a Fill release would create, for the live overlay. */
    var fillPreview by mutableStateOf<List<Vec2>?>(null)
        private set

    /** Every region (outer + holes) a Fill release would create. */
    var fillPreviewRegions by mutableStateOf<List<RegionFill.Region>>(emptyList())
        private set

    /** Drag path being traced with the Fill tool (world points), for the live overlay. */
    var fillLoop by mutableStateOf<List<Vec2>>(emptyList())

    /** Gap-closure helper lines for Visual Aids overlay. */
    var fillGapAids by mutableStateOf<List<Pair<Vec2, Vec2>>>(emptyList())
        private set

    /** Alt-LMB equivalent: when on, dragging/tapping with Fill adds a Fill Guide line. */
    var fillGuideMode by mutableStateOf(false)

    /** World-space viewport rectangle, used by Limit to Viewport. */
    var fillViewportWorld by mutableStateOf<Polygons.Bounds?>(null)
        private set

    /** Selected objects (active object is always included), for Copy to Selected. */
    var selectedObjectIds by mutableStateOf<Set<Long>>(emptySet())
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
    private var nextObjectId = 2L
    private var nextMaterialId = 1L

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

    /** Blender's proportional edit toggle for point drags (the tutorial's `O`). */
    var editProportional by mutableStateOf(false)
        private set

    /** Proportional falloff radius for point drags, in world units. */
    var editProportionalRadius by mutableFloatStateOf(96f)
        private set

    /** World position of the point the dragged point would weld to, if any. */
    var pointWeldAt by mutableStateOf<Vec2?>(null)
        private set

    private var pointEditBase: Document? = null
    private var editOrigin: Vec2? = null
    private var pointEditWasSelected = false

    // ------------------------------------------------------- smooth brush

    private val smoothBrushRadiusState = mutableFloatStateOf(40f)

    /** Radius of the smooth brush in screen pixels at zoom 1. */
    var smoothBrushRadius: Float
        get() = smoothBrushRadiusState.floatValue
        set(value) {
            smoothBrushRadiusState.floatValue = value.coerceIn(5f, 240f)
            brushSizePreviewTokenState.intValue++
        }

    /** Strength of the smooth brush (0..1). */
    var smoothBrushStrength by mutableFloatStateOf(0.5f)

    private var smoothBase: Document? = null
    private var smoothLayerId: Long? = null
    private var smoothFrame: Int = 1
    private var smoothMoved = false

    /** Starts one smooth-brush drag; the whole drag commits as one undo step. */
    fun beginSmoothDrag(): Boolean {
        val layer = activeLayer() ?: return false
        if (layerLocked(layer)) {
            notice = "Layer is locked"
            return false
        }
        if (layer.isReference) {
            notice = "Reference layer — draw on a drawing layer"
            return false
        }
        smoothBase = document
        smoothLayerId = layer.id
        smoothFrame = currentFrame
        smoothMoved = false
        return true
    }

    /**
     * Applies brush smoothing along the drag path from [from] to [to]. Stamps
     * are spaced along the segment so a fast drag covers the whole path, not
     * just its midpoint. Only updates the document (and later the undo stack)
     * when at least one point actually moved.
     */
    fun dragSmooth(from: Vec2, to: Vec2, radiusWorld: Float) {
        val layerId = smoothLayerId ?: return
        val layer = document.layer(layerId) ?: return
        val radius = radiusWorld
        val strength = smoothBrushStrength
        if (radius <= 0f || strength <= 0f) return

        val stamps = smoothPathStamps(from, to, radius)
        val working = strokesOf(layer).toMutableList()
        var changed = false
        for (center in stamps) {
            for (i in working.indices) {
                val stroke = working[i]
                if (stroke.curve != null || stroke.fillOnly) continue
                if (materialForStroke(layer, stroke)?.locked == true) continue
                val smoothed = StrokePointSmoothing.smoothWithBrush(
                    stroke.points,
                    center,
                    radius,
                    strength,
                    closed = stroke.closed,
                )
                if (smoothed !== stroke.points) {
                    working[i] = stroke.copy(points = smoothed)
                    changed = true
                }
            }
        }
        if (!changed) return
        val result = working.toList()
        document = document.editDrawing(layerId, smoothFrame) { result }
        smoothMoved = true
        revision++
        selectedStrokeIds = selectedStrokeIds.intersect(result.map { it.id }.toSet())
    }

    /** Stamps covering the segment from [from] to [to], excluding [from]. */
    private fun smoothPathStamps(from: Vec2, to: Vec2, radius: Float): List<Vec2> {
        val dx = to.x - from.x
        val dy = to.y - from.y
        val dist = sqrt(dx * dx + dy * dy)
        if (dist <= 1e-4f) return listOf(to)
        val step = maxOf(radius * 0.5f, 0.5f)
        val count = ceil(dist / step).toInt().coerceAtLeast(1)
        val out = ArrayList<Vec2>(count)
        for (i in 1..count) {
            val t = i.toFloat() / count.toFloat()
            out.add(Vec2(from.x + dx * t, from.y + dy * t))
        }
        return out
    }

    /** Finishes one smooth-brush drag as a single undo step, only if points moved. */
    fun endSmoothBrush() {
        val base = smoothBase ?: return
        smoothBase = null
        smoothLayerId = null
        if (smoothMoved && document !== base) pushUndo(base)
        smoothMoved = false
    }

    /** Aborts an in-progress smooth-brush drag and restores the pre-drag document. */
    fun cancelSmoothBrush() {
        val base = smoothBase ?: return
        smoothBase = null
        smoothLayerId = null
        if (smoothMoved && document !== base) {
            document = base
            revision++
        }
        smoothMoved = false
    }

    /** One-shot smooth for callers without their own drag state. */
    fun smoothAt(world: Vec2, radiusWorld: Float, strength: Float) {
        if (smoothBase == null) {
            if (!beginSmoothDrag()) return
            dragSmooth(world, world, radiusWorld)
            endSmoothBrush()
            return
        }
        dragSmooth(world, world, radiusWorld)
    }

    // ------------------------------------------------------- resample

    /**
     * Resamples the open edit stroke at [spacing] world-unit intervals.
     * Returns false when nothing could be resampled.
     */
    fun resampleEditStroke(spacing: Float): Boolean {
        val stroke = editStroke() ?: return false
        if (stroke.curve != null || stroke.fillOnly) {
            notice = "Cannot resample curves or fill-only shapes"
            return false
        }
        if (materialForStroke(activeLayer()!!, stroke)?.locked == true) {
            notice = "Stroke is material-locked"
            return false
        }
        val resampled = StrokeResampler.resample(stroke, spacing)
        if (resampled == stroke) {
            notice = "Already at target spacing"
            return false
        }
        val layer = activeLayer() ?: return false
        mutate { doc ->
            doc.editDrawing(layer.id, currentFrame) { list ->
                list.map { if (it.id == stroke.id) resampled.copy(id = stroke.id) else it }
            }
        }
        notice = "Resampled to ${resampled.points.size} points"
        return true
    }

    /** Resamples every selected plain stroke at [spacing] intervals. */
    fun resampleSelectedStrokes(spacing: Float): Boolean {
        val layer = activeLayer() ?: return false
        if (layerLocked(layer)) {
            notice = "Layer is locked"
            return false
        }
        if (layer.isReference) {
            notice = "Reference layer — draw on a drawing layer"
            return false
        }
        val selected = selectedStrokeIds
        if (selected.isEmpty()) {
            notice = "Select strokes to resample"
            return false
        }
        var changed = false
        val rebuilt = ArrayList<Stroke>(strokesOf(layer).size)
        for (stroke in strokesOf(layer)) {
            if (stroke.id !in selected) {
                rebuilt.add(stroke)
                continue
            }
            if (stroke.curve != null || stroke.fillOnly) {
                rebuilt.add(stroke)
                continue
            }
            if (materialForStroke(layer, stroke)?.locked == true) {
                rebuilt.add(stroke)
                continue
            }
            val resampled = StrokeResampler.resample(stroke, spacing)
            if (resampled != stroke) {
                changed = true
                rebuilt.add(resampled.copy(id = stroke.id))
            } else {
                rebuilt.add(stroke)
            }
        }
        if (!changed) {
            notice = "Nothing resampled"
            return false
        }
        mutate { doc ->
            doc.editDrawing(layer.id, currentFrame) { rebuilt }
        }
        notice = "Resampled selected strokes"
        return true
    }

    /** Smooths only the selected points of the open edit stroke. */
    fun smoothSelectedPoints(strength: Float): Boolean {
        val stroke = editStroke() ?: return false
        if (stroke.curve != null || stroke.fillOnly) return false
        if (editSelectedPoints.isEmpty()) {
            notice = "Select points to smooth"
            return false
        }
        val layer = activeLayer() ?: return false
        if (materialForStroke(layer, stroke)?.locked == true) {
            notice = "Stroke is material-locked"
            return false
        }
        val s = strength.coerceIn(0f, 1f)
        if (s <= 0f) return false
        val updated = StrokePointSmoothing.smoothSelected(
            stroke.points,
            editSelectedPoints,
            s,
            closed = stroke.closed,
        )
        if (updated === stroke.points) {
            notice = "No points moved"
            return false
        }
        val res = stroke.copy(points = updated)
        mutate { doc ->
            doc.editDrawing(layer.id, currentFrame) { list ->
                list.map { if (it.id == stroke.id) res.copy(id = stroke.id) else it }
            }
        }
        notice = "Smoothed ${editSelectedPoints.size} point(s)"
        return true
    }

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
        editProportional = false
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
        if (stroke.curve != null && !stroke.smooth) {
            // Legacy Curve-tool strokes are edited as curves. Fitted freehand
            // Beziers expose their minimal anchors in Point Edit Mode.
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
        editProportional = false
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
        val targetStroke = strokesOf(layer).firstOrNull { it.id == strokeId }
        // Legacy Curve-tool strokes are edited by the Curve tool; fitted
        // freehand Beziers are edited as minimal anchors in Point Edit Mode.
        if (targetStroke?.curve != null && !targetStroke.smooth) return false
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

    /** Blender's proportional edit toggle for point drags. */
    fun toggleEditProportional() {
        editProportional = !editProportional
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
        val weights = if (editProportional) {
            proportionalDragWeights(base, layer.id, strokeId, picks)
        } else {
            emptyMap()
        }
        document = base.editDrawing(layer.id, currentFrame) { list ->
            PointWeld.translateWeighted(list, strokeId, picks, weights, dx, dy)
                .map(BezierFitter::syncEditedAnchors)
        }
        revision++
        updatePointWeldCue(strokeId)
    }

    /**
     * Proportional-edit weights for the picked points: picked points that
     * were already selected (or grabbed) keep weight 1; other picked points
     * get the smoothstep falloff from the first pick's position, mirroring
     * the Curve editor's proportional behaviour.
     */
    private fun proportionalDragWeights(
        base: Document,
        layerId: Long,
        strokeId: Long,
        picks: Set<Int>,
    ): Map<Int, Float> {
        val layer = base.layer(layerId) ?: return picks.associateWith { 1f }
        val source = layer.strokes.firstOrNull { it.id == strokeId }
            ?: layer.drawingAt(currentFrame).firstOrNull { it.id == strokeId }
            ?: return picks.associateWith { 1f }
        val firstIdx = picks.minOrNull() ?: return picks.associateWith { 1f }
        val center = if (firstIdx in source.points.indices) {
            Vec2(source.points[firstIdx].position.x, source.points[firstIdx].position.y)
        } else {
            Vec2(0f, 0f)
        }
        return picks.associateWith { index ->
            if (index in editSelectedPoints || index == editPointIndex) {
                1f
            } else {
                val p = source.points.getOrNull(index) ?: return@associateWith 1f
                val dx = p.position.x - center.x
                val dy = p.position.y - center.y
                val dist = kotlin.math.sqrt(dx * dx + dy * dy)
                proportionalWeight(dist, editProportionalRadius)
            }
        }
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
        ) { stroke -> materialForStroke(layer, stroke)?.locked == true }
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
                    materialForStroke(layer, stroke)?.locked == true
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
        if (materialForStroke(layer, stroke)?.locked == true) return false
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
                selected.none { materialForStroke(layer, it)?.locked == true }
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
        if (materialForStroke(layer, stroke)?.locked == true) {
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
        if (materialForStroke(layer, stroke)?.locked == true) {
            notice = "Stroke is material-locked"
            return false
        }
        val count = editSelectedPoints.size
        val targetIndex = editPointIndex
            ?.takeIf { it in editSelectedPoints }
            ?: editSelectedPoints.min()
        val locked: (Stroke) -> Boolean = { s ->
            materialForStroke(layer, s)?.locked == true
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
        editProportional = false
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
        editProportional = false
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
                    materialSlot = prepareActiveMaterialForNewStroke(),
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
                        materialSlot = prepareActiveMaterialForNewStroke(),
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
        curve.addPrimitive(primitive, viewCenterWorld, 120f)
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
            if (materialForStroke(layer, stroke)?.locked == true) continue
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
        ) { stroke -> doc.materialFor(layer, stroke)?.locked == true }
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
        val layer = doc.layer(layerId) ?: return doc
        var work = doc
        for ((id, pos) in destinations) {
            val current = work.layer(layerId)?.drawingAt(frame) ?: break
            val placed = WeldTopology.placeWeld(
                strokes = current,
                weldId = id,
                position = pos,
                skipStrokeId = editingStrokeId,
            ) { stroke -> doc.materialFor(layer, stroke)?.locked == true }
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
                materialSlot = prepareActiveMaterialForNewStroke(),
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
            // Fitted freehand Beziers stay in Point Edit Mode so their minimal
            // anchors and selected handles can be edited there. Only the
            // dedicated Curve tool's dense-sampled curve strokes open here.
            stroke.curve != null && !stroke.smooth && stroke.points.any { p ->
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
        /** Irregular, rough line for sketching/line art (the tutorial's Ink Pen Rough). */
        BrushPreset("Ink Pen Rough", size = 7f, strength = 1f, roughness = 0.8f, bleed = 0.1f),
        /** Softer, thicker brush for blush/tint fills (tutorial's tint brush). */
        BrushPreset("Soft Tint", size = 18f, strength = 0.45f, roughness = 0f, bleed = 0f),
    )

    /** Selected object, falling back to the owner of the active layer or top object. */
    fun activeObject(): GpObject? =
        document.gpObject(activeObjectId)
            ?: document.layer(activeLayerId)?.let { document.gpObjectOf(it) }
            ?: document.objects.lastOrNull()

    /** The active layer inside the active object, or null for an empty object. */
    fun activeLayer(): Layer? {
        val obj = activeObject() ?: return null
        return obj.layers.firstOrNull { it.id == activeLayerId } ?: obj.layers.lastOrNull()
    }

    /** True when the layer or its object-like group is locked. */
    private fun layerLocked(layer: Layer): Boolean = document.isLayerLocked(layer)

    fun activeMaterial(): Material? =
        document.material(activeMaterialId) ?: document.materials.firstOrNull()

    /**
     * The material [stroke] resolves to through its owning object's ordered
     * slots, within [layer]'s object context.
     */
    fun materialForStroke(layer: Layer, stroke: Stroke): Material? =
        document.materialFor(layer, stroke)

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
        val pending = strokesOf(layer).count { it.id in targets &&
            materialForStroke(layer, it)?.id != material.id }
        if (pending == 0) {
            notice = "Selection already uses ${material.name}"
            return false
        }
        val slot = activeMaterialSlot()
        if (slot < 0) {
            // Active material not on this object: add it first (undoable).
            ensureSlotOnActiveObject(material.id)
        }
        mutate { doc ->
            doc.editDrawing(layer.id, currentFrame) { list ->
                list.map { s ->
                    if (s.id in targets && materialForStroke(layer, s)?.id != material.id) {
                        s.copy(materialSlot = activeMaterialSlot())
                    } else {
                        s
                    }
                }
            }
        }
        notice = "Assigned ${material.name} to $pending stroke(s)"
        return true
    }

    /**
     * Assigns [materialId] to the selected strokes (or the point-edited stroke)
     * on the active layer. Generalizes [assignActiveMaterialToSelected] for
     * drag-and-drop and programmatic use (B10).
     */
    fun assignMaterialToSelected(materialId: Long): Boolean {
        val material = document.material(materialId) ?: return false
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
        val guard = document.guardMaterialUnlocked(layer, strokesOf(layer).filter { it.id in targets })
        if (guard !is GuardResult.Ok) {
            notice = "${material.name} is locked"
            return false
        }
        val pending = strokesOf(layer).count { it.id in targets &&
            materialForStroke(layer, it)?.id != materialId }
        if (pending == 0) {
            notice = "Selection already uses ${material.name}"
            return false
        }
        // Ensure the material is on the active object's slots.
        val obj = activeObject()
        if (obj != null && materialId !in obj.materialIds) {
            ensureSlotOnActiveObject(materialId)
        }
        mutate { doc ->
            doc.editDrawing(layer.id, currentFrame) { list ->
                list.map { s ->
                    if (s.id in targets && materialForStroke(layer, s)?.id != materialId) {
                        s.copy(materialSlot = activeMaterialSlot())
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

    /** Two-finger canvas tap: perform undo and show the gesture notice. */
    fun undoFromGesture() {
        undo()
        notice = "Undo"
    }

    /** Three-finger canvas tap: perform redo and show the gesture notice. */
    fun redoFromGesture() {
        redo()
        notice = "Redo"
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
        fillLoop = emptyList()
        fillPreview = null
        fillPreviewRegions = emptyList()
        fillGapAids = emptyList()
        fillSettings = FillToolSettings()
        fillGuideMode = false
        mutate { Document() }
        activeLayerId = 1L
        activeObjectId = 1L
        selectedObjectIds = setOf(1L)
        activeMaterialId = document.materials.firstOrNull()?.id ?: 0L
        selectedStrokeIds = emptySet()
        currentFrame = 1
        startFrame = 1
        endFrame = 250
        playing = false
        activeTool = Tool.BRUSH
        editMode = false
        nextStrokeId = 1L
        nextLayerId = 2L
        nextObjectId = 2L
        nextMaterialId = (document.materials.maxOfOrNull { it.id } ?: 0L) + 1L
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
        fillLoop = emptyList()
        fillPreview = null
        fillPreviewRegions = emptyList()
        fillGapAids = emptyList()
        fillGuideMode = false
        playing = false
        selectedStrokeIds = emptySet()

        val loaded = project.document
        undoStack.clear()
        redoStack.clear()
        document = loaded
        savedDocument = if (dirty) null else loaded
        projectName = project.name.trim().take(64).ifEmpty { "Untitled" }
        projectId = id

        val topObject = loaded.objects.lastOrNull()
        activeObjectId = topObject?.id ?: 1L
        activeLayerId = topObject?.layers?.lastOrNull()?.id ?: 0L
        selectedObjectIds = setOf(activeObjectId)
        activeMaterialId = loaded.materials.firstOrNull()?.id ?: 0L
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
        nextObjectId = (loaded.objects.maxOfOrNull { it.id } ?: 0L) + 1L
        nextMaterialId = (loaded.materials.maxOfOrNull { it.id } ?: 0L) + 1L
        if (nextLayerId < 2L) nextLayerId = 2L
        if (nextObjectId < 2L) nextObjectId = 2L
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
        brushSpacing = preset.spacing
    }

    fun cycleBrush() {
        val names = brushes.map { it.name }
        val index = names.indexOf(activeBrushName)
        setBrush(names[(index + 1) % names.size])
    }

    // ------------------------------------------------------------ materials

    /** Pure selection change: no document mutation, clears redo, bumps revision. */
    fun selectMaterial(id: Long) {
        val material = document.material(id) ?: return
        activeMaterialId = id
        redoStack.clear()
        revision++
    }

    /**
     * Ensures [id] is present in the active object's ordered slots, appending it
     * inside [mutate] (undoable) when missing. Notice reports the addition.
     */
    fun ensureSlotOnActiveObject(id: Long) {
        val material = document.material(id) ?: return
        val obj = activeObject() ?: return
        if (id in obj.materialIds) return
        mutate { doc ->
            val next = doc.copy(
                objects = doc.objects.map {
                    if (it.id == obj.id) it.copy(materialIds = it.materialIds + id) else it
                },
            )
            next
        }
        notice = "Added ${material.name} to ${obj.name}"
    }

    /**
     * Returns the slot index for the active material on the active object,
     * ensuring the slot exists first (undoable append when missing). Every
     * stroke-creation site must call this instead of [activeMaterialSlot] so
     * new strokes always resolve to the active material (A2).
     */
    fun prepareActiveMaterialForNewStroke(): Int {
        var material = activeMaterial()
        if (material == null) {
            // Blender creates the first material for a Grease Pencil stroke on
            // demand when the object has none yet; do the same so an empty
            // document can still be drawn on immediately.
            addMaterial()
            material = activeMaterial()
        }
        val id = material?.id ?: return 0
        if (activeMaterialId != id) activeMaterialId = id
        val obj = activeObject() ?: return 0
        if (id !in obj.materialIds) {
            ensureSlotOnActiveObject(id)
        }
        return activeMaterialSlot()
    }

    /**
     * Selects a material. When [ensureSlot] is true (assignment actions) and the
     * active object lacks the slot, appends it inside mutate (undoable).
     * Pure selection alone never mutates the document (A1).
     */
    fun setActiveMaterial(id: Long, ensureSlot: Boolean = false) {
        selectMaterial(id)
        if (ensureSlot) {
            val obj = activeObject()
            if (obj != null && id !in obj.materialIds) {
                ensureSlotOnActiveObject(id)
            }
        }
    }

    fun cycleMaterial(delta: Int) {
        val list = document.materials
        if (list.isEmpty()) return
        val index = list.indexOfFirst { it.id == activeMaterialId }.coerceAtLeast(0)
        val target = ((index + delta) % list.size + list.size) % list.size
        selectMaterial(list[target].id)
    }

    fun updateActiveMaterial(block: (Material) -> Material) {
        val material = activeMaterial() ?: return
        val (next, changed) = document.updateMaterialDoc(material.id, block)
        if (changed) {
            mutate { next }
        }
    }

    private var colorEditBase: Document? = null

    /** Begins a live colour edit: lazily snapshots the document on first change. */
    fun beginColorEdit() {
        // No-op here; the snapshot is taken lazily by updateActiveMaterialColor.
    }

    /**
     * Live colour edit (wheel drag): the first change snapshots the document,
     * each call applies immediately and bumps revision; [endColorEdit] commits
     * the whole drag as one undo step.
     */
    fun updateActiveMaterialColor(block: (Material) -> Material) {
        val material = activeMaterial() ?: return
        if (colorEditBase == null) colorEditBase = document
        val (next, changed) = document.updateMaterialDoc(material.id, block)
        if (changed) {
            document = next
            revision++
        }
    }

    /** Commits a run of [updateActiveMaterialColor] changes as one undo step. */
    fun endColorEdit() {
        val base = colorEditBase ?: return
        colorEditBase = null
        if (document !== base) pushUndo(base)
    }

    /** Discards a live colour edit, restoring the pre-drag snapshot. */
    fun cancelColorEdit() {
        val base = colorEditBase ?: return
        colorEditBase = null
        document = base
        revision++
    }

    /** Blender-style unique data-block name: "Material", "Material.001", … */
    private fun uniqueMaterialName(base: String): String {
        val clean = base.trim().ifEmpty { "Material" }
        val names = document.materials.map { it.name.lowercase() }.toSet()
        if (clean.lowercase() !in names) return clean
        var suffix = 1
        while (true) {
            val candidate = "$clean.${suffix.toString().padStart(3, '0')}"
            if (candidate.lowercase() !in names) return candidate
            suffix++
        }
    }

    /**
     * Creates a material data-block and appends it to the active object's
     * ordered slots in one undo step, then makes it active.
     */
    private fun addStoredMaterial(template: Material): Material {
        val id = nextMaterialId++
        val named = template.copy(
            id = id,
            name = uniqueMaterialName(template.name.ifBlank { "Material" }),
        )
        val ownerId = activeObject()?.id
        val (withMaterial, stored) = document.addMaterial(named)
        nextMaterialId = maxOf(nextMaterialId, stored.id + 1L)
        val next = if (ownerId != null) {
            withMaterial.copy(
                objects = withMaterial.objects.map { obj ->
                    if (obj.id == ownerId && stored.id !in obj.materialIds) {
                        obj.copy(materialIds = obj.materialIds + stored.id)
                    } else {
                        obj
                    }
                },
            )
        } else {
            withMaterial
        }
        mutate { next }
        activeMaterialId = stored.id
        return stored
    }

    /** "New": creates a fresh default Grease Pencil material, as in Blender. */
    fun addMaterial() {
        val base = Material(
            id = 0L,
            name = "Material",
            strokeColorArgb = 0xFF141414.toInt(),
            fillColorArgb = 0xFFC9CCD2.toInt(),
            strokeEnabled = true,
            fillEnabled = false,
            lineType = LineType.LINE,
        )
        val stored = addStoredMaterial(base)
        notice = "Created ${stored.name}"
    }

    /** "Duplicate": copies the active material data-block under a unique name. */
    fun duplicateActiveMaterial() {
        val active = activeMaterial() ?: return
        val stored = addStoredMaterial(active.copy(id = 0L))
        notice = "Duplicated ${active.name} as ${stored.name}"
    }

    /** Creates a material from a preset and appends it to the active object's slots in one undo step (B7). */
    fun addMaterialFromPreset(preset: Material) {
        val stored = addStoredMaterial(preset.copy(id = 0L))
        notice = "Added ${stored.name} preset"
    }

    fun removeActiveMaterial() {
        val material = activeMaterial() ?: return
        val usage = document.materialUsage(material.id)
        if (document.materials.size <= 1 && usage.strokeCount > 0) {
            notice = "${material.name} is used by ${usage.strokeCount} stroke(s) — reassign first"
            return
        }
        val next = document.removeMaterial(material.id)
        if (next === document) return
        document = next
        notice = "${material.name} removed"
        activeMaterialId = document.materials.firstOrNull()?.id ?: 0L
    }

    fun moveMaterial(delta: Int) {
        val material = activeMaterial() ?: return
        val (next, changed) = document.moveMaterialDoc(material.id, delta)
        if (changed) {
            mutate { next }
            // Preserve active selection by id (position changed).
        }
    }

    fun renameMaterial(id: Long, name: String) {
        val result = document.renameMaterial(id, name)
        when (result) {
            is RenameResult.Renamed -> {
                mutate { doc ->
                    val idx = doc.materials.indexOfFirst { it.id == id }
                    if (idx >= 0) {
                        val next = doc.materials.toMutableList()
                        next[idx] = doc.materials[idx].copy(name = result.newName)
                        doc.copy(materials = next)
                    } else {
                        doc
                    }
                }
                notice = "Renamed to ${result.newName}"
            }
            is RenameResult.NoChange -> {}
            is RenameResult.Empty -> notice = result.reason
            is RenameResult.Duplicate -> notice = "A material named ${result.existingName} already exists"
        }
    }

    /** Updates one material data-block (undoable), without changing the active selection. */
    fun updateMaterialById(id: Long, block: (Material) -> Material) {
        val (next, changed) = document.updateMaterialDoc(id, block)
        if (changed) mutate { next }
    }

    // ------------------------------------------- per-object slot overrides
    // Material Slots rows and Specials act on the active object's slot
    // overrides so the shared Material data-block is never mutated globally.

    private fun slotBaseMaterial(obj: GpObject, slot: Int): Material? =
        obj.materialIds.getOrNull(slot)?.let { document.material(it) }

    /** Effective material for one slot on [objId] after its per-slot override. */
    fun effectiveSlotMaterial(objId: Long, slot: Int): Material? {
        val obj = document.gpObject(objId) ?: return null
        val base = slotBaseMaterial(obj, slot) ?: return null
        return applyMaterialOverride(base, obj.slotOverrides[slot])
    }

    /** Effective material for a slot on the active object (UI slot rows). */
    fun activeSlotMaterial(slot: Int): Material? =
        activeObject()?.let { effectiveSlotMaterial(it.id, slot) }

    /** Effective material of the active slot, including slot overrides. */
    fun activeEffectiveMaterial(): Material? {
        val obj = activeObject() ?: return activeMaterial()
        val slot = activeMaterialSlot()
        return if (slot >= 0) effectiveSlotMaterial(obj.id, slot) ?: activeMaterial() else activeMaterial()
    }

    private fun rewriteSlotOverride(objId: Long, slot: Int, override: MaterialOverride?) {
        val obj = document.gpObject(objId) ?: return
        if (slot < 0 || slot >= obj.materialIds.size) return
        val current = obj.slotOverrides[slot]
        val normalized = override?.let { o ->
            val base = slotBaseMaterial(obj, slot)
            val clean = MaterialOverride(
                visible = if (base != null && o.visible == base.visible) null else o.visible,
                locked = if (base != null && o.locked == base.locked) null else o.locked,
                blend = if (base != null && o.blend == base.blend) null else o.blend,
                showInOnion = if (base != null && o.showInOnion == base.showInOnion) null else o.showInOnion,
            )
            if (clean == MaterialOverride()) null else clean
        }
        if (current == normalized) return
        val next = if (normalized == null) {
            obj.slotOverrides - slot
        } else {
            obj.slotOverrides + (slot to normalized)
        }
        mutate { doc ->
            doc.copy(
                objects = doc.objects.map {
                    if (it.id == objId) it.copy(slotOverrides = next) else it
                },
            )
        }
    }

    /** Blender Material Slots eye icon: per-slot visibility override. */
    fun setSlotVisible(slot: Int, visible: Boolean) {
        val obj = activeObject() ?: return
        val current = effectiveSlotMaterial(obj.id, slot) ?: return
        val o = obj.slotOverrides[slot] ?: MaterialOverride()
        rewriteSlotOverride(obj.id, slot, o.copy(visible = visible))
        if (current.visible == visible) return
    }

    fun setSlotLocked(slot: Int, locked: Boolean) {
        val obj = activeObject() ?: return
        if (effectiveSlotMaterial(obj.id, slot) == null) return
        val o = obj.slotOverrides[slot] ?: MaterialOverride()
        rewriteSlotOverride(obj.id, slot, o.copy(locked = locked))
    }

    fun setSlotShowInOnion(slot: Int, show: Boolean) {
        val obj = activeObject() ?: return
        if (effectiveSlotMaterial(obj.id, slot) == null) return
        val o = obj.slotOverrides[slot] ?: MaterialOverride()
        rewriteSlotOverride(obj.id, slot, o.copy(showInOnion = show))
    }

    fun setSlotBlend(slot: Int, blend: MaterialBlend) {
        val obj = activeObject() ?: return
        if (effectiveSlotMaterial(obj.id, slot) == null) return
        val o = obj.slotOverrides[slot] ?: MaterialOverride()
        rewriteSlotOverride(obj.id, slot, o.copy(blend = blend))
    }

    /** Replaces all active-object slot overrides in one undoable mutation. */
    private fun rewriteActiveOverrides(transform: (GpObject, Map<Int, MaterialOverride>) -> Map<Int, MaterialOverride>) {
        val obj = activeObject() ?: return
        val next = transform(obj, obj.slotOverrides)
        if (next == obj.slotOverrides) return
        mutate { doc ->
            doc.copy(
                objects = doc.objects.map {
                    if (it.id == obj.id) it.copy(slotOverrides = next) else it
                },
            )
        }
    }

    /** Blender's slot row eye icon from the Materials list: global data-block visibility. */
    fun setMaterialVisible(id: Long, visible: Boolean) {
        updateMaterialById(id) { it.copy(visible = visible) }
    }

    /** Blender's slot row lock icon: toggle whether strokes using it can be edited. */
    fun setMaterialLocked(id: Long, locked: Boolean) {
        updateMaterialById(id) { it.copy(locked = locked) }
    }

    /** Blender's slot row onion icon: use this material in onion-skin ghosts. */
    fun setMaterialShowInOnion(id: Long, show: Boolean) {
        updateMaterialById(id) { it.copy(showInOnion = show) }
    }

    /** Splits the active material's stroke and fill halves like Blender's panel checkboxes. */
    fun setActiveMaterialStrokeEnabled(enabled: Boolean) {
        updateActiveMaterial { it.copy(strokeEnabled = enabled) }
    }

    fun setActiveMaterialFillEnabled(enabled: Boolean) {
        updateActiveMaterial { it.copy(fillEnabled = enabled) }
    }

    /** Sets/clears the Stroke texture image and switches the Surface style. */
    fun setStrokeTexture(path: String?) {
        updateActiveMaterial {
            it.copy(
                strokeStyle = if (path != null) StrokeSurfaceStyle.TEXTURE else it.strokeStyle,
                strokeTexturePath = path,
            )
        }
        notice = if (path != null) "Stroke texture set" else "Stroke texture cleared"
    }

    /** Sets/clears the Fill texture image and switches the Surface style. */
    fun setFillTexture(path: String?) {
        updateActiveMaterial {
            it.copy(
                fillStyle = if (path != null) FillStyle.TEXTURE else it.fillStyle,
                fillTexturePath = path,
            )
        }
        notice = if (path != null) "Fill texture set" else "Fill texture cleared"
    }

    fun setFillGradientStops(stops: List<GradientStop>) {
        updateActiveMaterial { it.copy(fillGradientStops = stops) }
    }

    // ------------------------------------------------- Blender material specials
    // These actions operate on the active object's Material Slots, through
    // per-slot overrides, matching Blender's Material Slots Specials menu.

    private fun MaterialOverride.isEmpty(): Boolean =
        visible == null && locked == null && blend == null && showInOnion == null

    private fun overrideMap(entries: List<Pair<Int, MaterialOverride?>>, base: Map<Int, MaterialOverride>): Map<Int, MaterialOverride> {
        val out = HashMap(base)
        for ((slot, override) in entries) {
            if (override == null || override.isEmpty()) out.remove(slot) else out[slot] = override
        }
        return out
    }

    private fun slotOverrideOf(obj: GpObject, slot: Int): MaterialOverride =
        obj.slotOverrides[slot] ?: MaterialOverride()

    /** Specials → Show All: show every slot of the active object. */
    fun showAllMaterials() {
        val obj = activeObject() ?: return
        if (obj.materialIds.isEmpty()) return
        rewriteActiveOverrides { o, base ->
            overrideMap(o.materialIds.indices.map { i -> i to slotOverrideOf(o, i).copy(visible = true) }, base)
        }
        notice = "All slots visible"
    }

    /** Specials → Hide Others: hide every slot except the active one. */
    fun hideOtherMaterials() {
        val obj = activeObject() ?: return
        val activeSlot = activeMaterialSlot()
        if (activeSlot < 0) return
        rewriteActiveOverrides { o, base ->
            overrideMap(
                o.materialIds.indices.map { i ->
                    i to slotOverrideOf(o, i).copy(
                        visible = if (i == activeSlot) true else false,
                    )
                },
                base,
            )
        }
        notice = "Hid other slots"
    }

    /** Specials → Lock All: lock every slot of the active object. */
    fun lockAllMaterials() {
        val obj = activeObject() ?: return
        if (obj.materialIds.isEmpty()) return
        rewriteActiveOverrides { o, base ->
            overrideMap(o.materialIds.indices.map { i -> i to slotOverrideOf(o, i).copy(locked = true) }, base)
        }
        notice = "Locked all slots"
    }

    /** Specials → Unlock All: unlock every slot of the active object. */
    fun unlockAllMaterials() {
        val obj = activeObject() ?: return
        if (obj.materialIds.isEmpty()) return
        rewriteActiveOverrides { o, base ->
            overrideMap(o.materialIds.indices.map { i -> i to slotOverrideOf(o, i).copy(locked = false) }, base)
        }
        notice = "Unlocked all slots"
    }

    /** Specials → Lock Unselected: lock slots not used by selected strokes. */
    fun lockUnselectedMaterials() {
        val obj = activeObject() ?: return
        val layer = activeLayer() ?: return
        val targets = selectedStrokeIds + setOfNotNull(editStrokeId)
        if (targets.isEmpty()) {
            notice = "Select strokes first"
            return
        }
        val used = strokesOf(layer)
            .filter { it.id in targets }
            .map { s -> if (s.materialSlot in obj.materialIds.indices) s.materialSlot else 0 }
            .toSet()
        rewriteActiveOverrides { o, base ->
            overrideMap(
                o.materialIds.indices.map { i ->
                    i to slotOverrideOf(o, i).copy(locked = i !in used)
                },
                base,
            )
        }
        notice = "Locked ${obj.materialIds.size - used.size} slot(s) not used by selection"
    }

    /** Specials → Lock Unused: lock and hide slots with no strokes on this object. */
    fun lockUnusedMaterials() {
        val obj = activeObject() ?: return
        val used = mutableSetOf<Int>()
        for (layer in obj.layers) {
            for (stroke in document.allStrokesOf(layer)) {
                val idx = if (stroke.materialSlot in obj.materialIds.indices) stroke.materialSlot else 0
                if (obj.materialIds.isNotEmpty()) used.add(idx)
            }
        }
        val unused = obj.materialIds.indices.filter { it !in used }
        if (unused.isEmpty()) {
            notice = "Every slot is used by a stroke"
            return
        }
        rewriteActiveOverrides { o, base ->
            overrideMap(
                o.materialIds.indices.map { i ->
                    if (i in unused) {
                        i to slotOverrideOf(o, i).copy(locked = true, visible = false)
                    } else {
                        i to o.slotOverrides[i]
                    }
                },
                base,
            )
        }
        notice = "Locked and hid ${unused.size} unused slot(s)"
    }

    /** Blender's "+" / "-" buttons: removes the selected slot from the active object. */
    fun removeActiveSlot(): Boolean {
        val slot = activeMaterialSlot()
        if (slot < 0) {
            notice = "Select a material slot first"
            return false
        }
        return removeActiveMaterialSlot(activeMaterialId)
    }

    /** Blender's slot up/down buttons. */
    fun moveActiveSlot(delta: Int): Boolean {
        if (activeMaterialSlot() < 0) {
            notice = "Select a material slot first"
            return false
        }
        return moveActiveMaterialSlot(activeMaterialId, delta)
    }

    /** Specials → Remove Unused Slots: drop active object slots not referenced by strokes. */
    fun removeUnusedMaterialSlots() {
        val obj = activeObject() ?: return
        val slots = obj.materialIds
        if (slots.isEmpty()) {
            notice = "No material slots to remove"
            return
        }
        val usedSlots = mutableSetOf<Int>()
        for (layer in obj.layers) {
            for (stroke in document.allStrokesOf(layer)) {
                val index = if (stroke.materialSlot < 0 || stroke.materialSlot >= slots.size) {
                    0
                } else {
                    stroke.materialSlot
                }
                usedSlots.add(index)
            }
        }
        val unused = slots.indices.filter { it !in usedSlots }.sortedDescending()
        if (unused.isEmpty()) {
            notice = "Every slot is used by a stroke"
            return
        }
        mutate { doc ->
            var next = doc
            for (index in unused) {
                next = next.removeMaterialSlot(obj.id, index)
            }
            next
        }
        notice = "Removed ${unused.size} unused slot(s) from ${obj.name}"
    }

    /** Specials → Copy Material to Selected: share active slot material with selected objects. */
    fun copyActiveMaterialToSelected() {
        val source = activeObject() ?: return
        val materialId = source.materialIds.getOrNull(activeMaterialSlot().takeIf { it >= 0 } ?: 0)
            ?: activeMaterial()?.id ?: return
        val targets = (selectedObjectIds + activeObjectId)
            .filter { it != source.id }
            .mapNotNull { document.gpObject(it) }
        if (targets.isEmpty()) {
            notice = "Select another object first"
            return
        }
        val targetIds = targets.map { it.id }.toSet()
        val targetSlot = activeMaterialSlot().coerceAtLeast(0)
        mutate { doc ->
            doc.copy(
                objects = doc.objects.map { obj ->
                    if (obj.id !in targetIds) return@map obj
                    val slots = obj.materialIds.toMutableList()
                    if (materialId in slots) {
                        // Move/keep the material at the active slot position to
                        // mirror Blender's slot-index copy.
                        val at = slots.indexOf(materialId)
                        if (at != targetSlot && targetSlot < slots.size) {
                            slots.removeAt(at)
                            slots.add(targetSlot.coerceAtMost(slots.size), materialId)
                        }
                    } else if (targetSlot < slots.size) {
                        slots[targetSlot] = materialId
                    } else {
                        slots.add(materialId)
                    }
                    obj.copy(materialIds = slots)
                },
            )
        }
        val name = document.material(materialId)?.name ?: "Material"
        notice = "Copied $name to ${targets.size} object(s)"
    }

    /** Specials → Copy All Materials to Selected: copy all active slots to selected objects. */
    fun copyAllMaterialsToSelected() {
        val source = activeObject() ?: return
        val slots = source.materialIds
        if (slots.isEmpty()) {
            notice = "No material slots to copy"
            return
        }
        val targets = (selectedObjectIds + activeObjectId)
            .filter { it != source.id }
            .mapNotNull { document.gpObject(it) }
        if (targets.isEmpty()) {
            notice = "Select another object first"
            return
        }
        val targetIds = targets.map { it.id }.toSet()
        mutate { doc ->
            doc.copy(
                objects = doc.objects.map { obj ->
                    if (obj.id !in targetIds) {
                        obj
                    } else {
                        // Keep overrides only for slots that still exist and map
                        // by slot index, like Blender slot reassignment.
                        val overrides = obj.slotOverrides.filterKeys { it in slots.indices }
                        obj.copy(materialIds = slots, slotOverrides = overrides)
                    }
                },
            )
        }
        notice = "Copied ${slots.size} material slot(s) to ${targets.size} object(s)"
    }

    // ---------------------------------------------- Blender isolate controls

    private fun otherActiveSlotIndices(): List<Int> {
        val obj = activeObject() ?: return emptyList()
        val activeSlot = activeMaterialSlot()
        return obj.materialIds.indices.filter { it != activeSlot }
    }

    /** True when every other slot of the active object is effectively locked. */
    fun isActiveMaterialLockIsolated(): Boolean {
        val obj = activeObject() ?: return false
        val others = otherActiveSlotIndices()
        return others.isNotEmpty() && others.all { effectiveSlotMaterial(obj.id, it)?.locked == true }
    }

    /** True when every other slot of the active object is effectively hidden. */
    fun isActiveMaterialVisibilityIsolated(): Boolean {
        val obj = activeObject() ?: return false
        val others = otherActiveSlotIndices()
        return others.isNotEmpty() && others.all { effectiveSlotMaterial(obj.id, it)?.visible == false }
    }

    /** Blender's isolate-lock button: lock all other slots, or unlock them again. */
    fun toggleMaterialLockIsolation() {
        val active = activeMaterial() ?: return
        val obj = activeObject() ?: return
        val others = otherActiveSlotIndices()
        if (others.isEmpty()) {
            notice = "No other material slots to isolate from"
            return
        }
        val isolate = others.any { effectiveSlotMaterial(obj.id, it)?.locked != true }
        rewriteActiveOverrides { o, base ->
            overrideMap(
                o.materialIds.indices.map { i ->
                    if (i in others) {
                        i to slotOverrideOf(o, i).copy(locked = isolate)
                    } else {
                        i to o.slotOverrides[i]
                    }
                },
                base,
            )
        }
        notice = if (isolate) "Isolated ${active.name} — other slots locked" else "Unlocked other slots"
    }

    /** Blender's isolate-visibility button: hide all other slots, or show them again. */
    fun toggleMaterialVisibilityIsolation() {
        val active = activeMaterial() ?: return
        val obj = activeObject() ?: return
        val others = otherActiveSlotIndices()
        if (others.isEmpty()) {
            notice = "No other material slots to isolate from"
            return
        }
        val isolate = others.any { effectiveSlotMaterial(obj.id, it)?.visible != false }
        rewriteActiveOverrides { o, base ->
            overrideMap(
                o.materialIds.indices.map { i ->
                    if (i in others) {
                        i to slotOverrideOf(o, i).copy(visible = !isolate)
                    } else {
                        i to o.slotOverrides[i]
                    }
                },
                base,
            )
        }
        notice = if (isolate) "Isolated ${active.name} — other slots hidden" else "Showed other slots"
    }

    // ---------------------------------------------------- object material slots

    /** Name of the active object owning the material slots. */
    fun activeMaterialObjectName(): String = activeObject()?.name ?: ""

    /** Ordered, valid slots of the active object: its stored material ids. */
    fun activeMaterialSlots(): List<Long> =
        activeObject()?.materialIds.orEmpty()

    /**
     * Slot index of the active material in the active object's ordered slots,
     * or -1 when the active material is absent from the active object (A3).
     * Callers must handle -1 explicitly; no silent coerce to 0.
     */
    fun activeMaterialSlot(): Int {
        val obj = activeObject() ?: return -1
        return obj.materialIds.indexOfFirst { it == activeMaterialId }.takeIf { it >= 0 } ?: -1
    }

    /**
     * Rewrites the active object's stored slots. On removal every stroke in the
     * object that referenced the removed slot is remapped per A4 rules.
     */
    private fun rewriteActiveObjectSlots(transform: (List<Long>, GpObject) -> List<Long>): Pair<Boolean, String?> {
        val obj = activeObject() ?: return false to null
        val current = obj.materialIds
        val next = transform(current, obj)
            .filter { document.material(it) != null }
            .distinct()
        if (next == current) return false to null
        val removedIndex = current.indexOfFirst { it !in next }
        val doc: Document
        val notice: String?
        if (removedIndex >= 0) {
            val removed = document.removeMaterialSlot(obj.id, removedIndex)
            doc = removed
            notice = null
        } else {
            doc = document.copy(
                objects = document.objects.map {
                    if (it.id == obj.id) it.copy(materialIds = next) else it
                },
            )
            notice = null
        }
        mutate { doc }
        return true to notice
    }

    /** Appends a shared material to the active object's ordered slots. */
    fun addActiveMaterialSlot(materialId: Long): Boolean {
        val material = document.material(materialId) ?: return false
        val obj = activeObject() ?: return false
        if (materialId in obj.materialIds) {
            notice = "${material.name} is already in ${obj.name} slots"
            return false
        }
        val (changed, _) = rewriteActiveObjectSlots { ids, _ -> ids + materialId }
        if (changed) notice = "Added ${material.name} to ${obj.name}"
        return changed
    }

    /** Removes an unused slot from the active object, remapping strokes that used it. */
    fun removeActiveMaterialSlot(materialId: Long): Boolean {
        val obj = activeObject() ?: return false
        val material = document.material(materialId) ?: return false
        val index = obj.materialIds.indexOfFirst { it == materialId }
        if (index < 0) return false
        val guard = document.guardMaterialUnlocked(activeLayer() ?: return false, strokesOf(activeLayer() ?: return false))
        if (guard !is GuardResult.Ok) {
            notice = "${material.name} is locked"
            return false
        }
        if (document.objectUsesMaterial(obj, materialId)) {
            notice = "${material.name} is used by strokes — reassign them first"
            return false
        }
        val (changed, noticeMsg) = rewriteActiveObjectSlots { ids, _ -> ids.filterNot { it == materialId } }
        if (changed) notice = noticeMsg ?: "Removed ${material.name} slot from ${obj.name}"
        return changed
    }

    /** Moves a slot up/down in the active object's ordered slot list. */
    fun moveActiveMaterialSlot(materialId: Long, delta: Int): Boolean {
        val obj = activeObject() ?: return false
        val current = obj.materialIds
        val index = current.indexOf(materialId)
        if (index < 0) return false
        val target = (index + delta).coerceIn(0, current.lastIndex)
        if (target == index) return false
        val (changed, _) = rewriteActiveObjectSlots { ids, _ ->
            val moved = ids.toMutableList()
            val item = moved.removeAt(index)
            moved.add(target, item)
            moved
        }
        if (changed) {
            val name = document.material(materialId)?.name ?: "Slot"
            notice = "Moved $name in ${obj.name}"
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

    // ===================================================================== MATERIAL GROUPS / TAGS (B4, B5)

    /** Recently used material ids, most recent first, capped at 8 (B15). */
    var recentMaterialIds by mutableStateOf<List<Long>>(emptyList())
        private set

    fun recordRecentMaterial(id: Long) {
        val list = (listOf(id) + recentMaterialIds.filter { it != id }).take(8)
        recentMaterialIds = list
    }

    fun addMaterialGroup(name: String): Boolean {
        val clean = name.trim().take(64).ifEmpty { "Group" }
        if (document.materialGroups.any { it.name.equals(clean, ignoreCase = true) }) {
            notice = "A group named $clean already exists"
            return false
        }
        val id = (document.materialGroups.maxOfOrNull { it.id } ?: 99L) + 1L
        val doc = document.copy(
            materialGroups = document.materialGroups + MaterialGroup(id, clean),
        )
        mutate { doc }
        notice = "Group $clean created"
        return true
    }

    fun renameMaterialGroup(groupId: Long, name: String): Boolean {
        val clean = name.trim().take(64).ifEmpty { "Group" }
        val doc = document.copy(
            materialGroups = document.materialGroups.mapIndexed { i, g ->
                if (g.id == groupId) MaterialGroup(g.id, clean) else g
            },
        )
        mutate { doc }
        notice = "Group renamed to $clean"
        return true
    }

    fun deleteMaterialGroup(groupId: Long): Boolean {
        val doc = document.copy(
            materials = document.materials.map {
                if (it.groupId == groupId) it.copy(groupId = null) else it
            },
            materialGroups = document.materialGroups.filter { it.id != groupId },
        )
        mutate { doc }
        notice = "Group deleted — materials ungrouped"
        return true
    }

    fun setMaterialGroup(materialId: Long, groupId: Long?): Boolean {
        if (document.material(materialId) == null) return false
        if (groupId != null && document.materialGroups.none { it.id == groupId }) return false
        val doc = document.copy(
            materials = document.materials.mapIndexed { i, m ->
                if (m.id == materialId) m.copy(groupId = groupId) else m
            },
        )
        mutate { doc }
        return true
    }

    fun setMaterialTags(materialId: Long, tags: Set<String>): Boolean {
        val material = document.material(materialId) ?: return false
        val normalized = tags.map { it.trim().lowercase().take(16) }.filter { it.isNotEmpty() }.take(8).toSet()
        if (normalized == material.tags) return false
        val doc = document.copy(
            materials = document.materials.mapIndexed { i, m ->
                if (m.id == materialId) m.copy(tags = normalized) else m
            },
        )
        mutate { doc }
        return true
    }

    // ===================================================================== MATERIAL USAGE INSPECTOR (B9)

    fun materialUsage(materialId: Long): MaterialUsage {
        return document.materialUsage(materialId)
    }

    fun selectStrokesUsingMaterial(materialId: Long): Boolean {
        val layer = activeLayer() ?: return false
        val usage = document.materialUsage(materialId)
        if (usage.strokeCount == 0) {
            notice = "No strokes use this material"
            return false
        }
        val layerName = layer.name
        val ids = strokesOf(layer).filter { s ->
            materialForStroke(layer, s)?.id == materialId
        }.map { it.id }.toSet()
        selectedStrokeIds = ids
        notice = "${ids.size} stroke(s) on $layerName selected"
        return true
    }

    fun reassignStrokesUsingMaterial(materialId: Long, targetId: Long): Boolean {
        val material = document.material(materialId) ?: return false
        val target = document.material(targetId) ?: return false
        if (materialId == targetId) return false
        val layer = activeLayer() ?: return false
        var count = 0
        mutate { doc ->
            doc.editDrawing(layer.id, currentFrame) { list ->
                list.map { s ->
                    if (materialForStroke(layer, s)?.id == materialId) {
                        count++
                        // Ensure target is on the object's slots.
                        val obj = activeObject()
                        if (obj != null && targetId !in obj.materialIds) {
                            // handled below outside this map
                        }
                        s.copy(materialSlot = activeMaterialSlot())
                    } else {
                        s
                    }
                }
            }
        }
        if (count > 0) {
            // Ensure target slot exists.
            val obj = activeObject()
            if (obj != null && targetId !in obj.materialIds) {
                ensureSlotOnActiveObject(targetId)
            }
            notice = "Reassigned $count stroke(s) from ${material.name} to ${target.name}"
        } else {
            notice = "No strokes use ${material.name}"
        }
        return count > 0
    }

    // ===================================================================== PER-SLOT OVERRIDES (B8)

    fun setSlotOverride(objId: Long, slotIndex: Int, override: MaterialOverride?): Boolean {
        val obj = document.gpObject(objId) ?: return false
        if (slotIndex < 0 || slotIndex >= obj.materialIds.size) return false
        mutate { doc ->
            val nextOverrides = if (override == null) {
                obj.slotOverrides - slotIndex
            } else {
                obj.slotOverrides + (slotIndex to override)
            }
            doc.copy(
                objects = doc.objects.map {
                    if (it.id == objId) it.copy(slotOverrides = nextOverrides) else it
                },
            )
        }
        return true
    }

    fun clearSlotOverride(objId: Long, slotIndex: Int): Boolean {
        return setSlotOverride(objId, slotIndex, null)
    }

    // ===================================================================== MATERIAL-AWARE FILL GUARDS (B11)

    /** Refuses to fill when the active material has fill disabled. Called by fill paths before creating fill objects. */
    fun requireFillEnabled(material: Material? = null): Boolean {
        val m = material ?: activeMaterial() ?: return false
        if (!m.fillEnabled) {
            notice = "Enable fill on ${m.name} first"
            return false
        }
        return true
    }

    /** Refuses to create any stroke when the active material draws nothing. */
    fun requireMaterialDrawsAnything(): Boolean {
        val m = activeMaterial() ?: return false
        if (!m.strokeEnabled && !m.fillEnabled) {
            notice = "${m.name} draws nothing — enable stroke or fill"
            return false
        }
        return true
    }

    // --------------------------------------------------------------- layers

    fun selectLayer(id: Long) {
        val layer = document.layer(id) ?: return
        val owner = document.gpObjectOf(layer) ?: return
        activeObjectId = owner.id
        activeLayerId = id
        selectedStrokeIds = emptySet()
    }

    /** Adds a layer to the top of the active object. */
    fun addLayer() {
        val obj = activeObject()
        if (obj == null) {
            addObject()
            return
        }
        val id = nextLayerId++
        val name = "Layer"
        mutate { it.addLayer(name, id, obj.id) }
        activeObjectId = obj.id
        activeLayerId = id
        selectedStrokeIds = emptySet()
    }

    /**
     * Imports a tracing reference as its own object at the bottom of the
     * stack. Its single layer is not drawable; artwork goes on normal layers.
     */
    fun addImageLayer(
        path: String,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
    ) {
        val layerId = nextLayerId++
        val objectId = nextObjectId++
        val ref = ImageRef(path = path, x = x, y = y, width = width, height = height)
        val obj = GpObject(
            id = objectId,
            name = "Reference $objectId",
            layers = listOf(Layer(id = layerId, name = "Reference $layerId", image = ref)),
        )
        mutate { it.addObject(obj, atBottom = true) }
        notice = "Reference added under your objects — draw on a drawing layer"
    }

    /** Edits the active reference layer's placement or size. */
    fun updateReference(block: (ImageRef) -> ImageRef) {
        val layer = activeLayer() ?: return
        val image = layer.image ?: return
        mutate { it.updateLayer(layer.id) { l -> l.copy(image = block(image)) } }
    }

    fun removeActiveLayer() {
        val obj = activeObject() ?: return
        val layer = activeLayer() ?: return
        if (obj.layers.size <= 1) {
            notice = "An object needs at least one layer"
            return
        }
        mutate { it.removeLayer(layer.id) }
        activeLayerId = activeObject()?.layers?.lastOrNull()?.id ?: 0L
        selectedStrokeIds = emptySet()
    }

    /** Reorders a layer inside the active object (Up = higher draw order). */
    fun moveActiveLayer(delta: Int) {
        val layer = activeLayer() ?: return
        mutate { it.moveLayer(layer.id, delta) }
    }

    // -------------------------------------------------------------- objects

    /** Selects an object and keeps its current layer when possible. */
    fun selectObject(id: Long) {
        val obj = document.gpObject(id) ?: return
        val keepLayer = obj.layers.any { it.id == activeLayerId }
        activeObjectId = id
        selectedObjectIds = setOf(id)
        if (!keepLayer) activeLayerId = obj.layers.lastOrNull()?.id ?: 0L
        selectedStrokeIds = emptySet()
    }

    /** Adds/removes [id] from the multi-object selection used by Copy to Selected. */
    fun toggleObjectSelected(id: Long) {
        if (document.gpObject(id) == null) return
        val current = if (selectedObjectIds.isEmpty()) {
            setOfNotNull(activeObject()?.id)
        } else {
            selectedObjectIds
        }
        selectedObjectIds = if (id in current) {
            if (current.size <= 1) current else current - id
        } else {
            current + id
        }
    }

    fun isObjectSelected(id: Long): Boolean =
        id == activeObjectId || id in selectedObjectIds

    /** Creates a Grease Pencil object with one empty layer at the top. */
    fun addObject() {
        val objectId = nextObjectId++
        val layerId = nextLayerId++
        val obj = GpObject(
            id = objectId,
            name = "Group",
            layers = listOf(Layer(id = layerId, name = "Layer")),
        )
        mutate { it.addObject(obj) }
        activeObjectId = objectId
        selectedObjectIds = setOf(objectId)
        activeLayerId = layerId
        selectedStrokeIds = emptySet()
        notice = "Added Group $objectId"
    }

    /** Deletes an object with all its layers; the document keeps one object. */
    fun removeObject(id: Long) {
        if (document.objects.size <= 1) {
            notice = "A document needs at least one object"
            return
        }
        val existing = document.gpObject(id) ?: return
        val wasActive = activeObject()?.id == id
        mutate { it.removeObject(id) }
        selectedObjectIds = selectedObjectIds - id
        if (wasActive || document.gpObject(activeObjectId) == null) {
            val next = document.objects.last()
            activeObjectId = next.id
            activeLayerId = next.layers.lastOrNull()?.id ?: 0L
            selectedStrokeIds = emptySet()
        }
        if (selectedObjectIds.isEmpty()) selectedObjectIds = setOf(activeObjectId)
        notice = "Deleted ${existing.name}"
    }

    fun removeActiveObject() {
        activeObject()?.let { removeObject(it.id) }
    }

    /** Reorders the active object among objects (Up = closer to the front). */
    fun moveActiveObject(delta: Int) {
        val obj = activeObject() ?: return
        mutate { it.moveObject(obj.id, delta) }
    }

    /** Toggles UI-only collapse of an object's layer rows in the outliner. */
    fun toggleObjectCollapsed(id: Long) {
        collapsedIds = if (collapsedIds.contains(id)) collapsedIds - id else collapsedIds + id
    }

    /** True when [id] (object or collection) is collapsed in the outliner UI. */
    fun isCollapsed(id: Long): Boolean = collapsedIds.contains(id)

    /** Hides/shows every layer in an object, like Blender's object visibility. */
    fun toggleObjectVisible(id: Long) {
        mutate { doc ->
            doc.copy(
                objects = doc.objects.map {
                    if (it.id == id) it.copy(visible = !it.visible) else it
                },
            )
        }
    }

    /** Locks/unlocks every layer in an object for editing. */
    fun toggleObjectLocked(id: Long) {
        mutate { doc ->
            doc.copy(
                objects = doc.objects.map {
                    if (it.id == id) it.copy(locked = !it.locked) else it
                },
            )
        }
    }

    fun objectBounds(objectId: Long): Polygons.Bounds? = document.objectBounds(objectId)

    /**
     * World-space axis-aligned bounds of [objectId]'s strokes, including the
     * object's live location / rotation / scale. Used to draw the move box.
     */
    fun objectWorldBounds(objectId: Long): Bounds? {
        val obj = document.gpObject(objectId) ?: return null
        val local = document.objectBounds(objectId) ?: return null
        val corners = listOf(
            Vec2(local.minX, local.minY),
            Vec2(local.maxX, local.minY),
            Vec2(local.minX, local.maxY),
            Vec2(local.maxX, local.maxY),
        )
        var wMinX = Float.MAX_VALUE
        var wMinY = Float.MAX_VALUE
        var wMaxX = -Float.MAX_VALUE
        var wMaxY = -Float.MAX_VALUE
        for (c in corners) {
            val w = document.localToWorld(obj, c)
            if (w.x < wMinX) wMinX = w.x
            if (w.y < wMinY) wMinY = w.y
            if (w.x > wMaxX) wMaxX = w.x
            if (w.y > wMaxY) wMaxY = w.y
        }
        return Bounds(wMinX, wMinY, wMaxX, wMaxY)
    }

    /** True when [world] lies inside the active object's world-space box. */
    fun activeObjectBoxContains(world: Vec2): Boolean {
        val box = objectWorldBounds(activeObjectId) ?: return false
        return world.x >= box.minX && world.x <= box.maxX &&
            world.y >= box.minY && world.y <= box.maxY
    }

    /**
     * Applies a live object transform (location / rotation degrees / scale) to
     * the active object instead of baking into stored stroke points. The
     * object's own lock or an ancestor collection lock blocks it.
     */
    private fun transformActiveObject(block: (GpObject) -> GpObject, label: String): Boolean {
        val obj = activeObject() ?: return false
        if (document.isObjectLocked(obj)) {
            notice = "Object is locked"
            return false
        }
        val next = block(obj)
        if (next == obj) return false
        mutate { doc ->
            doc.copy(objects = doc.objects.map { if (it.id == obj.id) next else it })
        }
        notice = "$label ${obj.name}"
        return true
    }

    fun rotateActiveObject(degrees: Float): Boolean {
        val obj = activeObject() ?: return false
        return transformActiveObject({ it.copy(rotation = it.rotation + degrees) }, "Rotated")
    }

    fun flipActiveObject(horizontal: Boolean): Boolean {
        val obj = activeObject() ?: return false
        return transformActiveObject({ it ->
            it.copy(scale = Vec2(
                it.scale.x * (if (horizontal) -1f else 1f),
                it.scale.y * (if (horizontal) 1f else -1f),
            ))
        }, if (horizontal) "Flipped horizontally" else "Flipped vertically")
    }

    /** Moves the active object so its origin lands on ([x], [y]). */
    fun moveActiveObjectTo(x: Float, y: Float): Boolean {
        val obj = activeObject() ?: return false
        return transformActiveObject({ it.copy(location = Vec2(x, y)) }, "Moved")
    }

    /** Scales the active object to the requested size (relative to its local bounds). */
    fun resizeActiveObject(width: Float, height: Float): Boolean {
        val obj = activeObject() ?: return false
        val bounds = objectBounds(obj.id) ?: return false
        val sx = if (bounds.width > 0.001f) (width / bounds.width).coerceIn(0.01f, 100f) else 1f
        val sy = if (bounds.height > 0.001f) (height / bounds.height).coerceIn(0.01f, 100f) else 1f
        return transformActiveObject({ it.copy(scale = Vec2(sx, sy)) }, "Resized")
    }

    /**
     * Sets the active object's scale directly. The X scale may be negative
     * (scale X by -1 flips the object, like the tutorial's symmetry check).
     */
    fun setObjectScale(sx: Float, sy: Float): Boolean {
        val obj = activeObject() ?: return false
        val nsx = when {
            sx > 0f -> sx.coerceIn(0.01f, 100f)
            sx < 0f -> sx.coerceIn(-100f, -0.01f)
            else -> 0.01f
        }
        val nsy = sy.coerceIn(0.01f, 100f)
        return transformActiveObject({ it.copy(scale = Vec2(nsx, nsy)) }, "Resized")
    }

    /** Sets the active object's rotation directly (degrees). */
    fun setObjectRotation(degrees: Float): Boolean {
        val obj = activeObject() ?: return false
        return transformActiveObject({ it.copy(rotation = degrees) }, "Rotated")
    }

    // ------------------------------------------------ edit gestures: duplicate, flip, mirror

    /**
     * Duplicates the selected strokes (Tweak selection or Edit Mode picks).
     * Each copy is a new stroke appended to its owning layer.
     */
    fun duplicateSelectedStrokes(): Boolean {
        val ids = selectedStrokeIds.toList()
        if (ids.isEmpty()) {
            notice = "Select strokes first"
            return false
        }
        val base = document
        val layerOfStroke = HashMap<Long, Long>()
        val strokeById = HashMap<Long, Stroke>()
        for (layer in base.layers) {
            for (stroke in layer.strokes) {
                layerOfStroke[stroke.id] = layer.id
                strokeById[stroke.id] = stroke
            }
            for (drawing in layer.drawings) {
                for (stroke in drawing.strokes) {
                    layerOfStroke[stroke.id] = layer.id
                    strokeById[stroke.id] = stroke
                }
            }
        }
        val copiesByLayer = HashMap<Long, MutableList<Stroke>>()
        for (id in ids) {
            val source = strokeById[id] ?: continue
            val layerId = layerOfStroke[id] ?: continue
            copiesByLayer.getOrPut(layerId) { mutableListOf() }.add(duplicateStroke(source, newStrokeId()))
        }
        if (copiesByLayer.isEmpty()) {
            notice = "Select strokes first"
            return false
        }
        var next = base
        for ((layerId, copies) in copiesByLayer) {
            next = next.editDrawing(layerId, currentFrame) { list -> list + copies }
        }
        mutate { next }
        notice = "Duplicated ${ids.size} stroke(s)"
        return true
    }

    /**
     * Flips the selected strokes across their X axis (horizontal = true) or
     * their Y axis (horizontal = false). New geometry is stored on the
     * strokes themselves; selection is unchanged.
     */
    fun flipSelectedStrokes(horizontal: Boolean): Boolean {
        val ids = selectedStrokeIds.toSet()
        if (ids.isEmpty()) {
            notice = "Select strokes first"
            return false
        }
        val base = document
        val layerOfStroke = HashMap<Long, Long>()
        val flippedById = HashMap<Long, Stroke>()
        for (layer in base.layers) {
            for (stroke in layer.strokes) {
                layerOfStroke[stroke.id] = layer.id
                if (stroke.id in ids) flippedById[stroke.id] = flipStroke(stroke, horizontal)
            }
            for (drawing in layer.drawings) {
                for (stroke in drawing.strokes) {
                    layerOfStroke[stroke.id] = layer.id
                    if (stroke.id in ids) flippedById[stroke.id] = flipStroke(stroke, horizontal)
                }
            }
        }
        if (flippedById.isEmpty()) {
            notice = "Select strokes first"
            return false
        }
        val layers = flippedById.keys.mapNotNull { layerOfStroke[it] }.distinct()
        var next = base
        for (layerId in layers) {
            next = next.editDrawing(layerId, currentFrame) { list ->
                list.map { stroke -> flippedById[stroke.id] ?: stroke }
            }
        }
        mutate { next }
        notice = "Flipped ${flippedById.size} stroke(s)"
        return true
    }

    /**
     * Toggles the object's Mirror modifier. Enabling it stores a mirrored
     * copy of every stroke of the object's layers (each copy appended to
     * its layer). Applying (toggling off) just clears the flag; the copies
     * stay as real strokes.
     */
    fun toggleObjectMirror(): Boolean {
        val obj = activeObject() ?: return false
        if (obj.mirror) {
            val next = obj.copy(mirror = false)
            mutate { doc ->
                doc.copy(objects = doc.objects.map { if (it.id == obj.id) next else it })
            }
            notice = "Mirror applied"
            return true
        }
        val base = document
        val axisX = obj.location.x
        val objLayerIds = obj.layers.map { it.id }
        val copiesByLayer = HashMap<Long, MutableList<Stroke>>()
        for (layer in base.layers) {
            if (layer.id !in objLayerIds) continue
            for (stroke in layer.strokes) {
                copiesByLayer.getOrPut(layer.id) { mutableListOf() }
                    .add(duplicateStroke(mirrorStrokeX(stroke, axisX), newStrokeId()))
            }
            for (drawing in layer.drawings) {
                for (stroke in drawing.strokes) {
                    copiesByLayer.getOrPut(layer.id) { mutableListOf() }
                        .add(duplicateStroke(mirrorStrokeX(stroke, axisX), newStrokeId()))
                }
            }
        }
        if (copiesByLayer.values.all { it.isEmpty() }) {
            notice = "Object has no strokes to mirror"
            return false
        }
        var next = base
        for ((layerId, copies) in copiesByLayer) {
            next = next.editDrawing(layerId, currentFrame) { list -> list + copies }
        }
        val nextObj = obj.copy(mirror = true)
        next = next.copy(objects = next.objects.map { if (it.id == obj.id) nextObj else it })
        mutate { next }
        notice = "Mirror on"
        return true
    }

    /**
     * Bakes the active object's transform (location, rotation, scale) into
     * its stroke points, then resets the object to identity. Use after
     * flipping by scaling X by -1 or applying a scale.
     */
    fun applyActiveObjectTransform(): Boolean {
        val obj = activeObject() ?: return false
        if (obj.location == Vec2.ZERO && obj.rotation == 0f && obj.scale == Vec2(1f, 1f)) {
            notice = "Transform already applied"
            return false
        }
        val base = document
        val layerIds = obj.layers.map { it.id }
        var next = base
        for (layerId in layerIds) {
            next = next.editDrawing(layerId, currentFrame) { list ->
                list.map { stroke -> stroke.copy(
                    points = stroke.points.map { p -> p.copy(position = bakePoint(obj, p.position)) },
                    holes = stroke.holes.map { hole ->
                        hole.map { p -> p.copy(position = bakePoint(obj, p.position)) }
                    },
                    curve = stroke.curve?.let { curve ->
                        curve.copy(points = curve.points.map { cp ->
                            cp.copy(
                                position = bakeVec2(obj, cp.position),
                                left = bakeVec2(obj, cp.left),
                                right = bakeVec2(obj, cp.right),
                            )
                        })
                    },
                ) }
            }
        }
        val reset = obj.copy(location = Vec2.ZERO, rotation = 0f, scale = Vec2(1f, 1f))
        next = next.copy(objects = next.objects.map { if (it.id == obj.id) reset else it })
        mutate { next }
        notice = "Transform applied"
        return true
    }

    private fun bakePoint(obj: GpObject, p: Vec3): Vec3 {
        val world = document.localToWorld(obj, Vec2(p.x, p.y))
        return Vec3(world.x, world.y, p.z)
    }

    private fun bakeVec2(obj: GpObject, v: Vec2): Vec2 {
        return document.localToWorld(obj, v)
    }

    // --------------------------------------------------------------- rename

    fun renameLayer(id: Long, name: String) {
        val clean = name.trim().take(64)
        if (clean.isEmpty() || document.layer(id) == null) return
        if (document.layer(id)?.name == clean) return
        mutate { it.updateLayer(id) { layer -> layer.copy(name = clean) } }
        notice = "Renamed to $clean"
    }

    fun renameObject(id: Long, name: String) {
        val clean = name.trim().take(64)
        if (clean.isEmpty() || document.gpObject(id) == null) return
        if (document.gpObject(id)?.name == clean) return
        mutate { doc ->
            doc.copy(
                objects = doc.objects.map {
                    if (it.id == id) it.copy(name = clean) else it
                },
            )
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

    /** Layer-level "Use Mask" toggle: keeps the mask list but disables or enables it. */
    fun setActiveLayerUseMasks(enabled: Boolean) {
        val layer = activeLayer() ?: return
        mutate { it.updateLayer(layer.id) { l -> l.copy(useMasks = enabled) } }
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

    /** Sets the expansion (grow/shrink in pixels) of one mask entry. */
    fun setLayerMaskExpansion(maskLayerId: Long, expansion: Float) {
        updateActiveLayerMasks { masks ->
            masks.map { if (it.layerId == maskLayerId) it.copy(expansion = expansion) else it }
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
        if (materialForStroke(layer, stroke)?.locked == true) {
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
        ) { stroke -> materialForStroke(layer, stroke)?.locked == true }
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
            val material = stroke?.let { materialForStroke(layer, it) }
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
        if (selected.any { materialForStroke(layer, it)?.locked == true }) {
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
            materialSlot = selected.first().materialSlot,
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

    // ---------------------------------------------------------------- erase

    private var eraseBase: Document? = null
    private var eraseLayerId: Long? = null
    private var eraseFrame: Int = 1

    /** Starts one erase drag; the whole drag commits as a single undo step. */
    fun beginEraseDrag(): Boolean {
        val layer = activeLayer() ?: return false
        if (layerLocked(layer)) {
            notice = "Layer is locked"
            return false
        }
        if (layer.isReference) {
            notice = "Reference layer — draw on a drawing layer"
            return false
        }
        eraseBase = document
        eraseLayerId = layer.id
        eraseFrame = currentFrame
        return true
    }

    /** Finishes an erase drag, adding one undo step only if something changed. */
    fun endEraseDrag() {
        val base = eraseBase ?: return
        eraseBase = null
        eraseLayerId = null
        if (document !== base) pushUndo(base)
    }

    /** Aborts an in-progress erase drag and restores the pre-drag document. */
    fun cancelEraseDrag() {
        val base = eraseBase ?: return
        eraseBase = null
        eraseLayerId = null
        if (document !== base) {
            document = base
            revision++
        }
    }

    /** One-shot erase convenience used by callers without their own drag state. */
    fun eraseAt(world: Vec2, radius: Float) {
        if (eraseBase == null) {
            if (!beginEraseDrag()) return
            eraseAt(world, world, radius)
            endEraseDrag()
            return
        }
        eraseAt(world, world, radius)
    }

    /**
     * Geometry-level erase along the capsule from [from] to [to]. The edit
     * stays uncommitted until [endEraseDrag], so a whole finger drag shares
     * one undo step and erasing nothing adds none.
     */
    fun eraseAt(from: Vec2, to: Vec2, radius: Float) {
        val layerId = eraseLayerId ?: return
        val frame = eraseFrame
        val layer = document.layer(layerId) ?: return
        var changed = false
        val rebuilt = ArrayList<Stroke>(strokesOf(layer).size)
        for (stroke in strokesOf(layer)) {
            val material = materialForStroke(layer, stroke)
            if (material?.locked == true) {
                rebuilt.add(stroke)
                continue
            }
            val result = EraserGeometry.eraseStroke(
                stroke = stroke,
                from = from,
                to = to,
                radius = radius,
                newId = { newStrokeId() },
            )
            if (result.changed) changed = true
            rebuilt.addAll(result.strokes)
        }
        if (!changed) return
        val result = rebuilt.toList()
        document = document.editDrawing(layerId, frame) { result }
        revision++
        selectedStrokeIds = selectedStrokeIds.intersect(result.map { it.id }.toSet())
    }

    // ------------------------------------------------------------- airbrush

    private var airbrushBase: Document? = null
    private var airbrushLayerId: Long? = null
    private var airbrushFrame: Int = 1
    private var airbrushSlot: Int = 0

    /**
     * Starts one airbrush spray stroke. Refuses locked layers, reference
     * layers and locked materials before any particles are emitted.
     */
    fun beginAirbrushStroke(): Boolean {
        val layer = activeLayer() ?: return false
        if (layerLocked(layer)) {
            notice = "Layer is locked"
            return false
        }
        if (layer.isReference) {
            notice = "Reference layer — draw on a drawing layer"
            return false
        }
        if (activeMaterial()?.locked == true) {
            notice = "Material is locked"
            return false
        }
        val slot = prepareActiveMaterialForNewStroke()
        val probe = Stroke(id = 0L, points = emptyList(), materialSlot = slot)
        if (materialForStroke(layer, probe)?.locked == true) {
            notice = "Material is locked"
            return false
        }
        airbrushBase = document
        airbrushLayerId = layer.id
        airbrushFrame = currentFrame
        airbrushSlot = slot
        return true
    }

    fun airbrushMaterialSlot(): Int = airbrushSlot

    /** Appends sprayed dots live; the drag's single undo step is pushed at end. */
    fun appendAirbrushStrokes(strokes: List<Stroke>) {
        if (airbrushBase == null || strokes.isEmpty()) return
        val layerId = airbrushLayerId ?: return
        var next = document
        for (stroke in strokes) {
            next = next.addStroke(stroke, layerId, airbrushFrame)
        }
        if (next !== document) {
            document = next
            revision++
        }
    }

    /** Finishes one airbrush drag as a single undo step. */
    fun endAirbrushStroke() {
        val base = airbrushBase ?: return
        airbrushBase = null
        airbrushLayerId = null
        if (document !== base) pushUndo(base)
    }

    /** Aborts an in-progress airbrush stroke and restores the pre-drag document. */
    fun cancelAirbrushStroke() {
        val base = airbrushBase ?: return
        airbrushBase = null
        airbrushLayerId = null
        if (document !== base) {
            document = base
            revision++
        }
    }

    /** Geometry a Fill release would create. Shared by fill and live preview. */
    private data class FillTarget(
        val outer: List<StrokePoint>,
        val holes: List<List<StrokePoint>>,
        val insertAt: Int = 0,
        val touchesBorder: Boolean = false,
    )

    /** Records the world-space viewport so Limit to Viewport can clip fills. */
    fun updateFillViewport(min: Vec2, max: Vec2) {
        val bounds = Polygons.Bounds(minX = min.x, minY = min.y, maxX = max.x, maxY = max.y)
        if (bounds.width <= 0f || bounds.height <= 0f) return
        if (fillViewportWorld == bounds) return
        fillViewportWorld = bounds
    }

    /** Boundary strokes collected according to Boundary and Layers settings. */
    private fun fillBoundaryStrokes(): List<Stroke> {
        val obj = activeObject() ?: return emptyList()
        val layerList = obj.layers
        val activeLayerNow = activeLayer()
        val activeIndex = layerList.indexOfFirst { it.id == activeLayerNow?.id }
        val chosenLayers: List<Layer> = when (fillSettings.layers) {
            FillLayers.VISIBLE -> layerList.filter { document.isLayerVisible(it) }
            FillLayers.ACTIVE -> listOfNotNull(activeLayerNow)
            FillLayers.ABOVE -> if (activeIndex >= 0 && activeIndex + 1 < layerList.size) {
                listOf(layerList[activeIndex + 1])
            } else {
                emptyList()
            }
            FillLayers.BELOW -> if (activeIndex > 0) listOf(layerList[activeIndex - 1]) else emptyList()
            FillLayers.ALL_ABOVE -> if (activeIndex >= 0) {
                layerList.subList(activeIndex + 1, layerList.size).filter { document.isLayerVisible(it) }
            } else {
                layerList.filter { document.isLayerVisible(it) }
            }
            FillLayers.ALL_BELOW -> if (activeIndex >= 0) {
                layerList.subList(0, activeIndex).filter { document.isLayerVisible(it) }
            } else {
                layerList.filter { document.isLayerVisible(it) }
            }
        }
        val out = ArrayList<Stroke>()
        val threshold = fillSettings.ignoreTransparentThreshold.coerceIn(0f, 1f)
        for (layer in chosenLayers) {
            if (layer.isReference) continue
            if (!document.isLayerVisible(layer)) continue
            // Only the visible current key supplies boundaries, never strokes
            // from other frames of the timeline.
            for (stroke in strokesOf(layer)) {
                if (stroke.fillGuide) {
                    if (fillSettings.boundary == FillBoundary.STROKES) continue
                    // Guides are auxiliary boundary lines in All / Edit Lines.
                    out.add(stroke)
                    continue
                }
                if (stroke.fillOnly) continue
                if (fillSettings.boundary == FillBoundary.EDIT_LINES) continue
                if (fillSettings.ignoreTransparent) {
                    val style = resolveStrokeStyle(document, obj, stroke, layer)
                    val material = style.material ?: continue
                    if (!material.visible || !material.strokeEnabled) continue
                    val alpha = material.strokeAlpha.coerceIn(0f, 1f) *
                        stroke.settings.opacity.coerceIn(0f, 1f) *
                        layer.lineOpacity.coerceIn(0f, 1f)
                    if (alpha < threshold) continue
                }
                out.add(stroke)
            }
        }
        return out
    }

    private fun fillOptions(): RegionFillOptions =
        RegionFillOptions.from(fillSettings).copy(mergeSeeds = true)

    private fun samplePathSeeds(path: List<Vec2>): List<Vec2> {
        if (path.size <= 1) return path
        val cumulative = FloatArray(path.size)
        for (i in 1 until path.size) {
            val dx = path[i].x - path[i - 1].x
            val dy = path[i].y - path[i - 1].y
            cumulative[i] = cumulative[i - 1] + sqrt(dx * dx + dy * dy)
        }
        val total = cumulative.last()
        if (total <= 1e-4f) return listOf(path.first())
        val maxSeeds = 96
        val count = (path.size).coerceAtMost(maxSeeds)
        val step = total / (count - 1).coerceAtLeast(1)
        val out = ArrayList<Vec2>(count)
        var seg = 1
        for (n in 0 until count) {
            val d = if (count == 1) 0f else (n * step).coerceAtMost(total)
            while (seg < path.size - 1 && cumulative[seg] < d) seg++
            val a = path[seg - 1]
            val b = path[seg]
            val span = (cumulative[seg] - cumulative[seg - 1]).coerceAtLeast(1e-6f)
            val t = ((d - cumulative[seg - 1]) / span).coerceIn(0f, 1f)
            out.add(Vec2(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t))
        }
        return out.distinct()
    }

    private fun fillRegionsAtSeeds(
        seeds: List<Vec2>,
        extraStrokes: List<Stroke> = emptyList(),
    ): List<FillTarget> {
        val strokes = fillBoundaryStrokes() + extraStrokes
        if (seeds.isEmpty() || strokes.isEmpty()) return emptyList()
        var regions = RegionFill.findRegions(strokes, seeds, fillOptions())
        if (regions.isEmpty()) return emptyList()
        // Limit to Viewport clips the resulting fill geometry.
        val viewport = fillViewportWorld
        if (fillSettings.limitToViewport && viewport != null) {
            regions = regions.mapNotNull { region ->
                val outer = Polygons.clipToRect(
                    region.outer, viewport.minX, viewport.minY, viewport.maxX, viewport.maxY,
                )
                if (outer.size < 3) return@mapNotNull null
                val holes = region.holes.mapNotNull { hole ->
                    Polygons.clipToRect(hole, viewport.minX, viewport.minY, viewport.maxX, viewport.maxY)
                        .takeIf { it.size >= 3 }
                }
                region.copy(outer = outer, holes = holes)
            }
        }
        val inverted = fillSettings.direction == FillDirection.INVERTED
        return regions.filter { region ->
            region.outer.size >= 3 && (inverted || !region.touchesBorder)
        }.map { region ->
            val z = activeStrokes().firstOrNull()?.points?.firstOrNull()?.position?.z ?: 0f
            FillTarget(
                outer = region.outer.map { StrokePoint(Vec3(it.x, it.y, z), 1f) },
                holes = region.holes.map { hole ->
                    hole.map { StrokePoint(Vec3(it.x, it.y, z), 1f) }
                },
                insertAt = 0,
                touchesBorder = region.touchesBorder,
            )
        }
    }

    private fun refreshFillAids() {
        if (!fillSettings.showGapAids || fillSettings.gapSize <= 0f) {
            if (fillGapAids.isNotEmpty()) fillGapAids = emptyList()
            return
        }
        val strokes = fillBoundaryStrokes()
        val aids = RegionFill.gapBridges(strokes, fillSettings.gapSize, fillOptions())
        if (aids != fillGapAids) fillGapAids = aids
    }

    /** Outlines the region under the cursor while the Fill tool is held. */
    fun previewFillAt(world: Vec2) {
        previewFillPath(listOf(world))
    }

    /**
     * Freehand Fill loops use the dragged path itself as a temporary closed
     * boundary (the dotted preview); open drag paths across existing regions
     * supply seeds along the path instead.
     */
    private fun fillRegionsForPath(path: List<Vec2>): List<FillTarget> {
        if (FreehandFill.isClosedLoop(path)) {
            val z = activeStrokes().firstOrNull()?.points?.firstOrNull()?.position?.z ?: 0f
            val boundary = listOf(FreehandFill.toBoundaryStroke(path, z))
            return fillRegionsAtSeeds(FreehandFill.interiorSeeds(path), boundary)
        }
        return fillRegionsAtSeeds(samplePathSeeds(path))
    }

    /** Outlines the regions a drag path would fill. */
    fun previewFillPath(path: List<Vec2>) {
        val regions = fillRegionsForPath(path)
        fillPreviewRegions = regions.map { target ->
            RegionFill.Region(
                outer = target.outer.map { it.xy() },
                holes = target.holes.map { hole -> hole.map { it.xy() } },
                touchesBorder = target.touchesBorder,
            )
        }
        fillPreview = fillPreviewRegions.firstOrNull()?.outer
        refreshFillAids()
    }

    fun clearFillPreview() {
        fillPreview = null
        fillPreviewRegions = emptyList()
    }

    /** Creates a fill-enabled material when the document has none yet. */
    private fun addMaterialForFill(): Material {
        val base = Material(
            id = 0L,
            name = "Material",
            strokeColorArgb = 0xFF141414.toInt(),
            fillColorArgb = 0xFFC9CCD2.toInt(),
            strokeEnabled = true,
            fillEnabled = true,
            lineType = LineType.LINE,
        )
        val stored = addStoredMaterial(base)
        notice = "Created ${stored.name} for fill"
        return stored
    }

    /** Adds an auxiliary Fill Guide line on the active layer. */
    fun addFillGuideStroke(path: List<Vec2>): Boolean {
        val layer = activeLayer() ?: return false
        if (layerLocked(layer)) {
            notice = "Layer is locked"
            return false
        }
        if (layer.isReference) {
            notice = "Reference layer — draw on a drawing layer"
            return false
        }
        if (path.size < 2) {
            notice = "Drag a guide line with Fill Guide on"
            return false
        }
        val first = path.first()
        val last = path.last()
        val dx = first.x - last.x
        val dy = first.y - last.y
        val closed = path.size >= 3 && dx * dx + dy * dy < 25f
        val guide = Stroke(
            id = newStrokeId(),
            points = path.map { StrokePoint(Vec3(it.x, it.y, 0f), 1f) },
            settings = com.abhiproooo.cosmos.core.StrokeSettings(width = 2f, colorArgb = 0xFF6A9FD8.toInt()),
            materialSlot = activeMaterialSlot().coerceAtLeast(0),
            closed = closed,
            fillGuide = true,
        )
        mutate { doc -> doc.editDrawing(layer.id, currentFrame) { strokes -> strokes + guide } }
        notice = "Fill guide added"
        return true
    }

    fun removeFillGuides(): Boolean {
        val layer = activeLayer() ?: return false
        val count = strokesOf(layer).count { it.fillGuide }
        if (count == 0) {
            notice = "No fill guides on this layer"
            return false
        }
        mutate { doc ->
            doc.editDrawing(layer.id, currentFrame) { strokes -> strokes.filterNot { it.fillGuide } }
        }
        notice = "Removed $count fill guide(s)"
        return true
    }

    /**
     * Fill tool. A tap fills the enclosed region under the cursor; dragging
     * across multiple enclosed regions fills all of them in one operation with
     * internal borders removed. Direction Inverted fills the area outside
     * boundaries; layers, boundary type, solver, gaps, precision, dilation,
     * simplification and viewport clipping follow [fillSettings].
     */
    fun fillAt(world: Vec2): Boolean = fillAtPath(listOf(world))

    fun fillAtPath(path: List<Vec2>): Boolean {
        val layer = activeLayer() ?: return false
        if (layerLocked(layer)) {
            notice = "Layer is locked"
            return false
        }
        if (layer.isReference) {
            notice = "Reference layer — draw on a drawing layer"
            return false
        }
        if (fillGuideMode) return addFillGuideStroke(path)

        val material = activeEffectiveMaterial() ?: addMaterialForFill()
        if (material.locked) {
            notice = "Material is locked"
            return false
        }
        // B11: refuse to fill when the active material has fill disabled.
        if (!requireFillEnabled(material)) return false

        val targets = fillRegionsForPath(path)
        if (targets.isEmpty()) {
            notice = "No closed region under cursor"
            return false
        }
        val drawing = strokesOf(layer)
        val slot = prepareActiveMaterialForNewStroke()
        val fills = ArrayList<Stroke>()
        for (target in targets) {
            val fill = Stroke(
                id = newStrokeId(),
                points = target.outer,
                settings = com.abhiproooo.cosmos.core.StrokeSettings(
                    width = 0f,
                    colorArgb = material.fillColorArgb,
                ),
                materialSlot = slot,
                closed = true,
                fillOnly = true,
                holes = target.holes,
            )
            val duplicate = drawing.any {
                it.fillOnly && it.points == fill.points && it.holes == fill.holes
            } || fills.any { it.points == fill.points && it.holes == fill.holes }
            if (!duplicate) fills.add(fill)
        }
        if (fills.isEmpty()) {
            notice = "Region already filled"
            return false
        }
        val removeGuides = fillSettings.autoRemoveFillGuides
        mutate { doc ->
            doc.editDrawing(layer.id, currentFrame) { strokes ->
                val list = strokes.toMutableList()
                if (removeGuides) list.removeAll { it.fillGuide }
                if (list.none { existing -> fills.any { it.id == existing.id } }) {
                    val insert = targets.firstOrNull()?.insertAt?.coerceIn(0, list.size) ?: 0
                    list.addAll(insert, fills)
                }
                list
            }
        }
        notice = if (fills.size == 1) {
            "Filled with ${material.name}"
        } else {
            "Filled ${fills.size} regions with ${material.name}"
        }
        return true
    }

    /**
     * Legacy free-loop entry point retained for callers: Fill now treats the
     * drawn path as a sequence of seeds, matching Blender's click-drag fill.
     */
    fun createFillLoop(loop: List<Vec2>): Boolean {
        val result = fillAtPath(loop)
        fillLoop = emptyList()
        return result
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
        val resolved = materialForStroke(layer, hit) ?: return false
        // Pure selection change; slot append happens lazily on next stroke (A1/A2).
        selectMaterial(resolved.id)
        notice = "Picked ${resolved.name}"
        return true
    }

    /**
     * Eyedropper with slot ensure: samples the resolved material under cursor,
     * selects it, and if it isn't on the active object, appends the slot
     * (undoable) so new strokes use it (B12).
     */
    fun sampleMaterialAt(world: Vec2, radius: Float, ensureSlot: Boolean = true): Boolean {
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
        val resolved = materialForStroke(layer, hit) ?: return false
        setActiveMaterial(resolved.id, ensureSlot = ensureSlot)
        notice = "Picked ${resolved.name}"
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
                val mid = (pa + pb) * 0.5f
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
                ) { stroke -> materialForStroke(layer, stroke)?.locked == true }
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

    /** Restores the pre-drag document and drops an in-progress tweak drag. */
    fun cancelTweakDrag() {
        val base = tweakBase ?: return
        tweakBase = null
        tweakOrigin = null
        if (document !== base) {
            document = base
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
        val objId = activeObjectId
        val baseObj = base.gpObject(objId) ?: return
        if (base.isObjectLocked(baseObj)) return
        // Apply the drag's scale/rotation live to the active object's transform
        // instead of baking into stored stroke points. Each frame is computed
        // relative to the drag's snapshot so values never accumulate.
        document = base.copy(objects = base.objects.map { it ->
            if (it.id == objId) it.copy(
                rotation = baseObj.rotation + rotation,
                scale = Vec2(baseObj.scale.x * scaleX, baseObj.scale.y * scaleY),
            ) else it
        })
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

    // ------------------------------------------------------- object move

    /** State for dragging the whole active object in the viewport. */
    private var objectMoveBase: Document? = null
    private var objectMoveOrigin: Vec2? = null

    /**
     * Finds an object whose drawn content is within [radius] world units of [world],
     * accounting for each object's live transform. Searches top-to-bottom so
     * overlapping art picks the object drawn in front. Returns the object's id or null.
     */
    fun findObjectAt(world: Vec2, radius: Float): Long? {
        val r2 = radius * radius
        for (obj in document.objects.asReversed()) {
            if (!document.isObjectVisible(obj)) continue
            // Convert the tap point into the object's local space so we test
            // against stored (un-transformed) stroke points.
            val local = document.worldToLocal(obj, world)
            for (layer in obj.layers.asReversed()) {
                if (!document.isLayerVisible(layer)) continue
                for (stroke in document.allStrokesOf(layer)) {
                    for (p in stroke.expandedPoints()) {
                        val dx = p.position.x - local.x
                        val dy = p.position.y - local.y
                        if (dx * dx + dy * dy <= r2) return obj.id
                    }
                }
            }
        }
        return null
    }

    /** Selects [objectId] and clears stroke selection. */
    fun selectObjectOnly(id: Long) {
        val obj = document.gpObject(id) ?: return
        activeObjectId = id
        selectedObjectIds = setOf(id)
        val keepLayer = obj.layers.any { it.id == activeLayerId }
        if (!keepLayer) activeLayerId = obj.layers.lastOrNull()?.id ?: 0L
        selectedStrokeIds = emptySet()
        notice = "Object selected: ${obj.name} · drag moves it"
    }

    /** Starts dragging the whole active object from [world]. */
    fun beginObjectMove(world: Vec2): Boolean {
        val obj = activeObject() ?: return false
        if (document.isObjectLocked(obj)) {
            notice = "Object is locked"
            return false
        }
        // Remember where the finger touched down. The object moves by the
        // finger's travel from this point, so grabbing anywhere inside the
        // selection box keeps the art under the finger without a jump.
        objectMoveBase = document
        objectMoveOrigin = world
        return true
    }

    /** Translates the active object by the drag delta, live. */
    fun dragObjectMove(world: Vec2) {
        val base = objectMoveBase ?: return
        val origin = objectMoveOrigin ?: return
        val obj = activeObject() ?: return
        val dx = world.x - origin.x
        val dy = world.y - origin.y
        if (abs(dx) < 1e-4f && abs(dy) < 1e-4f) return
        document = base.copy(objects = base.objects.map { it ->
            if (it.id == obj.id) it.copy(location = Vec2(it.location.x + dx, it.location.y + dy)) else it
        })
        revision++
    }

    /** Commits the object move as one undo step. */
    fun endObjectMove() {
        val base = objectMoveBase ?: return
        objectMoveBase = null
        objectMoveOrigin = null
        if (document !== base) pushUndo(base)
    }

    /** Restores the pre-drag document and drops the object move. */
    fun cancelObjectMove() {
        val base = objectMoveBase ?: return
        objectMoveBase = null
        objectMoveOrigin = null
        document = base
        revision++
    }

    /** True when the whole active object is being dragged. */
    fun isObjectMoveActive(): Boolean = objectMoveBase != null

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
        val result = try {
            NativeLib.trimStrokes(
                strokes = before,
                lassoX = lassoX,
                lassoY = lassoY,
                threshold = trimThreshold.coerceAtLeast(0f),
                flatCaps = trimFlatCaps,
                locked = { it -> materialForStroke(layer, it)?.locked == true },
            )
        } catch (e: Exception) {
            notice = "Trim failed: ${e.message}"
            return
        }.map { s ->
            if (s.id == 0L) {
                s.copy(id = newStrokeId(), curve = null, smooth = false)
            } else {
                s
            }
        }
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
            val result = try {
                NativeLib.carveStrokes(
                    strokes = before,
                    lassoX = lassoX,
                    lassoY = lassoY,
                    fills = { stroke ->
                        stroke.fillOnly || materialForStroke(layer, stroke)?.fillEnabled == true
                    },
                    outlines = { stroke ->
                        materialForStroke(layer, stroke)?.strokeEnabled == true
                    },
                    locked = { it -> materialForStroke(layer, it)?.locked == true },
                )
            } catch (e: Exception) {
                notice = "Carve failed: ${e.message}"
                return
            }.map { s ->
                if (s.id == 0L) {
                    s.copy(id = newStrokeId(), curve = null, smooth = false)
                } else {
                    s
                }
            }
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
        val obj = document.gpObject(activeObjectId)
        if (obj == null) {
            val owner = document.layer(activeLayerId)?.let { document.gpObjectOf(it) }
                ?: document.objects.lastOrNull()
            activeObjectId = owner?.id ?: 0L
            activeLayerId = if (owner?.layers?.any { it.id == activeLayerId } == true) {
                activeLayerId
            } else {
                owner?.layers?.lastOrNull()?.id ?: 0L
            }
        } else if (obj.layers.none { it.id == activeLayerId }) {
            activeLayerId = obj.layers.lastOrNull()?.id ?: 0L
        }
        if (document.material(activeMaterialId) == null) {
            activeMaterialId = document.materials.firstOrNull()?.id ?: 1L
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
