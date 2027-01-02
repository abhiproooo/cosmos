package com.abhiproooo.cosmos.app

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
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
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.abhiproooo.cosmos.app.ui.AboutDialog
import com.abhiproooo.cosmos.app.ui.NumberField
import com.abhiproooo.cosmos.app.ui.Blender
import com.abhiproooo.cosmos.app.ui.DatablockHeader
import com.abhiproooo.cosmos.app.ui.GalleryDialog
import com.abhiproooo.cosmos.app.ui.PropertiesPanel
import com.abhiproooo.cosmos.app.ui.RenameDialog
import com.abhiproooo.cosmos.app.ui.TimelinePanel
import com.abhiproooo.cosmos.app.ui.ToolRail
import com.abhiproooo.cosmos.app.ui.TopBar
import com.abhiproooo.cosmos.app.ui.ViewportHeader
import com.abhiproooo.cosmos.core.CurveKind
import com.abhiproooo.cosmos.core.Vec2
import com.abhiproooo.cosmos.core.expandedAnchored
import com.abhiproooo.cosmos.core.expandedPoints
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.floor

@Composable
fun CosmosApp(state: EditorState) {
    val context = LocalContext.current
    val canvasView = remember { CanvasView(context, state) }
    val store = remember(context) { ProjectStore(context) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var showAbout by remember { mutableStateOf(false) }
    var showGallery by remember { mutableStateOf(false) }
    var showSaveAs by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun saveProject(name: String, asNew: Boolean) {
        if (saving) return
        state.commitPendingEdits()
        val cleanName = name.trim().take(64).ifEmpty { "Untitled" }
        val snapshot = state.projectSnapshot(cleanName)
        val savedDocument = snapshot.document
        val existingId = if (asNew) null else state.projectId
        saving = true
        scope.launch {
            val stored = withContext(Dispatchers.IO) {
                runCatching {
                    val result = if (asNew) {
                        store.saveNew(cleanName, savedDocument)
                    } else {
                        store.save(cleanName, savedDocument, existingId)
                    }
                    store.saveSession(result.project, result.id, dirty = false)
                    result
                }.getOrNull()
            }
            saving = false
            if (stored != null) {
                state.markSaved(stored.project.name, stored.id, savedDocument)
                state.notice = "Saved ${stored.project.name}"
            } else {
                state.notice = "Could not save project"
            }
        }
    }

    /** Shares [file] through the system share sheet. Must be called on the main thread. */
    fun shareFile(file: File, mimeType: String, title: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, title))
    }

    /** Shares the current saved .cosmos project file through the system share sheet. */
    fun shareProject() {
        state.commitPendingEdits()
        val id = state.projectId ?: return
        scope.launch {
            val file = withContext(Dispatchers.IO) { store.projectFile(id) }
            if (file != null) {
                // Share must run on the main thread.
                withContext(Dispatchers.Main) {
                    shareFile(file, "application/json", "Share Cosmos project")
                }
            } else {
                state.notice = "Nothing to share yet — save the project first"
            }
        }
    }

    /** Exports the current frame as a PNG and shares it through the system share sheet. */
    fun exportPng() {
        state.commitPendingEdits()
        canvasView.capturePng { file ->
            if (file != null) {
                shareFile(file, "image/png", "Share Cosmos image")
            } else {
                state.notice = "Could not export image"
            }
        }
    }

    LaunchedEffect(Unit) {
        val restored = withContext(Dispatchers.IO) { store.loadSession() }
        if (restored != null) {
            state.loadProject(restored.project, restored.projectId, dirty = restored.dirty)
            state.notice = if (restored.dirty) "Restored unsaved work" else "Continued ${restored.project.name}"
        }
    }

    LaunchedEffect(state.revision, state.isDirty) {
        if (state.isDirty) {
            delay(1200)
            val snapshot = state.projectSnapshot()
            val id = state.projectId
            withContext(Dispatchers.IO) {
                store.saveSession(snapshot, id, dirty = true)
            }
        }
    }

    // Texture picker: true = Fill texture, false = Stroke texture.
    var pendingTextureIsFill by remember { mutableStateOf<Boolean?>(null) }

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

    val pickTexture = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val isFill = pendingTextureIsFill ?: false
        pendingTextureIsFill = null
        if (uri != null) {
            scope.launch {
                val copied = withContext(Dispatchers.IO) { copyReference(context, uri) }
                if (copied != null) {
                    if (isFill) state.setFillTexture(copied.first) else state.setStrokeTexture(copied.first)
                } else {
                    state.notice = "Could not read that texture image"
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
            onSave = {
                if (state.projectId == null) showSaveAs = true else saveProject(state.projectName, asNew = false)
            },
            onSaveAs = { showSaveAs = true },
            onShareProject = { shareProject() },
            onExportImage = { exportPng() },
            onOpenGallery = { showGallery = true },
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
                SelectionOverlay(state, canvasView::worldToScreen)
                TransformBoxOverlay(state, canvasView::worldToScreen)
                ObjectBoxOverlay(state, canvasView::worldToScreen)
                PointEditOverlay(state, canvasView::worldToScreen)
                BrushCursorOverlay(state, canvasView)
                CurveOverlay(state, canvasView::worldToScreen)
                ShapeTweakOverlay(state, canvasView::worldToScreen)
                CurveBar(state, canvasView)
                ShapeTweakBar(state, canvasView)
                EditPointBar(state)
                NoticeOverlay(state)
            }

            if (!state.fullCanvas && state.propertiesVisible) {
                PropertiesPanel(
                    state = state,
                    onPickTexture = { isFill ->
                        pendingTextureIsFill = isFill
                        pickTexture.launch("image/*")
                    },
                )
            }
        }

        if (!state.fullCanvas) {
            TimelinePanel(state)
        }
    }

    if (showAbout) {
        AboutDialog { showAbout = false }
    }

    if (showSaveAs) {
        RenameDialog(
            title = "Save Project As",
            initial = state.projectName,
            confirmLabel = "Save",
            onDismiss = { showSaveAs = false },
            onConfirm = { name ->
                showSaveAs = false
                saveProject(name, asNew = true)
            },
        )
    }

    if (showGallery) {
        GalleryDialog(
            store = store,
            currentProjectId = state.projectId,
            dirty = state.isDirty,
            onDismiss = { showGallery = false },
            onOpen = { item ->
                showGallery = false
                state.loadProject(item.project, item.id, dirty = false)
                canvasView.refreshCurvePreview()
                scope.launch(Dispatchers.IO) {
                    store.saveSession(item.project, item.id, dirty = false)
                }
            },
        )
    }

    DisposableEffect(lifecycle, canvasView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> canvasView.onResume()
                Lifecycle.Event.ON_PAUSE -> {
                    canvasView.onPause()
                    val snapshot = state.projectSnapshot()
                    val id = state.projectId
                    val dirty = state.isDirty
                    scope.launch(Dispatchers.IO) {
                        store.saveSession(snapshot, id, dirty)
                    }
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}

@Composable
private fun SelectionOverlay(state: EditorState, worldToScreen: (Vec2) -> Vec2) {
    val polygon = state.marquee
    val previewRegions = state.fillPreviewRegions
    val fillPreview = state.fillPreview
    val fillLoop = state.fillLoop
    val gapAids = state.fillGapAids
    val guides = state.activeLayer()?.let { layer ->
        state.strokesOf(layer).filter { it.fillGuide }
    } ?: emptyList()
    if (polygon == null && previewRegions.isEmpty() && fillPreview == null &&
        fillLoop.isEmpty() && gapAids.isEmpty() && guides.isEmpty()
    ) return
    val cutting = state.activeTool == Tool.TRIM || state.activeTool == Tool.CARVER
    Canvas(modifier = Modifier.fillMaxSize()) {
        fun drawWorldLoop(points: List<Vec2>, color: Color, dash: Boolean = true) {
            if (points.size < 2) return
            val path = Path()
            val first = worldToScreen(points[0])
            path.moveTo(first.x, first.y)
            for (i in 1 until points.size) {
                val p = worldToScreen(points[i])
                path.lineTo(p.x, p.y)
            }
            path.close()
            drawPath(
                path = path,
                color = color,
                style = Stroke(
                    width = 1.4.dp.toPx(),
                    pathEffect = if (dash) PathEffect.dashPathEffect(floatArrayOf(5f, 4f)) else null,
                ),
            )
        }
        if (previewRegions.isNotEmpty()) {
            for (region in previewRegions) {
                drawWorldLoop(region.outer, Blender.accentLight)
                for (hole in region.holes) {
                    drawWorldLoop(hole, Blender.warning)
                }
            }
        } else if (fillPreview != null && fillPreview.size >= 2) {
            drawWorldLoop(fillPreview, Blender.accentLight)
        }
        // Drag path being traced with the Fill tool (one seed per region).
        if (fillLoop.size >= 2) {
            val path = Path()
            val first = worldToScreen(fillLoop[0])
            path.moveTo(first.x, first.y)
            for (i in 1 until fillLoop.size) {
                val p = worldToScreen(fillLoop[i])
                path.lineTo(p.x, p.y)
            }
            drawPath(
                path = path,
                color = Blender.accent.copy(alpha = 0.6f),
                style = Stroke(
                    width = 1.4.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f)),
                ),
            )
        }
        // Gap closure visual aids (temporary bridges/extension lines).
        for ((a, b) in gapAids) {
            val sa = worldToScreen(a)
            val sb = worldToScreen(b)
            drawLine(
                color = Color(0xFF4FC3F7),
                start = Offset(sa.x, sa.y),
                end = Offset(sb.x, sb.y),
                strokeWidth = 1.6.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 3f)),
            )
        }
        // Fill Guide auxiliary strokes.
        for (stroke in guides) {
            val points = stroke.expandedPoints().map {
                worldToScreen(Vec2(it.position.x, it.position.y))
            }
            if (points.size < 2) continue
            val path = Path()
            path.moveTo(points[0].x, points[0].y)
            for (i in 1 until points.size) path.lineTo(points[i].x, points[i].y)
            if (stroke.closed) path.close()
            drawPath(
                path = path,
                color = Color(0xFF6A9FD8),
                style = Stroke(
                    width = 1.6.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 4f)),
                ),
            )
        }
        if (polygon == null || polygon.size < 2) return@Canvas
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

