package com.abhiproooo.cosmos.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.abhiproooo.cosmos.app.ProjectStore
import com.abhiproooo.cosmos.app.StoredProject
import com.abhiproooo.cosmos.app.formatSavedAt
import com.abhiproooo.cosmos.core.Document
import com.abhiproooo.cosmos.core.StrokeMode
import com.abhiproooo.cosmos.core.expandedPoints
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full-screen project browser. Each card previews the saved artwork using the
 * same stroke colours as the canvas, and offers Open, Rename and Delete.
 * Loading/parsing happens on an IO dispatcher so large projects do not stall
 * the Compose frame that opens the Gallery.
 */
@Composable
fun GalleryDialog(
    store: ProjectStore,
    currentProjectId: String?,
    dirty: Boolean,
    onOpen: (StoredProject) -> Unit,
    onDismiss: () -> Unit,
) {
    var items by remember { mutableStateOf<List<StoredProject>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var renameTarget by remember { mutableStateOf<StoredProject?>(null) }
    var pendingOpen by remember { mutableStateOf<StoredProject?>(null) }
    var pendingDelete by remember { mutableStateOf<StoredProject?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(refresh) {
        loaded = false
        items = withContext(Dispatchers.IO) { store.list() }
        loaded = true
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .background(Blender.panel, RoundedCornerShape(8.dp))
                    .border(1.dp, Blender.border, RoundedCornerShape(8.dp)),
            ) {
                Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(26.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Project Gallery",
                            fontSize = 15.sp,
                            color = Blender.text,
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = if (loaded) "${items.size} saved" else "Loading…",
                            fontSize = 10.sp,
                            color = Blender.textDim,
                        )
                        ChromeTextButton(
                            label = "Refresh",
                            height = 22.dp,
                            fontSize = 11.sp,
                            onClick = { refresh++ },
                        )
                        ChromeTextButton(
                            label = "Close",
                            height = 22.dp,
                            fontSize = 11.sp,
                            active = true,
                            onClick = onDismiss,
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        when {
                            !loaded -> GalleryMessage("Loading projects…")
                            items.isEmpty() -> GalleryMessage(
                                "No saved projects yet.\nFile → Save Project stores the current drawing here.",
                            )
                            else -> Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                for (rowItems in items.chunked(3)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        for (item in rowItems) {
                                            key(item.id) {
                                                ProjectCard(
                                                    item = item,
                                                    isCurrent = item.id == currentProjectId,
                                                    modifier = Modifier.weight(1f),
                                                    onOpen = {
                                                        if (dirty) {
                                                            pendingOpen = item
                                                        } else {
                                                            onOpen(item)
                                                        }
                                                    },
                                                    onRename = { renameTarget = item },
                                                    onDelete = { pendingDelete = item },
                                                )
                                            }
                                        }
                                        repeat(3 - rowItems.size) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                val openTarget = pendingOpen
                if (openTarget != null) {
                    ConfirmOverlay(
                        title = "Open \"${openTarget.project.name}\"?",
                        message = "The current project has unsaved changes. Opening this file discards them.",
                        confirmLabel = "Open",
                        onCancel = { pendingOpen = null },
                        onConfirm = {
                            pendingOpen = null
                            onOpen(openTarget)
                        },
                    )
                }
                val deleteTarget = pendingDelete
                if (deleteTarget != null) {
                    ConfirmOverlay(
                        title = "Delete \"${deleteTarget.project.name}\"?",
                        message = "This removes the saved project file from this device.",
                        confirmLabel = "Delete",
                        onCancel = { pendingDelete = null },
                        onConfirm = {
                            pendingDelete = null
                            scope.launch {
                                withContext(Dispatchers.IO) { store.delete(deleteTarget.id) }
                                refresh++
                            }
                        },
                    )
                }
            }
        }
    }

    val renaming = renameTarget
    if (renaming != null) {
        RenameDialog(
            title = "Rename Project",
            initial = renaming.project.name,
            confirmLabel = "Rename",
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                renameTarget = null
                scope.launch {
                    val renamed = withContext(Dispatchers.IO) {
                        val loadedProject = store.load(renaming.id)
                        if (loadedProject != null) {
                            val saved = store.save(newName, loadedProject.project.document, renaming.id)
                            saved.id
                        } else {
                            null
                        }
                    }
                    if (renamed != null) refresh++
                }
            },
        )
    }
}

@Composable
private fun GalleryMessage(text: String) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text = text, fontSize = 12.sp, color = Blender.textDim)
    }
}

@Composable
private fun ConfirmOverlay(
    title: String,
    message: String,
    confirmLabel: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(onClick = {}),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(310.dp)
                .background(Blender.popup, RoundedCornerShape(6.dp))
                .border(1.dp, Blender.border, RoundedCornerShape(6.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = title, fontSize = 13.sp, color = Blender.text)
            Text(text = message, fontSize = 11.sp, color = Blender.textDim)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                ChromeTextButton("Cancel", height = 24.dp, fontSize = 11.sp, onClick = onCancel)
                ChromeTextButton(
                    confirmLabel,
                    height = 24.dp,
                    fontSize = 11.sp,
                    active = true,
                    onClick = onConfirm,
                )
            }
        }
    }
}

