package com.abhiproooo.cosmos.app.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abhiproooo.cosmos.app.EditorState
import com.abhiproooo.cosmos.app.Tool

/**
 * Collapsed timeline / expanded dope sheet, one persisted panel with a drag
 * splitter. Frame scrubbing is direct manipulation, not a slider widget.
 */
@Composable
fun TimelinePanel(state: EditorState, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    var locked by remember { mutableStateOf(false) }
    val expanded = state.timelineHeightDp > 80f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(state.timelineHeightDp.dp)
            .background(Blender.panel),
    ) {
        // Left-edge drag handle for resizing timeline height.
        Box(
            modifier = Modifier
                .width(7.dp)
                .fillMaxHeight()
                .background(Blender.window)
                .pointerInput(Unit) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        state.timelineHeightDp =
                            (state.timelineHeightDp - drag.y / density.density).coerceIn(30f, 300f)
                    }
                },
        ) {
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .height(46.dp)
                    .background(Blender.line, RoundedCornerShape(1.dp))
                    .align(Alignment.Center),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .background(Blender.window)
                .pointerInput(Unit) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        state.timelineHeightDp =
                            (state.timelineHeightDp - drag.y / density.density).coerceIn(30f, 300f)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .width(46.dp)
                    .height(2.dp)
                    .background(Blender.line, RoundedCornerShape(1.dp)),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Box(
                modifier = Modifier.size(22.dp).clickable {
                    state.timelineHeightDp = if (expanded) 34f else 172f
                },
                contentAlignment = Alignment.Center,
            ) {
                CosmosIcon(
                    glyph = if (expanded) Glyph.CHEVRON_DOWN else Glyph.CHEVRON_UP,
                    modifier = Modifier.size(11.dp),
                    tint = Blender.textDim,
                )
            }
            CosmosIcon(Glyph.KEYFRAME, modifier = Modifier.size(13.dp), tint = Blender.textDim)
            Text(text = "Dope Sheet", fontSize = 11.sp, color = Blender.textDim)

            Spacer(modifier = Modifier.width(4.dp))
            TimelineIcon(Glyph.PLUS) { state.insertDrawingKey() }
            TimelineIcon(Glyph.MINUS) { state.deleteDrawingKey() }

            Spacer(modifier = Modifier.width(4.dp))
            TimelineIcon(Glyph.CHEVRON_LEFT) { state.stepFrame(-1) }
            NumberField(
                value = state.currentFrame.toFloat(),
                onChange = { state.goToFrame(it.toInt()) },
                modifier = Modifier.width(74.dp),
                min = state.startFrame.toFloat(),
                max = state.endFrame.toFloat(),
                step = 1f,
                decimals = 0,
            )
            TimelineIcon(Glyph.CHEVRON_RIGHT) { state.stepFrame(1) }
            TimelineIcon(if (state.playing) Glyph.PAUSE else Glyph.PLAY) { state.togglePlayback() }

            Spacer(modifier = Modifier.weight(1f))

            Text(text = "Start", fontSize = 10.sp, color = Blender.textFaint)
            NumberField(
                value = state.startFrame.toFloat(),
                onChange = {
                    state.startFrame = it.toInt().coerceAtLeast(1)
                    if (state.currentFrame < state.startFrame) state.currentFrame = state.startFrame
                },
                modifier = Modifier.width(64.dp),
                min = 1f,
                max = 2000f,
                step = 1f,
                decimals = 0,
            )
            Text(text = "End", fontSize = 10.sp, color = Blender.textFaint)
            NumberField(
                value = state.endFrame.toFloat(),
                onChange = {
                    state.endFrame = it.toInt().coerceAtLeast(state.startFrame + 1)
                    if (state.currentFrame > state.endFrame) state.currentFrame = state.endFrame
                },
                modifier = Modifier.width(64.dp),
                min = 2f,
                max = 4000f,
                step = 1f,
                decimals = 0,
            )
            TimelineIcon(if (locked) Glyph.LOCK else Glyph.UNLOCK) { locked = !locked }
        }

        if (expanded) {
            TimelineBody(state, locked)
        }
    }
}

