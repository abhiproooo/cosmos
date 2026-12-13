package com.abhiproooo.cosmos.app

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.abhiproooo.cosmos.app.ui.AboutDialog
import com.abhiproooo.cosmos.app.ui.Blender
import com.abhiproooo.cosmos.app.ui.DatablockHeader
import com.abhiproooo.cosmos.app.ui.PropertiesPanel
import com.abhiproooo.cosmos.app.ui.TimelinePanel
import com.abhiproooo.cosmos.app.ui.ToolRail
import com.abhiproooo.cosmos.app.ui.TopBar
import com.abhiproooo.cosmos.app.ui.ViewportHeader
import com.abhiproooo.cosmos.core.Vec2
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun CosmosApp(state: EditorState) {
    val context = LocalContext.current
    val canvasView = remember { CanvasView(context, state) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var showAbout by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val importImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val copied = withContext(Dispatchers.IO) { copyReference(context, uri) }
                if (copied != null) {
                    val rect = canvasView.referenceRect(copied.second, copied.third)
                    state.addImageLayer(copied.first, rect[0], rect[1], rect[2], rect[3])
                } else {
                    state.notice = "Could not read that image"
                }
            }
        }
    }

    LaunchedEffect(state.playing) {
        while (state.playing) {
            delay(42)
            if (state.currentFrame >= state.endFrame) {
                state.playing = false
            } else {
                state.currentFrame++
            }
        }
    }

    LaunchedEffect(state.notice) {
        if (state.notice != null) {
            delay(2200)
            state.clearNotice()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Blender.window),
    ) {
        TopBar(
            state = state,
            canvas = { canvasView },
            onAbout = { showAbout = true },
            onImportImage = { importImage.launch("image/*") },
        )
        ViewportHeader(state = state, canvas = { canvasView })
        DatablockHeader(state = state, canvas = { canvasView })

        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (!state.fullCanvas) {
                ToolRail(state)
            }

            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                AndroidView(
                    factory = { canvasView },
                    modifier = Modifier.fillMaxSize(),
                )
                SelectionOverlay(state)
                PointEditOverlay(state, canvasView::worldToScreen)
                CurveTweakOverlay(state, canvasView::worldToScreen)
                ShapeTweakOverlay(state, canvasView::worldToScreen)
                CurveToolBar(state, canvasView)
                ShapeTweakBar(state, canvasView)
                EditPointBar(state)
                NoticeOverlay(state)
            }

            if (!state.fullCanvas && state.propertiesVisible) {
                PropertiesPanel(state)
            }
        }

        if (!state.fullCanvas) {
            TimelinePanel(state)
        }
    }

    if (showAbout) {
        AboutDialog { showAbout = false }
    }

    DisposableEffect(lifecycle, canvasView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> canvasView.onResume()
                Lifecycle.Event.ON_PAUSE -> canvasView.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}

@Composable
private fun SelectionOverlay(state: EditorState) {
    val polygon = state.marquee ?: return
    val cutting = state.activeTool == Tool.TRIM || state.activeTool == Tool.CARVER
    Canvas(modifier = Modifier.fillMaxSize()) {
        if (polygon.size < 2) return@Canvas
        val path = Path()
        path.moveTo(polygon[0].x, polygon[0].y)
        for (i in 1 until polygon.size) path.lineTo(polygon[i].x, polygon[i].y)
        if (state.marqueeClosed) path.close()
        drawPath(
            path = path,
            color = if (cutting) Blender.text else Blender.warning,
            style = Stroke(
                width = (if (cutting) 1.1.dp else 1.4.dp).toPx(),
                pathEffect = if (cutting) {
                    PathEffect.dashPathEffect(floatArrayOf(7f, 6f))
                } else {
                    null
                },
            ),
        )
    }
}