/**
 * Harmony-style transform box around the selected strokes in Strokes mode:
 * four corner scale grips and a rotation grip above the box. Dragging a corner
 * scales from the opposite corner; the grip rotates around the centre.
 */
@Composable
private fun TransformBoxOverlay(state: EditorState, worldToScreen: (Vec2) -> Vec2) {
    if (state.editSelectMode != EditSelectMode.STROKES) return
    val box = state.selectionBounds() ?: return
    Canvas(modifier = Modifier.fillMaxSize()) {
        val a = worldToScreen(Vec2(box.minX, box.minY))
        val b = worldToScreen(Vec2(box.maxX, box.maxY))
        val left = minOf(a.x, b.x)
        val top = minOf(a.y, b.y)
        val right = maxOf(a.x, b.x)
        val bottom = maxOf(a.y, b.y)
        val grip = 5.dp.toPx()
        drawRect(
            color = Blender.accentLight,
            topLeft = Offset(left, top),
            size = Size(right - left, bottom - top),
            style = Stroke(
                width = 1.2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f)),
            ),
        )
        val corners = listOf(
            Offset(left, top),
            Offset(right, top),
            Offset(left, bottom),
            Offset(right, bottom),
        )
        for (c in corners) {
            drawCircle(Blender.window, radius = grip + 1.dp.toPx(), center = c)
            drawCircle(Blender.accentText, radius = grip, center = c)
        }
        val topCenter = Offset((left + right) * 0.5f, top)
        val rotate = Offset(topCenter.x, top - 26.dp.toPx())
        drawLine(Blender.accentLight, topCenter, rotate, strokeWidth = 1.2.dp.toPx())
        drawCircle(Blender.window, radius = grip + 1.dp.toPx(), center = rotate)
        drawCircle(Blender.accentLight, radius = grip, center = rotate)
    }
}

