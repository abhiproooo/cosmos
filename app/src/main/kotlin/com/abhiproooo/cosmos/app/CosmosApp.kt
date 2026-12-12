package com.abhiproooo.cosmos.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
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
import kotlinx.coroutines.delay

@Composable
fun CosmosApp(state: EditorState) {
    val context = LocalContext.current
    val canvasView = remember { CanvasView(context, state) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var showAbout by remember { mutableStateOf(false) }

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
        TopBar(state = state, canvas = { canvasView }, onAbout = { showAbout = true })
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
    val pointIndex = state.editPointIndex ?: return
    val layer = state.activeLayer() ?: return
    val stroke = state.strokesOf(layer).firstOrNull { it.id == strokeId } ?: return

    Canvas(modifier = Modifier.fillMaxSize()) {
        for (i in stroke.points.indices) {
            val p = stroke.points[i]
            val screen = worldToScreen(Vec2(p.position.x, p.position.y))
            val isEditing = i == pointIndex
            drawCircle(
                color = if (isEditing) Blender.warning else Blender.accentLight,
                center = Offset(screen.x, screen.y),
                radius = if (isEditing) 6.dp.toPx() else 4.dp.toPx(),
            )
            // Draw a small connecting line between points
            if (i < stroke.points.size - 1) {
                val next = stroke.points[i + 1]
                val nextScreen = worldToScreen(Vec2(next.position.x, next.position.y))
                drawLine(
                    color = Blender.accentLight.copy(alpha = 0.5f),
                    start = Offset(screen.x, screen.y),
                    end = Offset(nextScreen.x, nextScreen.y),
                    strokeWidth = 1.5f,
                )
            }
        }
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
