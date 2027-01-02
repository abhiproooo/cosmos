package com.abhiproooo.cosmos.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.abhiproooo.cosmos.core.AirbrushParticleAccumulator
import com.abhiproooo.cosmos.core.CanvasPointerAction
import com.abhiproooo.cosmos.core.CanvasPointerEvent
import com.abhiproooo.cosmos.core.CanvasPointerRouter
import com.abhiproooo.cosmos.core.CanvasPointerTool
import com.abhiproooo.cosmos.core.CanvasToolAction
import com.abhiproooo.cosmos.core.CanvasGestureAction
import com.abhiproooo.cosmos.core.Mat4
import com.abhiproooo.cosmos.core.MirrorModifier
import com.abhiproooo.cosmos.core.MultiFingerTapGestureDetector
import com.abhiproooo.cosmos.core.mirrorStrokeX
import com.abhiproooo.cosmos.core.CurveStroke
import com.abhiproooo.cosmos.core.Stroke
import com.abhiproooo.cosmos.core.StrokeClose
import com.abhiproooo.cosmos.core.StrokeMode
import com.abhiproooo.cosmos.core.StrokePoint
import com.abhiproooo.cosmos.core.StrokeSettings
import com.abhiproooo.cosmos.core.StrokeResampler
import com.abhiproooo.cosmos.core.StrokeSimplifier
import com.abhiproooo.cosmos.core.Vec2
import com.abhiproooo.cosmos.core.Vec3
import com.abhiproooo.cosmos.core.expandedPoints
import com.abhiproooo.cosmos.render.gl.CanvasRenderer
import java.io.File
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
import kotlin.math.sqrt

/** Observable screen-space position for the Eraser/Smooth Brush outline. */
class BrushCursorState {
    var x by mutableFloatStateOf(0f)
    var y by mutableFloatStateOf(0f)
    var radiusPx by mutableFloatStateOf(0f)
    var visible by mutableStateOf(false)
    var previewToken by mutableIntStateOf(0)

    fun show(screenX: Float, screenY: Float, radius: Float) {
        x = screenX
        y = screenY
        radiusPx = radius
        visible = true
    }

    fun hide() {
        visible = false
    }

    fun pulsePreview() {
        previewToken++
    }
}

/**
 * Canvas surface. One finger runs the active tool; two fingers pan and zoom.
 *
 * Every rail tool has a real implementation here: freehand brush, point
 * eraser, fill object creation, shape tools, four selection modes, eyedropper
 * and the 2D cursor.
 */