/**
 * Box around the active object's strokes in world space, shown when the Tweak
 * tool can move the whole object. The box itself isn't draggable — drag inside
 * it to move the object; drag a corner to scale/rotate (TransformBoxOverlay).
 */
@Composable
private fun ObjectBoxOverlay(state: EditorState, worldToScreen: (Vec2) -> Vec2) {
    if (state.activeTool != Tool.SELECT_TWEAK || state.editMode) return
    val objId = state.activeObjectId
    val box = state.objectWorldBounds(objId) ?: return
    Canvas(modifier = Modifier.fillMaxSize()) {
        val a = worldToScreen(Vec2(box.minX, box.minY))
        val b = worldToScreen(Vec2(box.maxX, box.maxY))
        val left = minOf(a.x, b.x)
        val top = minOf(a.y, b.y)
        val right = maxOf(a.x, b.x)
        val bottom = maxOf(a.y, b.y)
        val moving = state.isObjectMoveActive()
        drawRect(
            color = if (moving) Blender.accent else Blender.accentLight.copy(alpha = 0.6f),
            topLeft = Offset(left, top),
            size = Size(right - left, bottom - top),
            style = Stroke(
                width = 1.4.dp.toPx(),
                pathEffect = if (moving) null else PathEffect.dashPathEffect(floatArrayOf(6f, 4f)),
            ),
        )
        val cx = (left + right) * 0.5f
        val cy = (top + bottom) * 0.5f
        val grip = 5.dp.toPx()
        for (c in listOf(Offset(left, top), Offset(right, top), Offset(left, bottom), Offset(right, bottom))) {
            drawCircle(Blender.window, radius = grip + 1.dp.toPx(), center = c)
            drawCircle(Blender.accentText, radius = grip, center = c)
        }
    }
}