@Composable
private fun TimelineBody(state: EditorState, locked: Boolean) {
    val density = LocalDensity.current
    val labelPx = with(density) { 9.sp.toPx() }
    val rulerHeight = with(density) { 20.dp.toPx() }
    val rowHeight = with(density) { 22.dp.toPx() }
    val layers = state.document.layers.asReversed()

    Row(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .width(132.dp)
                .fillMaxHeight()
                .background(Blender.header),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(text = "Summary", fontSize = 10.sp, color = Blender.textDim)
            }
            for (layer in layers.take(6)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(22.dp)
                        .background(
                            if (layer.id == state.activeLayerId) Blender.accent else Color.Transparent
                        )
                        .clickable { state.selectLayer(layer.id) }
                        .padding(horizontal = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CosmosIcon(
                        glyph = if (layer.visible) Glyph.EYE else Glyph.EYE_OFF,
                        modifier = Modifier.size(11.dp),
                        tint = if (layer.id == state.activeLayerId) Blender.accentText else Blender.textDim,
                    )
                    Text(
                        text = layer.name,
                        fontSize = 10.sp,
                        color = if (layer.id == state.activeLayerId) Blender.accentText else Blender.text,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    if (layer.drawings.isNotEmpty()) {
                        Text(
                            text = "${layer.drawings.size}",
                            fontSize = 9.sp,
                            color = if (layer.id == state.activeLayerId) Blender.accentText else Blender.textFaint,
                        )
                    }
                }
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
            val start = state.startFrame
            val end = state.endFrame
            val span = (end - start).coerceAtLeast(1)

            fun frameAt(x: Float, width: Float): Int =
                (start + ((x / width.coerceAtLeast(1f)) * span).toInt()).coerceIn(start, end)

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(start, end, locked) {
                        if (!locked) {
                            detectTapGestures { offset ->
                                state.goToFrame(frameAt(offset.x, size.width.toFloat()))
                            }
                        }
                    }
                    .pointerInput(start, end, locked) {
                        if (!locked) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                state.goToFrame(frameAt(change.position.x, size.width.toFloat()))
                            }
                        }
                    },
            ) {
                drawRect(Blender.window)
                drawRect(Blender.panel, topLeft = Offset(0f, 0f), size = Size(size.width, rulerHeight))

                val major = when {
                    span <= 60 -> 5
                    span <= 140 -> 10
                    span <= 320 -> 25
                    else -> 50
                }
                val minor = (major / 5).coerceAtLeast(1)
                val labelPaint = Paint().apply {
                    color = 0xFFA8A8A8.toInt()
                    textSize = labelPx
                    isAntiAlias = true
                }

                var f = start
                while (f <= end) {
                    val x = ((f - start).toFloat() / span) * size.width
                    val isMajor = (f - start) % major == 0
                    drawLine(
                        color = if (isMajor) Blender.line else Color(0xFF2E2E2E),
                        start = Offset(x, if (isMajor) 6.dp.toPx() else 12.dp.toPx()),
                        end = Offset(x, rulerHeight),
                        strokeWidth = 1f,
                    )
                    if (isMajor) {
                        drawContext.canvas.nativeCanvas.drawText(
                            f.toString(),
                            x + 3.dp.toPx(),
                            rulerHeight - 4.dp.toPx(),
                            labelPaint,
                        )
                    }
                    f += minor
                }

                // Summary row and each layer row.
                for (i in 0..layers.take(6).size) {
                    val y = rulerHeight + i * rowHeight
                    drawLine(
                        color = Color(0xFF2E2E2E),
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1f,
                    )
                }

                val keyPaint = Paint().apply { isAntiAlias = true }

                fun diamond(x: Float, y: Float, color: Color, sizePx: Float) {
                    val p = Path().apply {
                        moveTo(x, y - sizePx)
                        lineTo(x + sizePx, y)
                        lineTo(x, y + sizePx)
                        lineTo(x - sizePx, y)
                        close()
                    }
                    drawPath(p, color)
                }

                fun diamondOutline(x: Float, y: Float, color: Color, sizePx: Float) {
                    val p = Path().apply {
                        moveTo(x, y - sizePx)
                        lineTo(x + sizePx, y)
                        lineTo(x, y + sizePx)
                        lineTo(x - sizePx, y)
                        close()
                    }
                    drawPath(p, color, style = Stroke(width = 1.2.dp.toPx()))
                }

                // Summary: every drawing key (accent) and opacity key (warning).
                val drawingFrames = layers.flatMap { it.drawings.map { d -> d.frame } }.distinct()
                for (frame in drawingFrames) {
                    val x = ((frame - start).toFloat() / span) * size.width
                    diamond(x, rulerHeight + rowHeight * 0.5f, Blender.accentLight, 4.dp.toPx())
                }
                val opacityFrames = layers.flatMap { it.opacityKeys.map { k -> k.frame } }.distinct()
                for (frame in opacityFrames) {
                    val x = ((frame - start).toFloat() / span) * size.width
                    drawRect(
                        color = Blender.warning,
                        topLeft = Offset(x - 2.dp.toPx(), rulerHeight + rowHeight * 0.5f - 2.dp.toPx()),
                        size = Size(4.dp.toPx(), 4.dp.toPx()),
                    )
                }

                layers.take(6).forEachIndexed { index, layer ->
                    val y = rulerHeight + rowHeight * (index + 1) + rowHeight * 0.5f
                    for (key in layer.drawings) {
                        val x = ((key.frame - start).toFloat() / span) * size.width
                        val color = if (layer.id == state.activeLayerId) {
                            Blender.accentLight
                        } else {
                            Color(0xFFBDBDBD)
                        }
                        if (key.breakdown) {
                            diamondOutline(x, y, color, 4.dp.toPx())
                        } else {
                            diamond(x, y, color, 4.dp.toPx())
                        }
                    }
                    for (key in layer.opacityKeys) {
                        val x = ((key.frame - start).toFloat() / span) * size.width
                        drawRect(
                            color = Blender.warning.copy(alpha = 0.85f),
                            topLeft = Offset(x - 1.5.dp.toPx(), y + 4.dp.toPx()),
                            size = Size(3.dp.toPx(), 3.dp.toPx()),
                        )
                    }
                }

                val px = ((state.currentFrame - start).toFloat() / span) * size.width
                drawLine(
                    color = Blender.accentLight,
                    start = Offset(px, 0f),
                    end = Offset(px, size.height),
                    strokeWidth = 1.5.dp.toPx(),
                )
                drawPath(
                    Path().apply {
                        moveTo(px - 4.dp.toPx(), 0f)
                        lineTo(px + 4.dp.toPx(), 0f)
                        lineTo(px, 7.dp.toPx())
                        close()
                    },
                    Blender.accentLight,
                )

                if (locked) {
                    drawRect(Blender.window.copy(alpha = 0.35f))
                    drawContext.canvas.nativeCanvas.drawText(
                        "Timeline locked",
                        8.dp.toPx(),
                        rulerHeight + 18.dp.toPx(),
                        labelPaint,
                    )
                }
            }
        }
    }
}

@Composable
private fun TimelineIcon(glyph: Glyph, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(22.dp).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        CosmosIcon(glyph, modifier = Modifier.size(12.dp), tint = Blender.textDim)
    }
}