@Composable
private fun PointEditOverlay(state: EditorState, worldToScreen: (Vec2) -> Vec2) {
    val strokeId = state.editStrokeId ?: return
    val pointIndex = state.editPointIndex
    val layer = state.activeLayer() ?: return
    val stroke = state.strokesOf(layer).firstOrNull { it.id == strokeId } ?: return

    val selected = state.editSelectedPoints

    Canvas(modifier = Modifier.fillMaxSize()) {
        if (stroke.points.size > 1) {
            val path = Path()
            val first = worldToScreen(Vec2(stroke.points[0].position.x, stroke.points[0].position.y))
            path.moveTo(first.x, first.y)
            for (i in 1 until stroke.points.size) {
                val p = stroke.points[i]
                val s = worldToScreen(Vec2(p.position.x, p.position.y))
                path.lineTo(s.x, s.y)
            }
            if (stroke.closed) path.close()
            drawPath(
                path = path,
                color = Blender.accentLight.copy(alpha = 0.5f),
                style = Stroke(width = 1.2.dp.toPx()),
            )
        }
        for (i in stroke.points.indices) {
            val p = stroke.points[i]
            val screen = worldToScreen(Vec2(p.position.x, p.position.y))
            val center = Offset(screen.x, screen.y)
            val grabbing = i == pointIndex
            val picked = i in selected
            val radius = if (grabbing) 7.5.dp.toPx() else if (picked) 6.dp.toPx() else 4.5.dp.toPx()
            // Dark rim first so the handle stays readable on light artwork.
            drawCircle(Blender.window, center = center, radius = radius + 1.2.dp.toPx())
            drawCircle(
                color = when {
                    grabbing || picked -> Blender.warning
                    else -> Blender.accentLight
                },
                center = center,
                radius = radius,
            )
            if (!picked && !grabbing) {
                drawCircle(Blender.window, center = center, radius = 1.6.dp.toPx())
            }
        }
    }
}

/**
 * Handles of a just-drawn box, circle, line or arc: one dot per editable
 * point, amber while dragged.
 */
@Composable
private fun ShapeTweakOverlay(state: EditorState, worldToScreen: (Vec2) -> Vec2) {
    val tweak = state.shapeTweak ?: return
    val active = state.shapeTweakHandle

    Canvas(modifier = Modifier.fillMaxSize()) {
        tweak.points.forEachIndexed { index, p ->
            val center = worldToScreen(p).toOffset()
            drawCircle(Blender.window, center = center, radius = 6.dp.toPx())
            drawCircle(
                color = if (index == active) Blender.warning else Blender.accentLight,
                center = center,
                radius = if (index == active) 5.5.dp.toPx() else 4.5.dp.toPx(),
            )
        }
    }
}