@Composable
private fun BrushCursorOverlay(state: EditorState, canvasView: CanvasView) {
    val tool = state.activeTool
    val cursor = canvasView.brushCursor
    var previewVisible by remember { mutableStateOf(false) }
    LaunchedEffect(state.brushSizePreviewToken) {
        if (state.brushSizePreviewToken > 0) {
            previewVisible = true
            delay(850)
            previewVisible = false
        }
    }

    val previewRadiusPx = when (tool) {
        Tool.ERASE -> state.eraserSize
        Tool.SMOOTH_BRUSH -> state.smoothBrushRadius
        else -> 0f
    }.coerceAtLeast(1f)

    Canvas(modifier = Modifier.fillMaxSize()) {
        fun drawOutline(center: Offset, radiusPx: Float, alpha: Float) {
            if (radiusPx <= 0f) return
            // Dark underlay keeps the thin light ring visible on both dark and
            // light artwork; both strokes are centred on the exact radius.
            drawCircle(
                color = Color.Black.copy(alpha = 0.38f * alpha),
                radius = radiusPx,
                center = center,
                style = Stroke(width = 3.2.dp.toPx()),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.92f * alpha),
                radius = radiusPx,
                center = center,
                style = Stroke(width = 1.25.dp.toPx()),
            )
        }

        // cursor.radiusPx also covers a temporary eraser-end touch while the
        // previously selected tool remains active in the toolbar.
        if (cursor.visible && cursor.radiusPx > 0f) {
            drawOutline(Offset(cursor.x, cursor.y), cursor.radiusPx, 1f)
        }
        if (previewVisible && (tool == Tool.ERASE || tool == Tool.SMOOTH_BRUSH)) {
            drawOutline(
                Offset(size.width * 0.5f, size.height * 0.5f),
                previewRadiusPx,
                0.95f,
            )
        }
    }
}

private data class EditOverlayDot(
    val center: Offset,
    val radius: Float,
    val selected: Boolean,
    val protected: Boolean,
)