@SuppressLint("ViewConstructor")
class CanvasView(
    context: Context,
    private val state: EditorState,
) : GLSurfaceView(context) {

    private val camera = Camera()
    private val scene = SceneRenderer()

    private var surfaceWidth = 1
    private var surfaceHeight = 1

    /** Keeps hairlines visible when zoomed out; 1.5dp in screen pixels. */
    private val minStrokeScreenPx = 1.5f * resources.displayMetrics.density

    @Volatile
    private var activeStroke: Stroke? = null

    private val activePoints = ArrayList<StrokePoint>(512)
    private var activeStrokeId = 0L
    private var activeSettings: StrokeSettings? = null
    private var activeMaterialSlot = 0

    // Stabilize Stroke: delays and corrects point locations to reduce jitter.
    // stabilizeTarget = where the finger/stylus is right now.
    // stabilizePosition = where the stroke point actually goes (lags behind target).
    private var stabilizeTarget: Vec2? = null
    private var stabilizePosition: Vec2? = null
    private var stabilizeLastPoint: Vec2? = null

    /** Last freehand sample added to the stroke, used by brush Spacing. */
    private var lastSampleWorld: Vec2? = null

    private var polylinePoints = ArrayList<StrokePoint>()
    private var lastPolylineTap = 0L

    private var downScreenX = 0f
    private var downScreenY = 0f
    private var lastScreenX = 0f
    private var lastScreenY = 0f
    private var downWorld = Vec2.ZERO
    private var marqueeScreen = ArrayList<Vec2>()

    private var gesturing = false
    /** A pinch/gesture owns the pointers until the last finger lifts. */
    private var gestureLocked = false
    private var lastCentroidX = 0f
    private var lastCentroidY = 0f
    private var lastSpan = 0f
    private var gestureTravelPx = 0f
    private var gestureSlopReached = false
    private val gestureTouchSlopPx by lazy {
        ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    }
    private var lastFillPreview: Vec2? = null

    /** Free loop fill: points captured while dragging with the Fill tool. */
    private var fillLoopPoints = ArrayList<Vec2>()

    /** Previous erase capsule end; null when no erase drag is active. */
    private var lastEraseWorld: Vec2? = null

    /** Previous smooth-brush position; null when no smooth drag is active. */
    private var lastSmoothWorld: Vec2? = null

    /** Screen-space cursor outline state observed by the Compose overlay. */
    val brushCursor = BrushCursorState()

    /** Two-finger undo / three-finger redo detector. */
    private val tapGestures = MultiFingerTapGestureDetector(
        maxMovementPx = ViewConfiguration.get(context).scaledTouchSlop.toFloat(),
    )

    /** Pure pointer ownership / palm / gesture state machine. */
    private val pointerRouter = CanvasPointerRouter()

    /** True once the current touch sequence added a polyline point. */
    private var polylineAddedThisTouch = false

    // Airbrush state
    private var airbrushLastSprayTime = 0L
    private var airbrushActive = false
    private val airbrushAccumulator = AirbrushParticleAccumulator()

    init {
        setEGLContextClientVersion(3)
        // RGBA8888 instead of the default RGB565, so layer blending and the
        // soft mask edges keep their precision.
        setEGLConfigChooser(8, 8, 8, 8, 24, 8)
        preserveEGLContextOnPause = true
        setRenderer(scene)
        renderMode = RENDERMODE_CONTINUOUSLY
        isClickable = true
    }

    // --------------------------------------------------------------- input

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val tapGesture = feedTapGestureDetector(event)
        if (tapGesture != MultiFingerTapGestureDetector.Gesture.NONE) {
            // The second/third pointer already cancelled any pending tool work
            // when it landed. Reset all gesture ownership without committing.
            cancelPendingForGesture()
            pointerRouter.reset()
            gesturing = false
            gestureLocked = false
            brushCursor.hide()
            when (tapGesture) {
                MultiFingerTapGestureDetector.Gesture.UNDO -> state.undoFromGesture()
                MultiFingerTapGestureDetector.Gesture.REDO -> state.redoFromGesture()
                MultiFingerTapGestureDetector.Gesture.NONE -> Unit
            }
            return true
        }

        val route = pointerRouter.route(event.toCorePointerEvent(), state.stylusOnlyDrawing)
        gesturing = route.gesturing
        gestureLocked = route.gestureLocked
        val explicitCancellation = event.actionMasked == MotionEvent.ACTION_CANCEL ||
            (event.flags and MotionEvent.FLAG_CANCELED) != 0

        // An explicit palm/system cancellation discards the pen interaction.
        // An ordinary second finger uses the lighter gesture-interruption path.
        if (route.tool == CanvasToolAction.CANCEL && explicitCancellation) {
            cancelAllTouchInteractions()
        } else if (route.tool == CanvasToolAction.CANCEL ||
            route.gesture == CanvasGestureAction.CANCEL
        ) {
            cancelPendingForGesture()
        }

        when (route.tool) {
            CanvasToolAction.BEGIN -> {
                if (route.replaceExistingTool) cancelPendingForGesture()
                if (route.resetAnchor) {
                    downScreenX = route.toolX
                    downScreenY = route.toolY
                    lastScreenX = route.toolX
                    lastScreenY = route.toolY
                    downWorld = camera.screenToWorld(route.toolX, route.toolY)
                    state.updateFillViewport(
                        camera.screenToWorld(0f, 0f),
                        camera.screenToWorld(surfaceWidth.toFloat(), surfaceHeight.toFloat()),
                    )
                }
                if (route.temporaryEraser) {
                    beginTemporaryEraser(event, route.toolPointerId)
                } else {
                    beginTool(event, route.toolPointerId)
                }
                updateBrushCursor(event, route.temporaryEraser)
            }

            CanvasToolAction.UPDATE -> {
                if (route.temporaryEraser) {
                    updateTemporaryEraser(event, route.toolPointerId)
                } else {
                    updateTool(event, route.toolPointerId)
                }
                updateBrushCursor(event, route.temporaryEraser)
            }

            CanvasToolAction.COMMIT -> {
                if (route.temporaryEraser) {
                    endTemporaryEraser(cancel = false)
                } else {
                    endTool(event, route.toolPointerId)
                }
                brushCursor.hide()
            }

            CanvasToolAction.CANCEL -> {
                // cancelPendingForGesture() above performs the document/state
                // cleanup. A temporary eraser session still needs its drag state
                // closed so it cannot commit later.
                if (route.temporaryEraser) endTemporaryEraser(cancel = true)
                brushCursor.hide()
            }

            CanvasToolAction.NONE -> Unit
        }

        when (route.gesture) {
            CanvasGestureAction.BEGIN -> startGesture(event)
            CanvasGestureAction.UPDATE -> updateGesture(event)
            CanvasGestureAction.END, CanvasGestureAction.CANCEL, CanvasGestureAction.NONE -> Unit
        }
        return true
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        val index = event.actionIndex.coerceIn(0, event.pointerCount - 1)
        val eraserHover = event.isEraserTool(index)
        val showBrush = state.activeTool == Tool.ERASE ||
            state.activeTool == Tool.SMOOTH_BRUSH ||
            eraserHover

        if (!showBrush) {
            brushCursor.hide()
            return super.onHoverEvent(event)
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                val radius = when {
                    eraserHover || state.activeTool == Tool.ERASE -> state.eraserSize
                    state.activeTool == Tool.SMOOTH_BRUSH -> state.smoothBrushRadius
                    else -> 0f
                }
                if (radius > 0f) brushCursor.show(event.getX(index), event.getY(index), radius)
            }
            MotionEvent.ACTION_HOVER_EXIT -> brushCursor.hide()
        }
        return true
    }

    private fun feedTapGestureDetector(event: MotionEvent): MultiFingerTapGestureDetector.Gesture {
        // While a pen/stylus owns the interaction, finger contacts are palm
        // or navigation contacts and must not form undo/redo taps.
        if (pointerRouter.penLikePointerId != null &&
            event.actionMasked != MotionEvent.ACTION_CANCEL
        ) {
            return MultiFingerTapGestureDetector.Gesture.NONE
        }
        return when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val index = event.actionIndex
                if (event.getToolType(index) == MotionEvent.TOOL_TYPE_FINGER) {
                    tapGestures.onPointerDown(
                        event.getPointerId(index),
                        event.getX(index),
                        event.getY(index),
                        event.eventTime,
                    )
                }
                MultiFingerTapGestureDetector.Gesture.NONE
            }

            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    if (event.getToolType(i) == MotionEvent.TOOL_TYPE_FINGER) {
                        tapGestures.onPointerMove(
                            event.getPointerId(i),
                            event.getX(i),
                            event.getY(i),
                        )
                    }
                }
                MultiFingerTapGestureDetector.Gesture.NONE
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val index = event.actionIndex
                if (event.getToolType(index) == MotionEvent.TOOL_TYPE_FINGER) {
                    val id = event.getPointerId(index)
                    if ((event.flags and MotionEvent.FLAG_CANCELED) != 0) {
                        tapGestures.cancel(id)
                        MultiFingerTapGestureDetector.Gesture.NONE
                    } else {
                        tapGestures.onPointerUp(id, event.eventTime)
                    }
                } else {
                    MultiFingerTapGestureDetector.Gesture.NONE
                }
            }

            MotionEvent.ACTION_CANCEL -> {
                tapGestures.cancel()
                MultiFingerTapGestureDetector.Gesture.NONE
            }

            else -> MultiFingerTapGestureDetector.Gesture.NONE
        }
    }

    private fun MotionEvent.toCorePointerEvent(): CanvasPointerEvent {
        val action = when (actionMasked) {
            MotionEvent.ACTION_DOWN -> CanvasPointerAction.DOWN
            MotionEvent.ACTION_POINTER_DOWN -> CanvasPointerAction.POINTER_DOWN
            MotionEvent.ACTION_MOVE -> CanvasPointerAction.MOVE
            MotionEvent.ACTION_POINTER_UP -> CanvasPointerAction.POINTER_UP
            MotionEvent.ACTION_UP -> CanvasPointerAction.UP
            MotionEvent.ACTION_CANCEL -> CanvasPointerAction.CANCEL
            else -> CanvasPointerAction.MOVE
        }
        val pointers = ArrayList<com.abhiproooo.cosmos.core.CanvasPointer>(pointerCount)
        for (i in 0 until pointerCount) {
            pointers.add(
                com.abhiproooo.cosmos.core.CanvasPointer(
                    id = getPointerId(i),
                    x = getX(i),
                    y = getY(i),
                    tool = when (getToolType(i)) {
                        MotionEvent.TOOL_TYPE_FINGER -> CanvasPointerTool.FINGER
                        MotionEvent.TOOL_TYPE_STYLUS -> CanvasPointerTool.STYLUS
                        MotionEvent.TOOL_TYPE_ERASER -> CanvasPointerTool.ERASER
                        MotionEvent.TOOL_TYPE_MOUSE -> CanvasPointerTool.MOUSE
                        else -> CanvasPointerTool.UNKNOWN
                    },
                ),
            )
        }
        val actionPointerId = when (actionMasked) {
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_POINTER_DOWN,
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_POINTER_UP,
            -> getPointerId(actionIndex)
            else -> null
        }
        return CanvasPointerEvent(
            action = action,
            pointers = pointers,
            actionPointerId = actionPointerId,
            canceled = actionMasked == MotionEvent.ACTION_CANCEL ||
                (flags and MotionEvent.FLAG_CANCELED) != 0,
        )
    }

    private fun MotionEvent.isEraserTool(index: Int): Boolean =
        index in 0 until pointerCount && getToolType(index) == MotionEvent.TOOL_TYPE_ERASER

    private fun activeToolPointerIndex(event: MotionEvent, pointerId: Int? = null): Int {
        val id = pointerId
            ?: pointerRouter.toolPointerId
            ?: pointerRouter.penLikePointerId
        var index = if (id != null) event.findPointerIndex(id) else -1
        if (index < 0) index = 0
        return index.coerceIn(0, event.pointerCount - 1)
    }

    private fun updateBrushCursor(event: MotionEvent, temporaryEraser: Boolean = false) {
        val eraserActive = state.activeTool == Tool.ERASE ||
            temporaryEraser ||
            pointerRouter.eraserPointerId != null
        val smoothActive = state.activeTool == Tool.SMOOTH_BRUSH
        if ((!eraserActive && !smoothActive) || pointerRouter.toolPointerId == null) {
            brushCursor.hide()
            return
        }
        val index = activeToolPointerIndex(event)
        val radius = if (eraserActive) state.eraserSize else state.smoothBrushRadius
        brushCursor.show(event.getX(index), event.getY(index), radius)
    }

    private fun beginTemporaryEraser(event: MotionEvent, pointerId: Int?) {
        lastEraseWorld = null
        if (!state.beginEraseDrag()) return
        val index = activeToolPointerIndex(event, pointerId)
        val world = camera.screenToWorld(event.getX(index), event.getY(index))
        lastEraseWorld = world
        state.eraseAt(world, world, eraseRadius())
    }

    private fun updateTemporaryEraser(event: MotionEvent, pointerId: Int?) {
        val from = lastEraseWorld ?: return
        val index = activeToolPointerIndex(event, pointerId)
        val world = camera.screenToWorld(event.getX(index), event.getY(index))
        state.eraseAt(from, world, eraseRadius())
        lastEraseWorld = world
    }

    private fun endTemporaryEraser(cancel: Boolean) {
        if (cancel) state.cancelEraseDrag() else state.endEraseDrag()
        lastEraseWorld = null
    }

    /**
     * Drops any single-finger interaction that was pending when a second
     * finger lands. An unfinished erase/airbrush drag, marquee, transform, or
     * polyline point is cancelled cleanly instead of leaking into the pinch.
     */
    private fun cancelPendingForGesture() {
        if (state.activeTool == Tool.ERASE) {
            state.cancelEraseDrag()
            lastEraseWorld = null
        }
        if (state.activeTool == Tool.SMOOTH_BRUSH) {
            state.cancelSmoothBrush()
            lastSmoothWorld = null
        }
        if (state.curve.hasCurve) {
            state.curve.endDrag()
            curveDragging = false
        } else if (state.shapeTweak != null) {
            state.endShapeHandleDrag()
        }
        if (state.isTransformActive()) state.cancelTransform()
        if (state.isObjectMoveActive()) state.cancelObjectMove()
        state.cancelPointEdit()
        state.cancelTweakDrag()
        state.cancelInterpolation()
        if (polylineAddedThisTouch) {
            if (polylinePoints.isNotEmpty()) polylinePoints.removeAt(polylinePoints.lastIndex)
            polylineAddedThisTouch = false
            lastPolylineTap = 0L
        }
        cancelActiveStroke()
        state.marquee = null
        marqueeScreen.clear()
        brushCursor.hide()
        when {
            state.shapeTweak != null -> refreshShapeTweakPreview()
            state.curve.hasCurve -> refreshCurvePreview()
            polylinePoints.isNotEmpty() -> updatePolylinePreview()
            else -> activeStroke = null
        }
    }

    /** Full cleanup for ACTION_CANCEL or FLAG_CANCELED pen/eraser contacts. */
    private fun cancelAllTouchInteractions() {
        cancelActiveStroke()
        state.cancelEraseDrag()
        lastEraseWorld = null
        state.cancelSmoothBrush()
        lastSmoothWorld = null
        state.cancelCurve()
        resetCurveInput()
        state.cancelShapeTweak()
        state.cancelInterpolation()
        state.cancelPointEdit()
        state.cancelObjectMove()
        state.cancelTweakDrag()
        state.marquee = null
        marqueeScreen = ArrayList()
        state.clearFillPreview()
        lastFillPreview = null
        state.cancelTransform()
        state.endTweakDrag()
        polylineAddedThisTouch = false
        brushCursor.hide()
    }

    /**
     * Edit Mode tap in Points or Segments mode: grab a point, insert one on
     * the open path, pick a segment, or open a stroke under the finger.
     */
    private fun handleEditTap(world: Vec2) {
        // A curve stroke opens the Curve tool instead of the point editor, so
        // its anchors and handles stay editable after commit. Refresh now so
        // the hidden committed stroke is replaced by the preview in this frame.
        if (state.openCurveStrokeAt(world, 14f / camera.zoom)) {
            refreshCurvePreview()
            return
        }
        if (state.editSelectMode == EditSelectMode.SEGMENTS) {
            val segmentHit = state.findSegmentAt(world, 14f / camera.zoom)
            if (segmentHit != null) {
                state.beginSegmentEdit(segmentHit.first, segmentHit.second, world)
                return
            }
            val strokeHit = state.findStrokeAt(world, 12f / camera.zoom)
            if (strokeHit != null) {
                state.beginStrokeEdit(strokeHit)
                if (state.curve.hasCurve) refreshCurvePreview()
            } else {
                state.clearPointEditSelection()
                state.deselectAll()
            }
            return
        }
        val pointHit = state.findPointAt(world, 16f / camera.zoom)
        if (pointHit != null) {
            state.beginPointEdit(pointHit.first, pointHit.second, world)
            return
        }
        if (state.editAddPointMode && state.addPointOnSegment(world, 22f / camera.zoom)) {
            return
        }
        val strokeHit = state.findStrokeAt(world, 12f / camera.zoom)
        if (strokeHit != null) {
            state.beginStrokeEdit(strokeHit)
            if (state.curve.hasCurve) refreshCurvePreview()
        } else {
            state.clearPointEditSelection()
            state.deselectAll()
        }
    }

    /** World position of the transform box's rotation grip (26 dp above the box). */
    private fun rotateHandleWorld(box: EditorState.Bounds): Vec2 =
        Vec2(box.center.x, box.minY - 26f * resources.displayMetrics.density / camera.zoom)

    /** Updates the Fill preview, throttled to a few pixels of finger travel. */
    private fun previewFill(world: Vec2, path: List<Vec2>? = null) {
        val last = lastFillPreview
        if (last != null) {
            val reach = 4f / camera.zoom
            val dx = world.x - last.x
            val dy = world.y - last.y
            if (dx * dx + dy * dy < reach * reach) return
        }
        lastFillPreview = world
        if (path != null && path.size > 1) {
            state.previewFillPath(path)
        } else {
            state.previewFillAt(world)
        }
    }

    private fun beginTool(event: MotionEvent, pointerId: Int? = null) {
        if (state.activeTool != Tool.SHAPE_POLYLINE && polylinePoints.isNotEmpty()) {
            commitPolyline(closed = false)
        }
        // A tweak owns the preview; otherwise drop any left over from a
        // confirmed or cancelled shape before the tool builds a new one.
        if (state.shapeTweak == null && !state.curve.hasCurve) activeStroke = null

        val pointerIndex = activeToolPointerIndex(event, pointerId)
        val screenX = event.getX(pointerIndex)
        val screenY = event.getY(pointerIndex)
        val world = camera.screenToWorld(screenX, screenY)
        val layer = state.activeLayer()
        if (layer?.isReference == true &&
            state.activeTool != Tool.CURSOR &&
            !state.activeTool.isSelect &&
            state.activeTool != Tool.EYEDROPPER
        ) {
            state.notice = "Reference layer — draw on a drawing layer"
            return
        }
        when (state.activeTool) {
            Tool.BRUSH -> beginFreehand(event, pointerId)
            Tool.SHAPE_CURVE -> beginCurveInput(event, world, screenX, screenY)
            Tool.ERASE -> {
                lastEraseWorld = null
                if (state.beginEraseDrag()) {
                    lastEraseWorld = world
                    state.eraseAt(world, world, eraseRadius())
                }
            }
            Tool.SMOOTH_BRUSH -> {
                lastSmoothWorld = null
                if (state.beginSmoothDrag()) {
                    lastSmoothWorld = world
                    state.dragSmooth(world, world, smoothRadiusWorld())
                }
            }
            Tool.FILL -> {
                // Blender click-drag fill: the gesture path supplies one seed
                // per region crossed; a tap supplies a single seed.
                fillLoopPoints.clear()
                fillLoopPoints.add(world)
                state.fillLoop = listOf(world)
                state.clearFillPreview()
                lastFillPreview = null
                previewFill(world)
            }
            Tool.AIRBRUSH -> beginAirbrush(event)
            Tool.EYEDROPPER -> state.pickMaterialAt(world, 14f / camera.zoom)
            Tool.CURSOR -> state.cursorWorld = world
            Tool.SELECT_TWEAK -> {
                if (state.editMode) {
                    when (state.editSelectMode) {
                        EditSelectMode.STROKES -> {
                            val box = state.selectionBounds()
                            val rotate = box?.let { rotateHandleWorld(it) }
                            val handle = if (rotate != null) {
                                state.transformHandleAt(world, 18f / camera.zoom, rotate)
                            } else {
                                null
                            }
                            if (handle != null) {
                                state.beginTransform(handle, world)
                            } else if (state.tapStrokeForMove(world, 12f / camera.zoom)) {
                                state.beginTweakDrag(world)
                            }
                        }
                        else -> handleEditTap(world)
                    }
                } else {
                    // Object-level move: touching anywhere inside the active
                    // object's selection box drags the whole object. Otherwise
                    // a tap near any object's strokes selects and drags it;
                    // with no object under the finger, fall back to strokes.
                    val inBox = state.activeObjectBoxContains(world)
                    val objId = if (inBox) state.activeObjectId else state.findObjectAt(world, 14f / camera.zoom)
                    if (objId != null) {
                        state.selectObjectOnly(objId)
                        state.beginObjectMove(world)
                    } else {
                        state.selectTweakAt(world, 14f / camera.zoom)
                        state.beginTweakDrag(world)
                    }
                }
            }
            Tool.SELECT_BOX, Tool.SELECT_CIRCLE, Tool.SELECT_LASSO -> {
                marqueeScreen = arrayListOf(Vec2(screenX, screenY))
                updateMarquee(Vec2(screenX, screenY))
            }
            Tool.TRIM, Tool.CARVER -> {
                marqueeScreen = arrayListOf(Vec2(screenX, screenY))
                updateMarquee(Vec2(screenX, screenY))
            }
            Tool.INTERPOLATE -> state.beginInterpolation()
            Tool.SHAPE_POLYLINE -> beginPolyline(world)
            Tool.SHAPE_BOX, Tool.SHAPE_CIRCLE, Tool.SHAPE_LINE -> {
                if (state.shapeTweak != null &&
                    state.beginShapeHandleDrag(world, 18f / camera.zoom)
                ) {
                    // Adjusting the shape that was just drawn.
                } else {
                    // A new shape confirms the previous tweak.
                    state.confirmShapeTweak()
                    captureAppearance()
                    activeStrokeId = state.newStrokeId()
                    activePoints.clear()
                    lastScreenX = screenX
                    lastScreenY = screenY
                    activeStroke = previewShape(downWorld, downWorld)
                }
            }
        }
    }

    private fun updateTool(event: MotionEvent, pointerId: Int? = null) {
        val pointerIndex = activeToolPointerIndex(event, pointerId)
        val screenX = event.getX(pointerIndex)
        val screenY = event.getY(pointerIndex)
        val world = camera.screenToWorld(screenX, screenY)
        lastScreenX = screenX
        lastScreenY = screenY
        when (state.activeTool) {
            Tool.BRUSH -> appendFreehand(event, pointerId)
            Tool.SHAPE_CURVE -> updateCurveInput(event, world, screenX, screenY)
            Tool.ERASE -> {
                val from = lastEraseWorld
                if (from != null) {
                    state.eraseAt(from, world, eraseRadius())
                    lastEraseWorld = world
                }
            }
            Tool.SMOOTH_BRUSH -> {
                val from = lastSmoothWorld
                if (from != null) {
                    state.dragSmooth(from, world, smoothRadiusWorld())
                    lastSmoothWorld = world
                }
            }
            Tool.FILL -> {
                // Record the drag path; add points only when the finger moved
                // far enough to avoid jitter. Publish a snapshot: assigning the
                // mutated ArrayList would compare equal and freeze the preview.
                val last = fillLoopPoints.lastOrNull()
                if (last == null) {
                    fillLoopPoints.add(world)
                } else {
                    val dx = world.x - last.x
                    val dy = world.y - last.y
                    if (dx * dx + dy * dy > 4f) {
                        fillLoopPoints.add(world)
                    }
                }
                state.fillLoop = fillLoopPoints.toList()
                previewFill(world, fillLoopPoints)
            }
            Tool.AIRBRUSH -> updateAirbrush(event, world)
            Tool.CURSOR -> state.cursorWorld = world
            Tool.SELECT_TWEAK -> {
                if (!state.editMode) {
                    if (state.isObjectMoveActive()) state.dragObjectMove(world) else state.dragTweak(world)
                } else if (state.editSelectMode == EditSelectMode.STROKES) {
                    if (state.isTransformActive()) state.dragTransform(world) else state.dragTweak(world)
                } else if (state.isPointDragActive()) {
                    state.dragSelectedPoints(world)
                }
            }
            Tool.SHAPE_BOX, Tool.SHAPE_CIRCLE, Tool.SHAPE_LINE -> {
                if (state.shapeTweakHandle != null) {
                    state.dragShapeHandle(world)
                    refreshShapeTweakPreview()
                } else {
                    activeStroke = previewShape(downWorld, world)
                }
            }
            Tool.SELECT_BOX, Tool.SELECT_CIRCLE -> updateMarquee(Vec2(screenX, screenY))
            Tool.SELECT_LASSO, Tool.TRIM, Tool.CARVER -> {
                marqueeScreen.add(Vec2(screenX, screenY))
                updateMarquee(Vec2(screenX, screenY))
            }
            Tool.INTERPOLATE -> {
                val span = (surfaceWidth * 0.75f).coerceAtLeast(1f)
                state.setInterpolationFactor((screenX - downScreenX) / span)
            }
            else -> Unit
        }
    }

    private fun endTool(event: MotionEvent, pointerId: Int? = null) {
        val pointerIndex = activeToolPointerIndex(event, pointerId)
        val screenX = event.getX(pointerIndex)
        val screenY = event.getY(pointerIndex)
        lastScreenX = screenX
        lastScreenY = screenY
        val world = camera.screenToWorld(screenX, screenY)
        when (state.activeTool) {
            Tool.BRUSH -> commitFreehand()
            Tool.SHAPE_CURVE -> endCurveInput(world)
            Tool.ERASE -> {
                state.endEraseDrag()
                lastEraseWorld = null
            }
            Tool.SMOOTH_BRUSH -> {
                state.endSmoothBrush()
                lastSmoothWorld = null
            }
            Tool.SHAPE_BOX, Tool.SHAPE_CIRCLE, Tool.SHAPE_LINE -> {
                if (state.shapeTweakHandle != null) {
                    state.endShapeHandleDrag()
                } else {
                    val dx = world.x - downWorld.x
                    val dy = world.y - downWorld.y
                    if (sqrt(dx * dx + dy * dy) < 2f) {
                        activeStroke = null
                    } else {
                        state.beginShapeTweak(state.activeTool, downWorld, world)
                        refreshShapeTweakPreview()
                    }
                }
            }
            Tool.SELECT_BOX, Tool.SELECT_CIRCLE, Tool.SELECT_LASSO -> commitMarquee()
            Tool.TRIM -> commitCutLasso(trim = true)
            Tool.CARVER -> commitCutLasso(trim = false)
            Tool.INTERPOLATE -> state.commitInterpolation()
            Tool.FILL -> {
                // A tap or drag fills every enclosed region crossed by the
                // path (adjacent regions merge without internal borders). In
                // Fill Guide mode the same gesture adds an auxiliary guide.
                if (fillLoopPoints.isEmpty()) {
                    state.fillAt(world)
                } else {
                    val dx = world.x - fillLoopPoints.last().x
                    val dy = world.y - fillLoopPoints.last().y
                    if (dx * dx + dy * dy > 0.25f) fillLoopPoints.add(world)
                    state.fillAtPath(fillLoopPoints.toList())
                }
                state.fillLoop = emptyList()
                fillLoopPoints.clear()
                state.clearFillPreview()
                lastFillPreview = null
            }
            Tool.AIRBRUSH -> endAirbrush()
            Tool.SELECT_TWEAK -> {
                if (state.editMode) {
                    if (state.editSelectMode == EditSelectMode.STROKES) {
                        if (state.isTransformActive()) state.endTransform() else state.endTweakDrag()
                    } else {
                        state.endPointEdit()
                    }
                } else {
                    if (state.isObjectMoveActive()) state.endObjectMove() else state.endTweakDrag()
                }
            }
            else -> Unit
        }
    }

    // ------------------------------------------------------------ curve tool

    private var curveDownTime = 0L
    private var curveDownWorld = Vec2.ZERO
    private var curvePendingInsert = false
    private var curveDragging = false
    private var curveMoved = false
    private var curveHandleHeld: Int? = null
    private var lastCurveTapPoint: Int? = null
    private var lastCurveTapTime = 0L
    private var lastCurveTapMoved = true

    // Separate pick radii: points are generous, handles need precision, and the
    // curve line itself is a tight target so taps nearby stay taps on empty.
    private fun curvePointRadius(): Float = 16f / camera.zoom
    private fun curveHandleRadius(): Float = 12f / camera.zoom
    private fun curveLineRadius(): Float = 8f / camera.zoom

    /** Finger-friendly radius for Add-mode tap-to-insert on the curve. */
    private fun curveInsertRadius(): Float =
        10f * resources.displayMetrics.density / camera.zoom
    private fun curveTapSlop(): Float = 6f / camera.zoom

    private fun resetCurveInput() {
        curvePendingInsert = false
        curveDragging = false
        curveMoved = false
        curveHandleHeld = null
        lastCurveTapPoint = null
        lastCurveTapMoved = true
    }

    /** Press: pick a point or handle, add a point, or arm an insert. */
    private fun beginCurveInput(event: MotionEvent, world: Vec2, screenX: Float, screenY: Float) {
        curveDownTime = System.currentTimeMillis()
        curveDownWorld = world
        curvePendingInsert = false
        curveDragging = false
        curveMoved = false
        curveHandleHeld = null

        if (state.curve.boxMode) {
            lastCurveTapPoint = null
            marqueeScreen = arrayListOf(Vec2(screenX, screenY))
            updateMarquee(Vec2(screenX, screenY))
            return
        }

        val pointRadius = curvePointRadius()
        val handleRadius = curveHandleRadius()
        val point = state.curve.hitPoint(world, pointRadius)
        val handle = state.curve.hitHandle(world, handleRadius)

        // Double-tapping an already selected, unmoved point deletes it.
        if (point != null && point == lastCurveTapPoint &&
            point in state.curve.selected &&
            !lastCurveTapMoved &&
            curveDownTime - lastCurveTapTime < 320L
        ) {
            state.curve.deletePoint(point)
            lastCurveTapPoint = null
            refreshCurvePreview()
            return
        }
        lastCurveTapPoint = point
        lastCurveTapTime = curveDownTime
        lastCurveTapMoved = true

        if (handle != null) curveHandleHeld = handle
        if (state.curve.beginDrag(world, pointRadius, handleRadius)) {
            curveDragging = true
            if (point != null || handle != null) {
                performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
            }
        } else if (state.curve.addMode) {
            if (!state.curve.hasCurve) activeStrokeId = state.newStrokeId()
            // Add mode is curve-aware: a tap on the curve inserts an anchor
            // exactly on it with a shape-preserving split, while a tap away
            // from it appends an anchor at the touch (and the same press can
            // drag that new anchor). Points and handles were checked above, so
            // grabbing one of them still edits it instead of inserting.
            if (state.curve.hasCurve && state.curve.insertAt(world, curveInsertRadius())) {
                refreshCurvePreview()
                return
            }
            state.curve.addPoint(world)
            state.curve.beginDrag(world, pointRadius, handleRadius)
            curveDragging = true
        } else if (state.curve.distanceToCurve(world) <= curveLineRadius()) {
            // Pressed on the curve: long press inserts a point on it.
            curvePendingInsert = true
        } else {
            // Tap on empty canvas only deselects.
            state.curve.clearSelection()
        }
        refreshCurvePreview()
    }

    /** Move: drag the pick, pull a point off the curve, or grow the marquee. */
    private fun updateCurveInput(
        event: MotionEvent,
        world: Vec2,
        screenX: Float,
        screenY: Float,
    ) {
        if (state.curve.boxMode) {
            marqueeScreen.add(Vec2(screenX, screenY))
            updateMarquee(Vec2(screenX, screenY))
            return
        }
        if (curveDragging) {
            if ((world - curveDownWorld).length() > curveTapSlop()) curveMoved = true
            state.curve.dragTo(world)
            refreshCurvePreview()
        }
    }

    /** Release: finish the drag, insert or add, delete, or select in the box. */
    private fun endCurveInput(world: Vec2) {
        val held = System.currentTimeMillis() - curveDownTime
        val wasDragging = curveDragging
        val pending = curvePendingInsert
        val handleHeld = curveHandleHeld
        val moved = (world - curveDownWorld).length()
        curveDragging = false
        curvePendingInsert = false
        curveHandleHeld = null

        lastCurveTapMoved = curveMoved || moved > curveTapSlop()

        if (state.curve.boxMode) {
            if (moved < 2f / camera.zoom) {
                val hit = state.curve.hitPoint(world, curvePointRadius())
                if (hit != null) state.curve.selectOnly(hit) else state.curve.clearSelection()
            } else {
                state.curve.selectInBox(downWorld, world)
            }
            state.marquee = null
            marqueeScreen = ArrayList()
            return
        }

        if (wasDragging) {
            state.curve.endDrag()
            // A held handle cycles its type instead of moving.
            if (handleHeld != null && held >= 500L && !curveMoved && moved < 8f / camera.zoom) {
                state.curve.cycleHandleType()
            }
        } else if (pending && held >= 500L && moved < 8f / camera.zoom) {
            state.curve.insertAt(curveDownWorld, curvePointRadius())
        }
        refreshCurvePreview()
    }

    // ------------------------------------------------------------- freehand

    private fun captureAppearance() {
        activeSettings = state.strokeSettings()
        // Ensure the active material is on the active object's slots so new
        // strokes always resolve to the active material (A2).
        activeMaterialSlot = state.prepareActiveMaterialForNewStroke()
    }

    private fun beginFreehand(event: MotionEvent, pointerId: Int? = null) {
        captureAppearance()
        activeStrokeId = state.newStrokeId()
        activePoints.clear()
        lastSampleWorld = null
        stabilizeTarget = null
        stabilizePosition = null
        stabilizeLastPoint = null
        appendFreehand(event, pointerId)
    }

    private fun appendFreehand(event: MotionEvent, pointerId: Int? = null) {
        val pointerIndex = activeToolPointerIndex(event, pointerId)
        for (h in 0 until event.historySize) {
            addFreehandSample(
                event.getHistoricalX(pointerIndex, h),
                event.getHistoricalY(pointerIndex, h),
                event.getHistoricalPressure(pointerIndex, h),
            )
        }
        addFreehandSample(
            event.getX(pointerIndex),
            event.getY(pointerIndex),
            event.getPressure(pointerIndex),
        )
    }

    private fun addFreehandSample(screenX: Float, screenY: Float, pressure: Float) {
        val world = camera.screenToWorld(screenX, screenY)
        val pointPos = if (state.stabilizeStroke) {
            applyStabilize(world.x, world.y)
        } else {
            Vec2(world.x, world.y)
        }
        // Brush Spacing: skip samples closer than spacing% of brush size to the
        // last added sample, keeping strokes lighter. The first sample of a
        // stroke is always added; spacing=0 records every sample.
        val spacingThreshold = state.brushSpacing / 100f * state.brushSize
        if (spacingThreshold > 0f && lastSampleWorld != null) {
            val dx = pointPos.x - lastSampleWorld!!.x
            val dy = pointPos.y - lastSampleWorld!!.y
            if (dx * dx + dy * dy < spacingThreshold * spacingThreshold) return
        }
        lastSampleWorld = pointPos
        activePoints.add(
            StrokePoint(
                position = Vec3(pointPos.x, pointPos.y, 0f),
                pressure = if (state.pressureEnabled) pressure.coerceIn(0f, 1f) else 1f,
            )
        )
        activeStroke = Stroke(
            id = activeStrokeId,
            points = activePoints.toList(),
            settings = activeSettings ?: state.strokeSettings(),
            materialSlot = activeMaterialSlot,
            closed = state.cyclic && activePoints.size >= 3,
            mode = state.strokeMode,
        )
    }

    /** Blender-style stroke stabilization: delay and correct point locations to reduce jitter. */
    private fun applyStabilize(rawX: Float, rawY: Float): Vec2 {
        val target = Vec2(rawX, rawY)
        stabilizeTarget = target

        // First point: no stabilization needed.
        if (stabilizePosition == null) {
            stabilizePosition = target
            stabilizeLastPoint = target
            return target
        }

        val pos = stabilizePosition!!
        val dx = target.x - pos.x
        val dy = target.y - pos.y
        val dist = sqrt(dx * dx + dy * dy)

        // If within the radius deadzone, don't move the stabilized position.
        if (dist <= state.stabilizeRadius) {
            return pos
        }

        // Move stabilized position toward target by factor.
        val factor = state.stabilizeFactor.coerceIn(0f, 1f)
        val newX = pos.x + dx * factor
        val newY = pos.y + dy * factor
        val stabilized = Vec2(newX, newY)
        stabilizePosition = stabilized

        // Only advance if the stabilized point has moved enough from the last added point.
        val last = stabilizeLastPoint!!
        val ldx = stabilized.x - last.x
        val ldy = stabilized.y - last.y
        val ldist = sqrt(ldx * ldx + ldy * ldy)
        if (ldist < state.stabilizeRadius * 0.5f) {
            return last
        }

        stabilizeLastPoint = stabilized
        return stabilized
    }

    private fun commitFreehand() {
        val stroke = activeStroke ?: return
        if (stroke.points.isEmpty()) {
            activeStroke = null
            activePoints.clear()
            return
        }
        val tolerance = max(stroke.settings.width * 0.35f, 2.5f / camera.zoom)
        // The live preview may already show the Cyclic closing edge; close the
        // authored geometry through the same path as Edit Mode Close so ends
        // within tolerance merge instead of staying duplicated.
        val base = if (stroke.closed) stroke.copy(closed = false) else stroke
        val toCommit = if (state.cyclic) {
            StrokeClose.close(base, tolerance) ?: base
        } else {
            base
        }
        // Without Cyclic there is no implicit closing: an open stroke can still
        // be filled with the Fill tool's gap closure, and Close in Edit Mode is
        // explicit. Simplify while the live preview is still assigned, then add
        // the committed stroke before clearing the preview, so the released
        // stroke never blinks out while its smooth geometry is rebuilt.
        val simplified = StrokeSimplifier.simplify(toCommit, tolerance)
        // Keep editable control points about 24 screen pixels apart at the
        // current zoom. The resampler follows the simplified smooth curve and
        // preserves its smooth rendering flag, corners and end anchors.
        val spacing = StrokeResampler.worldSpacingForScreenPixels(
            StrokeResampler.FREEHAND_SCREEN_SPACING_PX,
            camera.zoom,
        )
        val committed = StrokeResampler.resample(simplified, spacing)
        state.addStroke(committed)
        activeStroke = null
        activePoints.clear()
    }

    // ------------------------------------------------------------ airbrush

    /** Starts airbrush spraying on finger down. */
    private fun beginAirbrush(event: MotionEvent) {
        airbrushAccumulator.reset()
        airbrushLastSprayTime = System.currentTimeMillis()
        if (!state.beginAirbrushStroke()) {
            airbrushActive = false
            return
        }
        airbrushActive = true
        sprayAirbrush(event, airbrushLastSprayTime)
    }

    /** Sprays airbrush particles while dragging. */
    private fun updateAirbrush(event: MotionEvent, world: Vec2) {
        if (!airbrushActive) return
        val now = System.currentTimeMillis()
        sprayAirbrush(event, now)
        airbrushLastSprayTime = now
    }

    /** Stops airbrush spraying on finger up and commits one undo step. */
    private fun endAirbrush() {
        if (airbrushActive) state.endAirbrushStroke()
        airbrushActive = false
        airbrushLastSprayTime = 0L
        airbrushAccumulator.reset()
    }

    /** Sprays airbrush particles around the cursor based on flow rate. Each particle is its own fill dot stroke. */
    private fun sprayAirbrush(event: MotionEvent, now: Long) {
        val flow = state.airbrushFlow.coerceIn(0f, 100f)
        if (flow <= 0f) return

        val dt = (now - airbrushLastSprayTime).coerceAtLeast(0L)
        val particleCount = airbrushAccumulator.emit(flow, dt / 1000f)
        if (particleCount <= 0) return

        val pointerIndex = activeToolPointerIndex(event)
        val world = camera.screenToWorld(event.getX(pointerIndex), event.getY(pointerIndex))
        val radius = state.airbrushRadius
        val material = state.activeMaterial() ?: return
        val slot = state.airbrushMaterialSlot()
        val strokeSettings = state.strokeSettings()

        val random = Random
        val strokes = ArrayList<Stroke>(particleCount)
        for (i in 0 until particleCount) {
            val angle = random.nextFloat() * 2f * kotlin.math.PI.toFloat()
            val dist = kotlin.math.sqrt(random.nextFloat()) * radius
            val px = world.x + kotlin.math.cos(angle).toFloat() * dist
            val py = world.y + kotlin.math.sin(angle).toFloat() * dist
            val pressure = if (state.pressureEnabled) {
                event.getPressure(pointerIndex).coerceIn(0f, 1f)
            } else {
                1f
            }
            strokes.add(
                Stroke(
                    id = state.newStrokeId(),
                    points = listOf(StrokePoint(Vec3(px, py, 0f), pressure)),
                    settings = strokeSettings.copy(
                        width = max(strokeSettings.width * pressure * 0.5f, 1f),
                        colorArgb = material.fillColorArgb,
                        opacity = material.fillAlpha,
                    ),
                    materialSlot = slot,
                    closed = false,
                    fillOnly = true,
                )
            )
        }

        // All particles stay in the drag's single undo step at release.
        state.appendAirbrushStrokes(strokes)
    }

    // --------------------------------------------------------------- shapes

    private fun previewShape(start: Vec2, rawEnd: Vec2): Stroke {
        val square = state.shapeSnap != ShapeSnap.OFF
        val end = when (state.activeTool) {
            Tool.SHAPE_BOX, Tool.SHAPE_CIRCLE -> {
                if (!square) {
                    rawEnd
                } else {
                    val side = max(abs(rawEnd.x - start.x), abs(rawEnd.y - start.y))
                    Vec2(
                        start.x + (if (rawEnd.x < start.x) -side else side),
                        start.y + (if (rawEnd.y < start.y) -side else side),
                    )
                }
            }
            else -> state.snapShapePoint(start, rawEnd)
        }
        val minX = min(start.x, end.x)
        val maxX = max(start.x, end.x)
        val minY = min(start.y, end.y)
        val maxY = max(start.y, end.y)
        val settings = activeSettings ?: state.strokeSettings()

        fun point(x: Float, y: Float) = StrokePoint(Vec3(x, y, 0f), 1f)

        val (points, closed) = when (state.activeTool) {
            Tool.SHAPE_BOX -> {
                val ring = listOf(
                    point(minX, minY),
                    point(maxX, minY),
                    point(maxX, maxY),
                    point(minX, maxY),
                )
                ring + ring.first() to true
            }
            Tool.SHAPE_CIRCLE -> {
                val cx = (start.x + end.x) * 0.5f
                val cy = (start.y + end.y) * 0.5f
                val rx = abs(end.x - start.x) * 0.5f
                val ry = abs(end.y - start.y) * 0.5f
                val ring = (0 until 40).map { i ->
                    val a = (i.toFloat() / 40f) * (Math.PI * 2).toFloat()
                    point(cx + cos(a) * rx, cy + sin(a) * ry)
                }
                ring + ring.first() to true
            }
            else -> listOf(point(start.x, start.y), point(end.x, end.y)) to false
        }

        return Stroke(
            id = activeStrokeId,
            points = points,
            settings = settings,
            materialSlot = activeMaterialSlot,
            closed = closed,
            mode = state.strokeMode,
        )
    }

    // ------------------------------------------------------------- polyline

    private fun beginPolyline(world: Vec2) {
        val now = System.currentTimeMillis()
        if (polylinePoints.isEmpty()) {
            captureAppearance()
            activeStrokeId = state.newStrokeId()
            polylinePoints.add(StrokePoint(Vec3(world.x, world.y, 0f), 1f))
            polylineAddedThisTouch = true
            lastPolylineTap = now
            updatePolylinePreview()
            return
        }

        val first = polylinePoints.first().position
        val dx = first.x - world.x
        val dy = first.y - world.y
        val nearFirst = sqrt(dx * dx + dy * dy) < 18f / camera.zoom
        val doubleTap = now - lastPolylineTap < 320L

        if (polylinePoints.size >= 3 && (nearFirst || doubleTap)) {
            commitPolyline(closed = nearFirst)
        } else {
            val last = polylinePoints.last().position
            val snapped = state.snapShapePoint(Vec2(last.x, last.y), world)
            polylinePoints.add(StrokePoint(Vec3(snapped.x, snapped.y, 0f), 1f))
            polylineAddedThisTouch = true
            lastPolylineTap = now
            updatePolylinePreview()
        }
    }

    private fun updatePolylinePreview() {
        if (polylinePoints.isEmpty()) return
        val pts = polylinePoints.toList()
        activeStroke = Stroke(
            id = activeStrokeId,
            points = pts,
            settings = activeSettings ?: state.strokeSettings(),
            materialSlot = activeMaterialSlot,
            closed = false,
            mode = state.strokeMode,
        )
    }

    private fun commitPolyline(closed: Boolean) {
        polylineAddedThisTouch = false
        if (polylinePoints.size < 2) {
            polylinePoints.clear()
            activeStroke = null
            return
        }
        val points = if (closed) polylinePoints + polylinePoints.first() else polylinePoints.toList()
        val stroke = Stroke(
            id = activeStrokeId,
            points = points,
            settings = activeSettings ?: state.strokeSettings(),
            materialSlot = activeMaterialSlot,
            closed = closed,
            mode = state.strokeMode,
        )
        polylinePoints = ArrayList()
        activeStroke = null
        state.addStroke(stroke)
    }

    // ------------------------------------------------------------ selection

    private fun updateMarquee(current: Vec2) {
        val start = Vec2(downScreenX, downScreenY)
        val polygon = when (state.activeTool) {
            Tool.SELECT_BOX -> listOf(
                start,
                Vec2(current.x, start.y),
                current,
                Vec2(start.x, current.y),
            )
            Tool.SHAPE_CURVE -> listOf(
                start,
                Vec2(current.x, start.y),
                current,
                Vec2(start.x, current.y),
            )
            Tool.SELECT_CIRCLE -> {
                val cx = start.x
                val cy = start.y
                val radius = sqrt(
                    (current.x - cx) * (current.x - cx) + (current.y - cy) * (current.y - cy)
                )
                (0 until 48).map { i ->
                    val a = (i.toFloat() / 48f) * (Math.PI * 2).toFloat()
                    Vec2(cx + cos(a) * radius, cy + sin(a) * radius)
                }
            }
            else -> marqueeScreen.toList()
        }
        state.marquee = polygon
        state.marqueeClosed = state.activeTool != Tool.SELECT_LASSO
    }

    private fun commitMarquee() {
        val tool = state.activeTool
        val worldPolygon = state.marquee?.map { camera.screenToWorld(it.x, it.y) } ?: emptyList()
        when (tool) {
            Tool.SELECT_BOX -> state.selectInBox(downWorld, camera.screenToWorld(lastScreenX, lastScreenY))
            Tool.SELECT_LASSO -> state.selectInPolygon(worldPolygon)
            else -> Unit
        }
        if (tool == Tool.SELECT_CIRCLE) {
            val dx = lastScreenX - downScreenX
            val dy = lastScreenY - downScreenY
            val radius = sqrt(dx * dx + dy * dy) / camera.zoom
            if (radius > 1f) state.selectInCircle(downWorld, radius)
        }
        state.marquee = null
        marqueeScreen = ArrayList()
    }

    /** Trim and Carver both finish by applying their closed lasso. */
    private fun commitCutLasso(trim: Boolean) {
        val worldPolygon = marqueeScreen.map { camera.screenToWorld(it.x, it.y) }
        if (worldPolygon.size >= 3) {
            if (trim) state.trimAt(worldPolygon) else state.carveAt(worldPolygon)
        }
        state.marquee = null
        marqueeScreen = ArrayList()
    }

    // ------------------------------------------------------------ navigation

    /** Publishes the viewport centre so primitives spawn where the user looks. */
    private fun syncViewCenter() {
        state.viewCenterWorld = camera.screenToWorld(surfaceWidth * 0.5f, surfaceHeight * 0.5f)
        state.updateCurveWeldTolerance(16f * resources.displayMetrics.density / camera.zoom)
    }

    private fun startGesture(event: MotionEvent) {
        gesturing = true
        // ACTION_POINTER_UP still carries the lifted pointer in the event.
        // Exclude it so the remaining finger does not cause a sudden jump.
        val skip = if (event.actionMasked == MotionEvent.ACTION_POINTER_UP) {
            event.actionIndex
        } else {
            -1
        }
        lastCentroidX = centroidX(event, skip)
        lastCentroidY = centroidY(event, skip)
        lastSpan = span(event, skip)
        gestureTravelPx = 0f
        gestureSlopReached = false
    }

    private fun updateGesture(event: MotionEvent) {
        val cx = centroidX(event)
        val cy = centroidY(event)
        val s = span(event)
        val dx = cx - lastCentroidX
        val dy = cy - lastCentroidY
        val oldSpan = lastSpan
        val spanDelta = abs(s - oldSpan)

        lastCentroidX = cx
        lastCentroidY = cy
        lastSpan = s

        // Treat the first few pixels as tap slop so a two/three-finger tap does
        // not pan or zoom the canvas before it is recognized as a tap.
        if (!gestureSlopReached) {
            gestureTravelPx += sqrt(dx * dx + dy * dy)
            if (gestureTravelPx < gestureTouchSlopPx && spanDelta < gestureTouchSlopPx) {
                return
            }
            gestureSlopReached = true
            return
        }

        if (oldSpan > 1f && s > 1f) {
            camera.zoomBy(s / oldSpan, cx, cy)
        }
        camera.panBy(dx, dy)
        syncViewCenter()
    }

    private fun centroidX(event: MotionEvent, skip: Int = -1): Float {
        var sum = 0f
        var count = 0
        for (i in 0 until event.pointerCount) {
            if (i == skip) continue
            sum += event.getX(i)
            count++
        }
        return if (count > 0) sum / count else 0f
    }

    private fun centroidY(event: MotionEvent, skip: Int = -1): Float {
        var sum = 0f
        var count = 0
        for (i in 0 until event.pointerCount) {
            if (i == skip) continue
            sum += event.getY(i)
            count++
        }
        return if (count > 0) sum / count else 0f
    }

    private fun span(event: MotionEvent, skip: Int = -1): Float {
        val count = event.pointerCount - (if (skip in 0 until event.pointerCount) 1 else 0)
        if (count < 2) return 0f
        val cx = centroidX(event, skip)
        val cy = centroidY(event, skip)
        var sum = 0f
        for (i in 0 until event.pointerCount) {
            if (i == skip) continue
            val dx = event.getX(i) - cx
            val dy = event.getY(i) - cy
            sum += sqrt(dx * dx + dy * dy)
        }
        return sum / count
    }

    /** Eraser setting is screen pixels; geometry works in world units. */
    private fun eraseRadius(): Float = state.eraserSize / camera.zoom

    /** Smooth Brush setting is screen pixels; geometry works in world units. */
    private fun smoothRadiusWorld(): Float = state.smoothBrushRadius / camera.zoom

    private fun cancelActiveStroke() {
        activeStroke = null
        activePoints.clear()
        lastSampleWorld = null
        stabilizeTarget = null
        stabilizePosition = null
        stabilizeLastPoint = null
        fillLoopPoints.clear()
        state.fillLoop = emptyList()
        state.clearFillPreview()
        lastFillPreview = null
        state.marquee = null
        marqueeScreen.clear()
        lastEraseWorld = null
        lastSmoothWorld = null
        // Cancellation (ACTION_CANCEL or a second finger) drops the live
        // airbrush spray instead of leaving a partial drag behind.
        if (airbrushActive) {
            state.cancelAirbrushStroke()
            airbrushActive = false
        }
        airbrushLastSprayTime = 0L
        airbrushAccumulator.reset()
    }

    /** Rebuilds the live Curve-tool preview from the editor state. */
    fun refreshCurvePreview() {
        lastCurvePreviewRevision = state.curve.revision
        if (!state.curve.hasCurve) {
            activeStroke = null
            return
        }
        val stroke = CurveStroke.of(state.curve.samples(), state.strokeSettings())
        activeStroke = Stroke(
            id = activeStrokeId,
            points = stroke.points,
            settings = stroke.settings,
            materialSlot = state.activeMaterialSlot(),
            closed = state.curve.data.isClosed,
        )
    }

    private var lastCurvePreviewRevision = -1

    /**
     * Properties-panel edits (resolution, handle type, radius, fill) change the
     * curve without touching the canvas, so the preview also watches the curve
     * revision each frame instead of relying on every call site to refresh it.
     */
    private fun syncCurvePreview() {
        val curve = state.curve
        if (curve.hasCurve) {
            if (curve.revision != lastCurvePreviewRevision) refreshCurvePreview()
        } else if (lastCurvePreviewRevision != -1) {
            lastCurvePreviewRevision = -1
            activeStroke = null
        }
    }

    /**
     * Welds the selected strokes with a screen-consistent endpoint tolerance,
     * so two ends that look like they touch on screen weld at any zoom level.
     */
    fun weldSelectedStrokes(): Boolean {
        val ok = state.weldSelectedStrokes(24f / camera.zoom)
        if (ok) refreshCurvePreview()
        return ok
    }

    /** Edit bar Weld: merges picked points or joins selected strokes. */
    fun weldSelection(): Boolean {
        val ok = state.weldSelection(24f / camera.zoom)
        if (ok) refreshCurvePreview()
        return ok
    }

    /** Edit bar Close: closes the open edited or selected stroke. */
    fun closeOpenStroke(): Boolean {
        val ok = state.closeOpenStroke()
        if (ok) refreshCurvePreview()
        return ok
    }

    /** Manual Merge by Distance on curve anchors of the active drawing. */
    fun mergeCurveAnchorsByDistance(): Boolean {
        val ok = state.mergeByDistance()
        if (ok) refreshCurvePreview()
        return ok
    }

    /** Rebuilds the live post-draw shape preview from the editor state. */
    fun refreshShapeTweakPreview() {
        if (state.shapeTweak == null) {
            activeStroke = null
            return
        }
        val points = state.shapeTweakPoints()
        activeStroke = Stroke(
            id = activeStrokeId,
            points = points.map { StrokePoint(Vec3(it.x, it.y, 0f), 1f) },
            settings = state.strokeSettings(),
            materialSlot = state.activeMaterialSlot(),
            closed = state.shapeTweakClosed(),
            mode = state.strokeMode,
        )
    }

    fun worldToScreen(world: Vec2): Vec2 = camera.worldToScreen(world)

    /**
     * World rectangle for a reference bitmap: as large as 70% of the visible
     * canvas allows, centred on the current view.
     */
    fun referenceRect(pixelWidth: Int, pixelHeight: Int): FloatArray {
        val aspect = if (pixelWidth > 0 && pixelHeight > 0) {
            pixelWidth.toFloat() / pixelHeight.toFloat()
        } else {
            1f
        }
        val viewW = surfaceWidth / camera.zoom
        val viewH = surfaceHeight / camera.zoom
        var w = viewW * 0.7f
        var h = w / aspect
        if (h > viewH * 0.7f) {
            h = viewH * 0.7f
            w = h * aspect
        }
        val x = camera.offsetX + (viewW - w) * 0.5f
        val y = camera.offsetY + (viewH - h) * 0.5f
        return floatArrayOf(x, y, w, h)
    }

    fun resetView() {
        queueEvent {
            camera.reset()
            syncViewCenter()
        }
    }

    fun zoomBy(factor: Float) {
        queueEvent {
            camera.zoomBy(factor, surfaceWidth * 0.5f, surfaceHeight * 0.5f)
            syncViewCenter()
        }
    }

    fun frameAll() {
        val points = state.document.layers.flatMap { layer ->
            state.strokesOf(layer).flatMap { stroke -> stroke.expandedPoints() }
        }
        if (points.isEmpty()) {
            resetView()
            return
        }
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (p in points) {
            minX = min(minX, p.position.x)
            minY = min(minY, p.position.y)
            maxX = max(maxX, p.position.x)
            maxY = max(maxY, p.position.y)
        }
        val w = max(maxX - minX, 40f)
        val h = max(maxY - minY, 40f)
        val zoom = min(surfaceWidth / (w + 80f), surfaceHeight / (h + 80f)).coerceIn(0.1f, 24f)
        val cx = (minX + maxX) * 0.5f
        val cy = (minY + maxY) * 0.5f
        queueEvent {
            camera.setView(
                zoom,
                cx - surfaceWidth * 0.5f / zoom,
                cy - surfaceHeight * 0.5f / zoom,
            )
            syncViewCenter()
        }
    }

    /**
     * Reads the current GL frame and writes it as a PNG to the cache dir, then
     * calls [callback] with the resulting file (or null on failure). The pixel
     * read happens on the render thread; the callback runs on the main thread.
     */
    fun capturePng(callback: (File?) -> Unit) {
        val w = surfaceWidth
        val h = surfaceHeight
        if (w <= 0 || h <= 0) {
            callback(null)
            return
        }
        val bytes = ByteArray(w * h * 4)
        val mainHandler = Handler(Looper.getMainLooper())
        queueEvent {
            val buffer = java.nio.ByteBuffer.wrap(bytes)
            GLES30.glReadPixels(
                0, 0, w, h,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buffer,
            )
            // Convert RGBA bytes to ARGB ints, flipping vertically because GL's
            // origin is bottom-left while a bitmap's is top-left.
            val ints = IntArray(w * h)
            var idx = 0
            for (y in 0 until h) {
                val srcRow = (h - 1 - y) * w * 4
                for (x in 0 until w) {
                    val base = srcRow + x * 4
                    val r = bytes[base].toInt() and 0xFF
                    val g = bytes[base + 1].toInt() and 0xFF
                    val b = bytes[base + 2].toInt() and 0xFF
                    val a = bytes[base + 3].toInt() and 0xFF
                    ints[idx] = (a shl 24) or (r shl 16) or (g shl 8) or b
                    idx++
                }
            }
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bitmap.setPixels(ints, 0, w, 0, 0, w, h)
            val file = File(context.cacheDir, "cosmos-export-${System.currentTimeMillis()}.png")
            file.outputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            bitmap.recycle()
            mainHandler.post { callback(file) }
        }
    }

    // ---------------------------------------------------------------- render

    private inner class SceneRenderer : Renderer {

        private val renderer = CanvasRenderer()

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            GLES30.glClearColor(0.22f, 0.22f, 0.22f, 1f)
            renderer.onSurfaceCreated()
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            surfaceWidth = width.coerceAtLeast(1)
            surfaceHeight = height.coerceAtLeast(1)
            GLES30.glViewport(0, 0, surfaceWidth, surfaceHeight)
            syncViewCenter()
        }

        override fun onDrawFrame(gl: GL10?) {
            syncCurvePreview()
            val backdrop = state.canvasBackground
            GLES30.glClearColor(backdrop.r, backdrop.g, backdrop.b, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            val viewProj = Mat4.screenOrtho(
                width = surfaceWidth.toFloat(),
                height = surfaceHeight.toFloat(),
                zoom = camera.zoom,
                offsetX = camera.offsetX,
                offsetY = camera.offsetY,
            )
            val cursor = if (state.activeTool == Tool.CURSOR) state.cursorWorld else null
            val displayDocument = state.displayDocument
            val activeLayer = state.activeLayer()
            val active = activeStroke
            val mirrorAxis = state.activeObject()?.takeIf { it.mirror }?.location?.x
            val renderDocument = if (
                active != null && activeLayer != null && mirrorAxis != null
            ) {
                // The in-progress stroke is owned by CanvasView, not EditorState.
                // Add its reflected copy only to this frame's render document.
                val reflectedActive = mirrorStrokeX(active, mirrorAxis).copy(
                    id = MirrorModifier.liveMirrorId(active.id),
                )
                displayDocument.editDrawing(activeLayer.id, state.currentFrame) { strokes ->
                    strokes + reflectedActive
                }
            } else {
                displayDocument
            }
            renderer.draw(
                document = renderDocument,
                activeStroke = activeStroke,
                activeLayer = activeLayer,
                viewProj = viewProj.toFloatArray(),
                frame = state.currentFrame,
                selected = state.selectedStrokeIds,
                cursorX = cursor?.x,
                cursorY = cursor?.y,
                zoom = camera.zoom,
                minStrokeScreenPx = minStrokeScreenPx,
                onion = state.onionSkinSettings(),
                viewportWidth = surfaceWidth,
                viewportHeight = surfaceHeight,
            )
        }
    }
}