@Composable
private fun ProjectCard(
    item: StoredProject,
    isCurrent: Boolean,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val document = item.project.document
    val thumbnail = remember(item.id, item.project.savedAt) { buildThumbnail(document) }
    val materialCount = document.materials.size
    val layerCount = document.layers.size
    val strokes = remember(item.id, item.project.savedAt) { document.strokeCount() }

    Column(
        modifier = modifier
            .height(198.dp)
            .background(Blender.header, RoundedCornerShape(5.dp))
            .border(
                width = if (isCurrent) 1.5.dp else 1.dp,
                color = if (isCurrent) Blender.accentLight else Blender.line,
                shape = RoundedCornerShape(5.dp),
            )
            .padding(6.dp),
    ) {
        ProjectThumbnail(
            data = thumbnail,
            modifier = Modifier.fillMaxWidth().height(98.dp),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = item.project.name,
            fontSize = 12.sp,
            color = Blender.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "$layerCount layers · $materialCount materials · $strokes strokes",
            fontSize = 9.sp,
            color = Blender.textDim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = formatSavedAt(item.project.savedAt) + if (isCurrent) " · Current" else "",
            fontSize = 9.sp,
            color = if (isCurrent) Blender.accentLight else Blender.textFaint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.weight(1f))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChromeTextButton(
                label = "Open",
                modifier = Modifier.weight(1f),
                active = true,
                height = 20.dp,
                fontSize = 10.sp,
                onClick = onOpen,
            )
            ChromeTextButton(
                label = "Rename",
                height = 20.dp,
                fontSize = 10.sp,
                onClick = onRename,
            )
            ChromeTextButton(
                label = "Del",
                height = 20.dp,
                fontSize = 10.sp,
                onClick = onDelete,
            )
        }
    }
}

// ------------------------------------------------------- vector thumbnail

private data class ThumbStroke(
    val points: List<Pair<Float, Float>>,
    val strokeColor: Color?,
    val fillColor: Color?,
    val closed: Boolean,
)

private data class ThumbnailData(
    val strokes: List<ThumbStroke>,
    val minX: Float,
    val minY: Float,
    val maxX: Float,
    val maxY: Float,
)

/**
 * Builds a lightweight vector preview from the document's visible strokes.
 * Only the current drawing of each layer is sampled, at most 300 strokes and
 * about 160 points per stroke, so the Gallery stays responsive on phones.
 */
private fun buildThumbnail(document: Document): ThumbnailData? {
    val out = ArrayList<ThumbStroke>()
    var minX = Float.MAX_VALUE
    var minY = Float.MAX_VALUE
    var maxX = -Float.MAX_VALUE
    var maxY = -Float.MAX_VALUE

    layers@ for (layer in document.layers) {
        if (layer.isReference || !document.isLayerVisible(layer)) continue
        for (stroke in layer.drawingAt(1)) {
            if (out.size >= 300) break@layers
            val material = document.material(stroke.materialId) ?: continue
            if (!material.visible) continue

            val expanded = stroke.expandedPoints()
            if (expanded.size < 2) continue
            val step = maxOf(1, expanded.size / 160)
            val points = ArrayList<Pair<Float, Float>>()
            var index = 0
            while (index < expanded.size) {
                val p = expanded[index].position
                points.add(p.x to p.y)
                if (p.x < minX) minX = p.x
                if (p.y < minY) minY = p.y
                if (p.x > maxX) maxX = p.x
                if (p.y > maxY) maxY = p.y
                index += step
            }
            if (points.size < 2) continue
            val fill = if (material.fillEnabled && !stroke.outlineOnly &&
                (stroke.closed || stroke.fillOnly) && stroke.mode != StrokeMode.STROKE
            ) {
                Color(material.fillColorArgb)
            } else {
                null
            }
            val outline = if (material.strokeEnabled && !stroke.fillOnly &&
                stroke.mode != StrokeMode.FILL
            ) {
                Color(material.strokeColorArgb)
            } else {
                null
            }
            if (fill == null && outline == null) continue
            out.add(ThumbStroke(points, outline, fill, stroke.closed))
        }
    }
    if (out.isEmpty()) return null
    return ThumbnailData(out, minX, minY, maxX, maxY)
}

@Composable
private fun ProjectThumbnail(data: ThumbnailData?, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .background(Blender.window, RoundedCornerShape(3.dp))
            .border(1.dp, Blender.line, RoundedCornerShape(3.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (data == null) {
            Text(text = "Empty project", fontSize = 9.sp, color = Blender.textFaint)
            return@Box
        }
        Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
            val boundsW = (data.maxX - data.minX).coerceAtLeast(1f)
            val boundsH = (data.maxY - data.minY).coerceAtLeast(1f)
            val scale = minOf(size.width / boundsW, size.height / boundsH)
            val offX = (size.width - boundsW * scale) * 0.5f - data.minX * scale
            val offY = (size.height - boundsH * scale) * 0.5f - data.minY * scale

            for (item in data.strokes) {
                val path = Path()
                val first = item.points[0]
                path.moveTo(offX + first.first * scale, offY + first.second * scale)
                for (i in 1 until item.points.size) {
                    val p = item.points[i]
                    path.lineTo(offX + p.first * scale, offY + p.second * scale)
                }
                if (item.closed) path.close()
                item.fillColor?.let { drawPath(path, color = it) }
                item.strokeColor?.let { color ->
                    drawPath(
                        path = path,
                        color = color,
                        style = Stroke(
                            width = 1.3.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                }
            }
        }
    }
}