@Composable
private fun PointEditOverlay(state: EditorState, worldToScreen: (Vec2) -> Vec2) {
    if (!state.editMode) return
    val layer = state.activeLayer() ?: return
    val strokes = state.strokesOf(layer)
    if (strokes.isEmpty()) return

    val editStrokeId = state.editStrokeId
    val pointIndex = state.editPointIndex
    val selected = state.editSelectedPoints
    val selectedSegments = state.editSelectedSegments
    val weldAt = state.pointWeldAt

    Canvas(modifier = Modifier.fillMaxSize()) {
        val orange = Color(0xFFFF9800)
        val orangeBright = Color(0xFFFFD27A)
        val lineWidth = 0.75.dp.toPx()

        // ---- connecting lines: one batched path for the whole layer ----
        val linePath = Path()
        var hasLines = false
        for (stroke in strokes) {
            if (stroke.fillOnly) continue
            // Fitted freehand Beziers use their dense sampled cache for the
            // connecting line; legacy Curve-tool strokes are drawn by CurveOverlay.
            if (stroke.curve != null && !stroke.smooth) continue
            val pts = if (stroke.curve != null) stroke.expandedPoints() else stroke.points
            if (pts.size < 2) continue
            val first = worldToScreen(Vec2(pts[0].position.x, pts[0].position.y))
            linePath.moveTo(first.x, first.y)
            for (i in 1 until pts.size) {
                val p = pts[i]
                val s = worldToScreen(Vec2(p.position.x, p.position.y))
                linePath.lineTo(s.x, s.y)
            }
            if (stroke.closed) linePath.close()
            hasLines = true
        }
        if (hasLines) {
            drawPath(
                path = linePath,
                color = orange.copy(alpha = 0.65f),
                style = Stroke(width = lineWidth),
            )
        }

        // ---- selected segments highlighted in bright orange ----
        if (editStrokeId != null && selectedSegments.isNotEmpty()) {
            val editStroke = strokes.firstOrNull { it.id == editStrokeId }
            if (editStroke != null) {
                val samples = editStroke.expandedAnchored()
                if (samples.size >= 2) {
                    val pairs = if (editStroke.closed) samples.size else samples.size - 1
                    for (j in 0 until pairs) {
                        if (samples[j].anchorSegment !in selectedSegments) continue
                        val a = samples[j].point
                        val b = samples[(j + 1) % samples.size].point
                        val sa = worldToScreen(Vec2(a.position.x, a.position.y))
                        val sb = worldToScreen(Vec2(b.position.x, b.position.y))
                        drawLine(
                            color = orangeBright,
                            start = Offset(sa.x, sa.y),
                            end = Offset(sb.x, sb.y),
                            strokeWidth = 3.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                }
            }
        }

        // ---- Bezier handles: only for selected fitted anchors ----
        for (stroke in strokes) {
            val curve = stroke.curve ?: continue
            if (!stroke.smooth || stroke.id != editStrokeId) continue
            for (i in curve.points.indices) {
                if (i !in selected && i != pointIndex) continue
                val anchor = curve.points[i]
                val center = worldToScreen(anchor.position).toOffset()
                val left = worldToScreen(anchor.left).toOffset()
                val right = worldToScreen(anchor.right).toOffset()
                val handleColor = orangeBright.copy(alpha = 0.75f)
                drawLine(handleColor, center, left, 0.75.dp.toPx())
                drawLine(handleColor, center, right, 0.75.dp.toPx())
                drawCircle(
                    color = Color.Black.copy(alpha = 0.45f),
                    radius = 3.25.dp.toPx(),
                    center = left,
                )
                drawCircle(color = orangeBright, radius = 2.25.dp.toPx(), center = left)
                drawCircle(
                    color = Color.Black.copy(alpha = 0.45f),
                    radius = 3.25.dp.toPx(),
                    center = right,
                )
                drawCircle(color = orangeBright, radius = 2.25.dp.toPx(), center = right)
            }
        }

        // ---- dots on every anchor, with screen-space decluttering ----
        // Visual sizes are diameters: 3.5dp unselected and 6dp selected.
        val unselectedRadius = 1.75.dp.toPx()
        val selectedRadius = 3.dp.toPx()
        val darkRingWidth = 0.5.dp.toPx()
        val minCenterSpacing = 12.dp.toPx()

        val dots = ArrayList<EditOverlayDot>()
        for (stroke in strokes) {
            if (stroke.fillOnly) continue
            // Legacy Curve-tool strokes have their own CurveOverlay. Fitted
            // freehand Beziers use Stroke.points as the minimal anchor list.
            if (stroke.curve != null && !stroke.smooth) continue

            val isEdit = stroke.id == editStrokeId
            val curveData = stroke.curve
            val anchorCount = curveData?.points?.size ?: stroke.points.size
            for (i in 0 until anchorCount) {
                val position = curveData?.points?.get(i)?.position
                    ?: stroke.points[i].xy()
                val screen = worldToScreen(position)
                val picked = isEdit && (i in selected || i == pointIndex)
                // Endpoints are navigation anchors and stay visible even when
                // zoomed out; selected points are explicit user targets.
                val isEndpoint = i == 0 || i == anchorCount - 1
                dots.add(
                    EditOverlayDot(
                        center = Offset(screen.x, screen.y),
                        radius = if (picked) selectedRadius else unselectedRadius,
                        selected = picked,
                        protected = picked || isEndpoint,
                    )
                )
            }
        }

        // Protected dots are always drawn and act as spacing anchors. Ordinary
        // unselected dots are then accepted in stroke/index order only when
        // they remain at least 12dp from every already accepted dot. Because
        // this is screen-space, zooming in naturally reveals all points once
        // their centres are farther apart than the threshold.
        val cell = minCenterSpacing.coerceAtLeast(1f)
        val grid = HashMap<Long, ArrayList<EditOverlayDot>>()
        val visibleDots = ArrayList<EditOverlayDot>()
        fun gridKey(cx: Int, cy: Int): Long =
            (cx.toLong() shl 32) xor (cy.toLong() and 0xffffffffL)

        fun nearVisibleDot(dot: EditOverlayDot): Boolean {
            val cx = floor(dot.center.x / cell).toInt()
            val cy = floor(dot.center.y / cell).toInt()
            var gx = -1
            while (gx <= 1) {
                var gy = -1
                while (gy <= 1) {
                    val bucket = grid[gridKey(cx + gx, cy + gy)]
                    if (bucket != null) {
                        for (other in bucket) {
                            val dx = dot.center.x - other.center.x
                            val dy = dot.center.y - other.center.y
                            if (dx * dx + dy * dy < minCenterSpacing * minCenterSpacing) {
                                return true
                            }
                        }
                    }
                    gy++
                }
                gx++
            }
            return false
        }

        fun addVisibleDot(dot: EditOverlayDot) {
            visibleDots.add(dot)
            val cx = floor(dot.center.x / cell).toInt()
            val cy = floor(dot.center.y / cell).toInt()
            grid.getOrPut(gridKey(cx, cy)) { ArrayList() }.add(dot)
        }

        for (dot in dots) {
            if (dot.protected) addVisibleDot(dot)
        }
        for (dot in dots) {
            if (!dot.protected && !nearVisibleDot(dot)) addVisibleDot(dot)
        }

        for (dot in visibleDots) {
            val fillColor = if (dot.selected) orangeBright else orange
            // A filled dark disc underneath the orange disc leaves a 0.5dp
            // dark ring around unselected points and keeps selected points
            // legible over both light and dark artwork.
            drawCircle(
                color = Color.Black.copy(alpha = 0.42f),
                radius = dot.radius + darkRingWidth,
                center = dot.center,
            )
            drawCircle(
                color = fillColor,
                radius = dot.radius,
                center = dot.center,
            )
        }

        // Weld cue target ring.
        weldAt?.let { target ->
            val center = worldToScreen(target).toOffset()
            drawCircle(
                color = orangeBright,
                center = center,
                radius = 11.dp.toPx(),
                style = Stroke(width = 2.dp.toPx()),
            )
        }
    }
}

/**
 * Handles of a just-drawn box, circle or line: one dot per editable point,
 * amber while dragged.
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
 * Curve tool overlay: control points (orange when selected), Bezier handles
 * for selected points, an optional grid with X/Y axes, and point indices.
 */
@Composable
private fun CurveOverlay(state: EditorState, worldToScreen: (Vec2) -> Vec2) {
    val curve = state.curve.data
    val selected = state.curve.selected
    val active = state.curve.activeIndex
    if (curve.points.isEmpty() && !state.curve.snapToGrid) return

    Canvas(modifier = Modifier.fillMaxSize()) {
        if (state.curve.snapToGrid) drawCurveGrid(state, worldToScreen)

        // Handles belong to selected (or active) points.
        if (curve.kind == CurveKind.BEZIER) {
            for (i in curve.points.indices) {
                if (i !in selected && i != active) continue
                val point = curve.points[i]
                val center = worldToScreen(point.position).toOffset()
                val left = worldToScreen(point.left).toOffset()
                val right = worldToScreen(point.right).toOffset()
                drawLine(Blender.accentLight.copy(alpha = 0.55f), center, left, 1.dp.toPx())
                drawLine(Blender.accentLight.copy(alpha = 0.55f), center, right, 1.dp.toPx())
                drawHandleDot(left)
                drawHandleDot(right)
            }
        }

        for (i in curve.points.indices) {
            val position = worldToScreen(curve.points[i].position).toOffset()
            val isSelected = i in selected
            val isActive = i == active
            val radius = when {
                isActive -> 6.5.dp.toPx()
                isSelected -> 5.5.dp.toPx()
                else -> 4.dp.toPx()
            }
            drawCircle(Blender.window, center = position, radius = radius + 1.2.dp.toPx())
            drawCircle(
                color = if (isSelected) Blender.warning else Blender.accentLight,
                center = position,
                radius = radius,
            )
            if (isActive) {
                drawCircle(Blender.accentText, center = position, radius = 2.dp.toPx())
            }
        }

        // Endpoint snap cue: a ring around the anchor the free end just
        // locked onto while dragging it.
        state.curve.weldSnapAt?.let { snapped ->
            val center = worldToScreen(snapped).toOffset()
            drawCircle(
                color = Blender.accentText,
                center = center,
                radius = 9.dp.toPx(),
                style = Stroke(width = 2.dp.toPx()),
            )
        }

        if (state.curve.showIndices && curve.points.isNotEmpty()) {
            val paint = android.graphics.Paint().apply {
                color = android.graphics.Color.WHITE
                textSize = 10.sp.toPx()
                isAntiAlias = true
            }
            for (i in curve.points.indices) {
                val position = worldToScreen(curve.points[i].position)
                drawContext.canvas.nativeCanvas.drawText(
                    "$i",
                    position.x + 8.dp.toPx(),
                    position.y - 8.dp.toPx(),
                    paint,
                )
            }
        }
    }
}

private fun Vec2.toOffset(): Offset = Offset(x, y)

private fun DrawScope.drawHandleDot(center: Offset) {
    drawCircle(Blender.window, center = center, radius = 4.dp.toPx())
    drawCircle(Blender.accentLight, center = center, radius = 2.8.dp.toPx())
}

/** Grid + X/Y axes for the Curve tool, shown while snapping is on. */
private fun DrawScope.drawCurveGrid(state: EditorState, worldToScreen: (Vec2) -> Vec2) {
    val origin = worldToScreen(Vec2(0f, 0f))
    val unit = worldToScreen(Vec2(1f, 0f)).x - origin.x
    if (unit <= 0f) return

    val step = state.curve.gridSpacing.coerceAtLeast(1f) * unit
    if (step > 4f) {
        val grid = Color(0x33FFFFFF)
        var x = origin.x - floor(origin.x / step) * step
        while (x < size.width) {
            drawLine(grid, Offset(x, 0f), Offset(x, size.height), 1f)
            x += step
        }
        var y = origin.y - floor(origin.y / step) * step
        while (y < size.height) {
            drawLine(grid, Offset(0f, y), Offset(size.width, y), 1f)
            y += step
        }
    }
    if (origin.x in 0f..size.width) {
        drawLine(Color(0xFFB3564A), Offset(origin.x, 0f), Offset(origin.x, size.height), 1.4f)
    }
    if (origin.y in 0f..size.height) {
        drawLine(Color(0xFF5E9E52), Offset(0f, origin.y), Offset(size.width, origin.y), 1.4f)
    }
}

/** Curve tool action bar: undo/redo, selection, box, snap, confirm and cancel. */
@Composable
private fun CurveBar(state: EditorState, canvas: CanvasView) {
    if (state.activeTool != Tool.SHAPE_CURVE) return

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
            EditBarButton("↶", enabled = state.curve.canUndo) {
                state.undo()
                canvas.refreshCurvePreview()
            }
            EditBarButton("↷", enabled = state.curve.canRedo) {
                state.redo()
                canvas.refreshCurvePreview()
            }
            EditBarButton("Add", active = state.curve.addMode) {
                state.curve.toggleAddMode()
                state.notice = if (state.curve.addMode) {
                    "Add: tap the curve to insert a point on it, or tap empty canvas for a new anchor"
                } else {
                    null
                }
            }
            EditBarButton("All") { state.curve.selectAll() }
            EditBarButton("None") { state.curve.clearSelection() }
            EditBarButton("Del") {
                state.curve.deleteSelected()
                canvas.refreshCurvePreview()
            }
            EditBarButton("Box", active = state.curve.boxMode) { state.curve.toggleBoxMode() }
            EditBarButton("Snap", active = state.curve.snapToGrid) { state.curve.toggleSnap() }
            if (state.canCloseOpenStroke()) {
                EditBarButton("Close") {
                    state.closeOpenStroke()
                    canvas.refreshCurvePreview()
                }
            }
            EditBarButton("Done") {
                state.commitCurve()
                canvas.refreshCurvePreview()
            }
            EditBarButton("X") {
                state.cancelCurve()
                canvas.refreshCurvePreview()
            }
        }
    }
}

