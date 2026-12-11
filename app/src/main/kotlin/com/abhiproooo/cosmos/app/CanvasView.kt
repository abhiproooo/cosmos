package com.abhiproooo.cosmos.app

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.view.MotionEvent
import com.abhiproooo.cosmos.core.Mat4
import com.abhiproooo.cosmos.core.Stroke
import com.abhiproooo.cosmos.core.StrokePoint
import com.abhiproooo.cosmos.core.StrokeSettings
import com.abhiproooo.cosmos.core.Vec3
import com.abhiproooo.cosmos.render.gl.CanvasRenderer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Canvas surface: one finger draws, two fingers pan and zoom.
 *
 * The stroke being drawn is published to the GL thread as an immutable snapshot
 * ([activeStroke]); everything already committed lives in the document and is
 * cached on the GPU by [CanvasRenderer].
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

    @Volatile
    private var activeStroke: Stroke? = null

    private val activePoints = ArrayList<StrokePoint>(512)
    private var activeStrokeId = 0L

    private var gesturing = false
    private var lastCentroidX = 0f
    private var lastCentroidY = 0f
    private var lastSpan = 0f

    init {
        setEGLContextClientVersion(3)
        preserveEGLContextOnPause = true
        setRenderer(scene)
        renderMode = RENDERMODE_CONTINUOUSLY
        isClickable = true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                gesturing = false
                beginStroke(event)
            }

            MotionEvent.ACTION_MOVE -> {
                if (gesturing) updateGesture(event) else appendPoints(event)
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                // A second finger means navigation, not drawing.
                commitStroke()
                startGesture(event)
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (event.pointerCount - 1 < 2) {
                    gesturing = false
                } else {
                    startGesture(event)
                }
            }

            MotionEvent.ACTION_UP -> {
                if (!gesturing) commitStroke()
                gesturing = false
            }

            MotionEvent.ACTION_CANCEL -> {
                cancelStroke()
                gesturing = false
            }
        }
        return true
    }

    private fun beginStroke(event: MotionEvent) {
        activeStrokeId = state.newStrokeId()
        activePoints.clear()
        appendPoints(event)
    }

    private fun appendPoints(event: MotionEvent) {
        val channelPressure = event.getPressure(0)
        for (h in 0 until event.historySize) {
            addSample(
                event.getHistoricalX(0, h),
                event.getHistoricalY(0, h),
                event.getHistoricalPressure(0, h),
            )
        }
        addSample(event.x, event.y, channelPressure)
    }

    private fun addSample(screenX: Float, screenY: Float, pressure: Float) {
        val world = camera.screenToWorld(screenX, screenY)
        activePoints.add(
            StrokePoint(
                position = Vec3(world.x, world.y, 0f),
                pressure = pressure.coerceIn(0f, 1f),
            )
        )
        activeStroke = Stroke(
            id = activeStrokeId,
            points = activePoints.toList(),
            settings = StrokeSettings(width = state.strokeWidth),
        )
    }

    private fun commitStroke() {
        val stroke = activeStroke ?: return
        activeStroke = null
        activePoints.clear()
        if (stroke.points.isNotEmpty()) {
            state.mutate { it.addStroke(stroke) }
        }
    }

    private fun cancelStroke() {
        activeStroke = null
        activePoints.clear()
    }

    private fun startGesture(event: MotionEvent) {
        gesturing = true
        lastCentroidX = centroidX(event)
        lastCentroidY = centroidY(event)
        lastSpan = span(event)
    }

    private fun updateGesture(event: MotionEvent) {
        val cx = centroidX(event)
        val cy = centroidY(event)
        val s = span(event)

        if (lastSpan > 1f && s > 1f) {
            camera.zoomBy(s / lastSpan, cx, cy)
        }
        camera.panBy(cx - lastCentroidX, cy - lastCentroidY)

        lastCentroidX = cx
        lastCentroidY = cy
        lastSpan = s
    }

    private fun centroidX(event: MotionEvent): Float {
        var sum = 0f
        for (i in 0 until event.pointerCount) sum += event.getX(i)
        return sum / event.pointerCount
    }

    private fun centroidY(event: MotionEvent): Float {
        var sum = 0f
        for (i in 0 until event.pointerCount) sum += event.getY(i)
        return sum / event.pointerCount
    }

    private fun span(event: MotionEvent): Float {
        if (event.pointerCount < 2) return 0f
        val cx = centroidX(event)
        val cy = centroidY(event)
        var sum = 0f
        for (i in 0 until event.pointerCount) {
            val dx = event.getX(i) - cx
            val dy = event.getY(i) - cy
            sum += kotlin.math.sqrt(dx * dx + dy * dy)
        }
        return sum / event.pointerCount
    }

    private inner class SceneRenderer : Renderer {

        private val renderer = CanvasRenderer()

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            GLES30.glClearColor(0.063f, 0.067f, 0.078f, 1f)
            renderer.onSurfaceCreated()
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            surfaceWidth = width.coerceAtLeast(1)
            surfaceHeight = height.coerceAtLeast(1)
            GLES30.glViewport(0, 0, surfaceWidth, surfaceHeight)
        }

        override fun onDrawFrame(gl: GL10?) {
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            val viewProj = Mat4.screenOrtho(
                width = surfaceWidth.toFloat(),
                height = surfaceHeight.toFloat(),
                zoom = camera.zoom,
                offsetX = camera.offsetX,
                offsetY = camera.offsetY,
            )
            renderer.draw(state.document, activeStroke, viewProj.toFloatArray())
        }
    }
}