/** Confirm or cancel bar for the post-draw shape tweak. */
@Composable
private fun ShapeTweakBar(state: EditorState, canvas: CanvasView) {
    val tweak = state.shapeTweak ?: return

    Box(
        modifier = Modifier.fillMaxSize().padding(bottom = 40.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Row(
            modifier = Modifier
                .background(Blender.popup.copy(alpha = 0.95f), RoundedCornerShape(5.dp))
                .padding(horizontal = 5.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${tweak.tool.label} · drag the dots",
                fontSize = 10.sp,
                color = Blender.textDim,
                modifier = Modifier.padding(horizontal = 3.dp),
            )
            EditBarButton("Confirm") {
                state.confirmShapeTweak()
                canvas.refreshShapeTweakPreview()
            }
            EditBarButton("Cancel") {
                state.cancelShapeTweak()
                canvas.refreshShapeTweakPreview()
            }
        }
    }
}

/**
 * The Curve tool's live manipulators: two Bézier handles as cyan diamonds
 * joined to their endpoints, and the endpoints themselves. The active
 * handle turns amber. Only these four points are shown, whatever the
 * subdivision count.
 */
@Composable
private fun CurveTweakOverlay(state: EditorState, worldToScreen: (Vec2) -> Vec2) {
    val curve = state.curveTweak ?: return
    val active = state.curveActiveHandle

    Canvas(modifier = Modifier.fillMaxSize()) {
        val start = worldToScreen(curve.start).toOffset()
        val end = worldToScreen(curve.end).toOffset()
        val h1 = worldToScreen(curve.h1).toOffset()
        val h2 = worldToScreen(curve.h2).toOffset()

        drawLine(Blender.accentLight.copy(alpha = 0.55f), start, h1, strokeWidth = 1.dp.toPx())
        drawLine(Blender.accentLight.copy(alpha = 0.55f), end, h2, strokeWidth = 1.dp.toPx())

        drawDiamond(h1, active == 0)
        drawDiamond(h2, active == 1)
        drawCircle(
            color = if (active == 2) Blender.warning else Blender.accentText,
            radius = 3.5.dp.toPx(),
            center = Offset(start.x, start.y),
        )
        drawCircle(
            color = if (active == 3) Blender.warning else Blender.accentText,
            radius = 3.5.dp.toPx(),
            center = Offset(end.x, end.y),
        )
    }
}

private fun Vec2.toOffset(): Offset = Offset(x, y)

private fun DrawScope.drawDiamond(center: Offset, active: Boolean) {
    val radius = if (active) 7.dp.toPx() else 5.5.dp.toPx()
    val path = Path().apply {
        moveTo(center.x, center.y - radius)
        lineTo(center.x + radius, center.y)
        lineTo(center.x, center.y + radius)
        lineTo(center.x - radius, center.y)
        close()
    }
    drawPath(path, color = if (active) Blender.warning else Blender.accentLight)
    drawPath(path, color = Blender.window, style = Stroke(width = 1.dp.toPx()))
}

/** Bottom bar for the Curve tool: subdivisions, extend, confirm, cancel. */
@Composable
private fun CurveToolBar(state: EditorState, canvas: CanvasView) {
    if (state.curveTweak == null) return

    Box(
        modifier = Modifier.fillMaxSize().padding(bottom = 40.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Row(
            modifier = Modifier
                .background(Blender.popup.copy(alpha = 0.95f), RoundedCornerShape(5.dp))
                .padding(horizontal = 5.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EditBarButton("−") {
                state.updateCurveSubdivisions(state.curveSubdivisions - 1)
                canvas.refreshCurvePreview()
            }
            Text(text = "${state.curveSubdivisions}", fontSize = 10.sp, color = Blender.textDim)
            EditBarButton("+") {
                state.updateCurveSubdivisions(state.curveSubdivisions + 1)
                canvas.refreshCurvePreview()
            }
            EditBarButton("Extend") {
                state.extendCurve()
                canvas.refreshCurvePreview()
            }
            EditBarButton("Confirm") {
                state.confirmCurve()
                canvas.refreshCurvePreview()
            }
            EditBarButton("Cancel") {
                state.cancelCurve()
                canvas.refreshCurvePreview()
            }
        }
    }
}

/** Compact action bar shown while a path is open in Edit Mode. */
@Composable
private fun EditPointBar(state: EditorState) {
    if (!state.editMode || state.editStrokeId == null) return
    val picked = state.editSelectedPoints.size

    Box(
        modifier = Modifier.fillMaxSize().padding(bottom = 40.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Row(
            modifier = Modifier
                .background(Blender.popup.copy(alpha = 0.95f), RoundedCornerShape(5.dp))
                .padding(horizontal = 5.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EditBarButton(
                label = if (state.editAddPointMode) "Add •" else "Add",
                active = state.editAddPointMode,
                onClick = { state.toggleAddPointMode() },
            )
            EditBarButton("All", onClick = { state.selectAllPoints() })
            EditBarButton("None", onClick = { state.clearPointSelection() })
            EditBarButton("Delete", onClick = { state.deleteSelectedPoints() })
            Text(
                text = "$picked",
                fontSize = 10.sp,
                color = Blender.textDim,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
            EditBarButton("Done", onClick = { state.clearPointEditSelection() })
        }
    }
}

@Composable
private fun EditBarButton(
    label: String,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .height(22.dp)
            .background(if (active) Blender.accent else Blender.headerLight, RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, fontSize = 10.sp, color = Blender.text)
    }
}

@Composable
private fun NoticeOverlay(state: EditorState) {
    val notice = state.notice ?: return
    Box(
        modifier = Modifier.fillMaxSize().padding(bottom = 10.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            modifier = Modifier
                .background(Blender.popup.copy(alpha = 0.94f), RoundedCornerShape(5.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text(text = notice, fontSize = 11.sp, color = Blender.text)
        }
    }
}

/**
 * Copies a picked image into app storage and reports its pixel size, so the
 * reference survives the picker's temporary URI grant.
 */
private fun copyReference(context: Context, uri: Uri): Triple<String, Int, Int>? {
    return try {
        val dir = File(context.filesDir, "reference").apply { mkdirs() }
        val file = File(dir, "ref-${System.currentTimeMillis()}.img")
        val stream = context.contentResolver.openInputStream(uri) ?: return null
        stream.use { input ->
            file.outputStream().use { output -> input.copyTo(output) }
        }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) {
            file.delete()
            return null
        }
        Triple(file.absolutePath, options.outWidth, options.outHeight)
    } catch (_: Throwable) {
        null
    }
}