/** Compact action bar shown in Edit Mode, with Points / Strokes / Segments modes. */
@Composable
private fun EditPointBar(state: EditorState) {
    if (!state.editMode) return
    var resampleSpacing by remember { mutableStateOf(20f) }
    var smoothStrength by remember { mutableStateOf(0.5f) }
    val editing = state.editStrokeId != null
    val selectedStrokes = state.selectedStrokeIds.size
    val mode = state.editSelectMode
    val pickedPoints = state.editSelectedPoints.size
    val pickedSegments = state.editSelectedSegments.size
    val showClose = state.canCloseOpenStroke()
    // While point-editing, Weld stays tappable so an empty pick explains what
    // it needs; with whole-stroke selection it appears once two are selected.
    val showWeld = (editing && mode != EditSelectMode.STROKES) || selectedStrokes >= 2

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
            for (option in EditSelectMode.values()) {
                EditBarButton(
                    label = option.label,
                    active = mode == option,
                    onClick = { state.selectEditMode(option) },
                )
            }
            when (mode) {
                EditSelectMode.STROKES -> {
                    if (selectedStrokes > 0) {
                        EditBarButton("All", onClick = { state.selectAll() })
                        EditBarButton("None", onClick = { state.deselectAll() })
                        EditBarButton("Duplicate", onClick = { state.duplicateSelectedStrokes() })
                        EditBarButton(
                            label = "Flip H",
                            onClick = { state.flipSelectedStrokes(horizontal = true) },
                        )
                        EditBarButton(
                            label = "Flip V",
                            onClick = { state.flipSelectedStrokes(horizontal = false) },
                        )
                        EditBarButton(
                            label = "Mirror",
                            active = state.activeObject()?.mirror == true,
                            onClick = { state.toggleObjectMirror() },
                        )
                        EditBarButton("Apply T", onClick = { state.applyActiveObjectTransform() })
                        Text(
                            text = "$selectedStrokes",
                            fontSize = 10.sp,
                            color = Blender.textDim,
                            modifier = Modifier.padding(horizontal = 2.dp),
                        )
                    }
                }
                EditSelectMode.POINTS, EditSelectMode.SEGMENTS -> {
                    if (editing) {
                        if (mode == EditSelectMode.POINTS) {
                            EditBarButton(
                                label = if (state.editAddPointMode) "Add •" else "Add",
                                active = state.editAddPointMode,
                                onClick = { state.toggleAddPointMode() },
                            )
                            EditBarButton(
                                label = if (state.editProportional) "Prop •" else "Prop",
                                active = state.editProportional,
                                onClick = { state.toggleEditProportional() },
                            )
                        }
                        EditBarButton("All", onClick = { state.selectAllPoints() })
                        EditBarButton("None", onClick = { state.clearPointSelection() })
                        EditBarButton("Delete", onClick = { state.deleteSelectedPoints() })
                        EditBarButton("Resample", onClick = { state.resampleEditStroke(resampleSpacing) })
                        NumberField(
                            value = resampleSpacing,
                            onChange = { resampleSpacing = it },
                            modifier = Modifier.width(58.dp),
                            min = 1f,
                            max = 200f,
                            step = 1f,
                            decimals = 0,
                        )
                        EditBarButton("Smooth", onClick = { state.smoothSelectedPoints(smoothStrength) })
                        NumberField(
                            value = smoothStrength,
                            onChange = { smoothStrength = it },
                            modifier = Modifier.width(58.dp),
                            min = 0f,
                            max = 1f,
                            step = 0.05f,
                            decimals = 2,
                        )
                        Text(
                            text = if (mode == EditSelectMode.SEGMENTS) "$pickedSegments" else "$pickedPoints",
                            fontSize = 10.sp,
                            color = Blender.textDim,
                            modifier = Modifier.padding(horizontal = 2.dp),
                        )
                    } else if (selectedStrokes > 0) {
                        EditBarButton("All", onClick = { state.selectAll() })
                        EditBarButton("None", onClick = { state.deselectAll() })
                        EditBarButton("Delete", onClick = { state.deleteSelected() })
                        Text(
                            text = "$selectedStrokes stroke(s)",
                            fontSize = 10.sp,
                            color = Blender.textDim,
                            modifier = Modifier.padding(horizontal = 2.dp),
                        )
                    }
                }
            }
            if (showClose) {
                EditBarButton(
                    label = "Close",
                    onClick = { state.closeOpenStroke() },
                )
            }
            if (showWeld) {
                EditBarButton(
                    label = "Weld",
                    onClick = { state.weldSelection() },
                )
            }
            if (editing) {
                EditBarButton("Done", onClick = { state.clearPointEditSelection() })
            }
        }
    }
}

@Composable
private fun EditBarButton(
    label: String,
    active: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .height(22.dp)
            .background(
                when {
                    active -> Blender.accent
                    enabled -> Blender.headerLight
                    else -> Blender.headerLight.copy(alpha = 0.4f)
                },
                RoundedCornerShape(4.dp),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            color = if (enabled) Blender.text else Blender.textDim.copy(alpha = 0.5f),
        )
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
