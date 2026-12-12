package com.abhiproooo.cosmos.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.abhiproooo.cosmos.core.Document
import com.abhiproooo.cosmos.core.FlipMode
import com.abhiproooo.cosmos.core.InterpolationSettings
import com.abhiproooo.cosmos.core.Layer
import com.abhiproooo.cosmos.core.Material
import com.abhiproooo.cosmos.core.OpacityKey
import com.abhiproooo.cosmos.core.Polygons
import com.abhiproooo.cosmos.core.RegionFill
import com.abhiproooo.cosmos.core.Stroke
import com.abhiproooo.cosmos.core.StrokePoint
import com.abhiproooo.cosmos.core.Vec2
import com.abhiproooo.cosmos.core.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Holds the document plus editor state (active tool, material, frame, panels).
 *
 * [revision] is bumped on every document change so Compose can observe the
 * otherwise immutable document without diffing it.
 */
class EditorState {

    var document by mutableStateOf(Document())
        private set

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

    var activeBrushName by mutableStateOf("Pencil")
        private set

    /** Stroke width in world units (px at zoom 1). */
    var brushSize by mutableFloatStateOf(6f)

    /** 0..1 alpha multiplier for new strokes. */
    var brushStrength by mutableFloatStateOf(1f)

    var pressureEnabled by mutableStateOf(true)

    var selectedStrokeIds by mutableStateOf<Set<Long>>(emptySet())
        private set

    var currentFrame by mutableIntStateOf(1)

    var startFrame by mutableIntStateOf(1)
    var endFrame by mutableIntStateOf(250)
    var playing by mutableStateOf(false)

    var propertiesTab by mutableStateOf(PropertiesTab.LAYER)
    var propertiesVisible by mutableStateOf(true)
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

    /** Carver: restrict carving to the active layer, like the tool's Active Layer option. */
    var carverActiveLayerOnly by mutableStateOf(true)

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

    /** What the viewport and renderer should show right now. */
    val displayDocument: Document get() = previewDocument ?: document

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

    /** The stroke currently being point-edited (vector edit mode). */
    var editStrokeId by mutableStateOf<Long?>(null)
        private set

    /** The point index within [editStrokeId] being dragged. */
    var editPointIndex by mutableStateOf<Int?>(null)
        private set

    private var pointEditBase: Document? = null
    private var editOrigin: Vec2? = null

    /** Starts editing point [pointIndex] of stroke [strokeId] at [origin]. */
    fun beginPointEdit(strokeId: Long, pointIndex: Int, origin: Vec2): Boolean {
        val layer = activeLayer() ?: return false
        if (layer.locked) {
            notice = "Layer is locked"
            return false
        }
        val stroke = strokesOf(layer).firstOrNull { it.id == strokeId } ?: return false
        if (pointIndex < 0 || pointIndex >= stroke.points.size) return false
        editStrokeId = strokeId
        editPointIndex = pointIndex
        editOrigin = origin
        pointEditBase = document
        return true
    }

    /** Drags the currently edited point to [world] (live preview, one undo step on end). */
    fun dragEditPoint(world: Vec2) {
        val strokeId = editStrokeId ?: return
        val pointIndex = editPointIndex ?: return
        val origin = editOrigin ?: return
        val dx = world.x - origin.x
        val dy = world.y - origin.y
        if (abs(dx) < 1e-4f && abs(dy) < 1e-4f) return

        val layer = activeLayer() ?: return
        val strokes = strokesOf(layer)
        val index = strokes.indexOfFirst { it.id == strokeId }
        if (index < 0) return

        val stroke = strokes[index]
        val newPoints = stroke.points.toMutableList()
        val p = newPoints[pointIndex]
        newPoints[pointIndex] = p.copy(
            position = Vec3(p.position.x + dx, p.position.y + dy, p.position.z),
        )

        document = pointEditBase!!.updateLayer(layer.id) { l ->
            val updated = l.strokes.toMutableList()
            updated[index] = stroke.copy(points = newPoints)
            l.copy(strokes = updated)
        }
        revision++
    }

    /** Ends point editing and pushes one undo step. */
    fun endPointEdit() {
        val base = pointEditBase ?: return
        editStrokeId = null
        editPointIndex = null
        editOrigin = null
        pointEditBase = null
        if (document !== base) pushUndo(base)
    }

    /** Cancels point editing without saving. */
    fun cancelPointEdit() {
        val base = pointEditBase
        editStrokeId = null
        editPointIndex = null
        editOrigin = null
        pointEditBase = null
        if (base != null) document = base
        revision++
    }

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    val brushes: List<Pair<String, Float>> = listOf(
        "Pencil" to 6f,
        "Ink" to 3f,
        "Marker" to 14f,
    )

    fun activeLayer(): Layer? =
        document.layer(activeLayerId) ?: document.activeLayer

    fun activeMaterial(): Material? =
        document.material(activeMaterialId) ?: document.materials.firstOrNull()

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
        val previous = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(document)
        document = previous
        revision++
        ensureValidRefs()
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(document)
        document = next
        revision++
        ensureValidRefs()
    }

    // ---------------------------------------------------------------- tools

    fun selectTool(tool: Tool) {
        if (interpolating) cancelInterpolation()
        when {
            tool.isSelect -> activeSelectTool = tool
            tool.isShape -> activeShapeTool = tool
        }
        activeTool = tool
        editMode = tool.isSelect
        selectedStrokeIds = emptySet()
        notice = when (tool) {
            Tool.SHAPE_POLYLINE -> "Tap points · tap the first point to close · double-tap to finish"
            Tool.SHAPE_ARC -> "Drag from one end of the arc to the other"
            Tool.SELECT_TWEAK -> "Tap a stroke to select · drag to move it"
            Tool.SELECT_BOX -> "Drag a box around strokes"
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
        mutate { Document() }
        activeLayerId = 1L
        activeMaterialId = 1L
        selectedStrokeIds = emptySet()
        currentFrame = 1
        playing = false
        notice = "New document"
    }

    fun activateGroupFace(tool: Tool) {
        activeTool = tool
        selectedStrokeIds = emptySet()
    }

    fun setBrush(name: String) {
        activeBrushName = name
        brushSize = brushes.firstOrNull { it.first == name }?.second ?: brushSize
    }

    fun cycleBrush() {
        val names = brushes.map { it.first }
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

    /** New strokes inherit the active material's colour and pressure settings. */
    fun strokeSettings(): com.abhiproooo.cosmos.core.StrokeSettings {
        val material = activeMaterial()
        val alpha = brushStrength.coerceIn(0f, 1f)
        return com.abhiproooo.cosmos.core.StrokeSettings(
            width = brushSize,
            colorArgb = material?.strokeColorArgb ?: 0xFF141414.toInt(),
            minPressureScale = if (pressureEnabled) 0.2f else 1f,
            opacity = alpha,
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

    // --------------------------------------------------------------- strokes

    fun addStroke(stroke: Stroke) {
        val layer = activeLayer() ?: return
        if (layer.locked) {
            notice = "Layer is locked"
            return
        }
        if (document.material(stroke.materialId)?.locked == true) {
            notice = "Material is locked"
            return
        }
        mutate { it.addStroke(stroke, layer.id, currentFrame) }
    }

    fun clearActiveLayer() {
        val layer = activeLayer() ?: return
        if (layer.locked) {
            notice = "Layer is locked"
            return
        }
        mutate { it.clearLayer(layer.id, currentFrame) }
        selectedStrokeIds = emptySet()
    }

    fun deleteSelected() {
        val layer = activeLayer() ?: return
        if (selectedStrokeIds.isEmpty()) return
        if (layer.locked) {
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
        mutate { it.removeStrokes(ids, layer.id, currentFrame) }
        selectedStrokeIds = emptySet()
        notice = "Deleted ${ids.size} stroke(s)"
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
        if (layer.locked) {
            notice = "Layer is locked"
            return
        }
        var changed = false
        val rebuilt = ArrayList<Stroke>(strokesOf(layer).size)

        fun emitRun(source: Stroke, run: List<StrokePoint>) {
            if (run.size >= 2) {
                rebuilt.add(source.copy(id = newStrokeId(), points = run, closed = false))
            }
        }

        for (stroke in strokesOf(layer)) {
            val material = document.material(stroke.materialId)
            if (material?.locked == true) {
                rebuilt.add(stroke)
                continue
            }
            val keep = stroke.points.map { p ->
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
            for (i in stroke.points.indices) {
                if (keep[i]) {
                    run.add(stroke.points[i])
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
     * Fill tool. A tap inside a single closed stroke reuses that outline; a tap
     * inside a region bounded by several strokes rasterises the visible
     * boundary and traces the enclosed region (Blender's pixel solver idea).
     */
    fun fillAt(world: Vec2): Boolean {
        val layer = activeLayer() ?: return false
        if (layer.locked) {
            notice = "Layer is locked"
            return false
        }
        val material = activeMaterial() ?: return false
        if (material.locked) {
            notice = "Material is locked"
            return false
        }
        val drawing = strokesOf(layer)
        val fillSettings = com.abhiproooo.cosmos.core.StrokeSettings(
            width = 0f,
            colorArgb = material.fillColorArgb,
        )

        val boundary = drawing.asReversed().firstOrNull { stroke ->
            !stroke.fillOnly && stroke.closed && stroke.points.size >= 3 &&
                containsPoint(stroke.points, world)
        }

        val fill: Stroke
        val insertAt: Int
        if (boundary != null) {
            val z = boundary.points.firstOrNull()?.position?.z ?: 0f
            fill = Stroke(
                id = newStrokeId(),
                points = boundary.points.map { p ->
                    StrokePoint(Vec3(p.position.x, p.position.y, z), p.pressure)
                },
                settings = fillSettings,
                materialId = material.id,
                closed = true,
                fillOnly = true,
            )
            insertAt = drawing.indexOf(boundary).coerceAtLeast(0)
        } else {
            val regions = RegionFill.findRegions(
                strokes = drawing.filterNot { it.fillOnly },
                seed = world,
                precision = 256,
            )
            val region = regions.firstOrNull { it.outer.size >= 3 && !it.touchesBorder }
            if (region == null) {
                notice = "No closed region under cursor"
                return false
            }
            val z = drawing.firstOrNull()?.points?.firstOrNull()?.position?.z ?: 0f
            fill = Stroke(
                id = newStrokeId(),
                points = region.outer.map { StrokePoint(Vec3(it.x, it.y, z), 1f) },
                settings = fillSettings,
                materialId = material.id,
                closed = true,
                fillOnly = true,
                holes = region.holes.map { hole ->
                    hole.map { StrokePoint(Vec3(it.x, it.y, z), 1f) }
                },
            )
            insertAt = 0
        }

        if (drawing.any { it.fillOnly && it.points == fill.points && it.holes == fill.holes }) {
            notice = "Region already filled"
            return false
        }

        mutate { doc ->
            doc.editDrawing(layer.id, currentFrame) { strokes ->
                val list = strokes.toMutableList()
                if (list.none { it.id == fill.id }) {
                    list.add(insertAt.coerceIn(0, list.size), fill)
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
            stroke.points.any { p ->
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

    fun selectInBox(a: Vec2, b: Vec2): Set<Long> {
        val layer = activeLayer() ?: return emptySet()
        val minX = minOf(a.x, b.x)
        val maxX = maxOf(a.x, b.x)
        val minY = minOf(a.y, b.y)
        val maxY = maxOf(a.y, b.y)
        val ids = strokesOf(layer).filter { stroke ->
            stroke.points.any { it.position.x in minX..maxX && it.position.y in minY..maxY }
        }.map { it.id }.toSet()
        selectedStrokeIds = ids
        notice = "${ids.size} stroke(s) selected"
        return ids
    }

    fun selectInCircle(center: Vec2, radius: Float): Set<Long> {
        val layer = activeLayer() ?: return emptySet()
        val ids = strokesOf(layer).filter { stroke ->
            stroke.points.any { p ->
                val dx = p.position.x - center.x
                val dy = p.position.y - center.y
                dx * dx + dy * dy <= radius * radius
            }
        }.map { it.id }.toSet()
        selectedStrokeIds = ids
        notice = "${ids.size} stroke(s) selected"
        return ids
    }

    fun selectInPolygon(polygon: List<Vec2>): Set<Long> {
        val layer = activeLayer() ?: return emptySet()
        if (polygon.size < 3) return emptySet()
        val ids = strokesOf(layer).filter { stroke ->
            stroke.points.any { p -> pointInPolygon(polygon, p.position.x, p.position.y) }
        }.map { it.id }.toSet()
        selectedStrokeIds = ids
        notice = "${ids.size} stroke(s) selected"
        return ids
    }

    /** Finds the nearest point on any stroke near [world] within [radius]. Returns (strokeId, pointIndex). */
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

    fun selectTweakAt(world: Vec2, radius: Float) {
        val layer = activeLayer() ?: return
        var best: Long? = null
        var bestDist = radius * radius
        for (stroke in strokesOf(layer).asReversed()) {
            for (p in stroke.points) {
                val dx = p.position.x - world.x
                val dy = p.position.y - world.y
                val d = dx * dx + dy * dy
                if (d <= bestDist) {
                    bestDist = d
                    best = stroke.id
                }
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
        if (layer.locked) {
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
        if (document !== base) pushUndo(base)
    }

    // ------------------------------------------------------- trim / carver

    /** Trim: deletes points inside the lasso, snapping both cuts to crossings. */
    fun trimAt(lasso: List<Vec2>) {
        val layer = activeLayer() ?: return
        if (layer.locked) {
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
        ).map { s -> s.copy(id = newStrokeId()) }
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
            document.layers.filter { it.visible && !it.locked }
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
            ).map { s -> s.copy(id = newStrokeId()) }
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
            document.layers.filter { it.visible }
        } else {
            listOfNotNull(activeLayer())
        }

        val plans = ArrayList<InterpolationPlan>()
        for (layer in candidates) {
            if (layer.locked) continue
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
        if (layer.locked) {
            notice = "Layer is locked"
            return
        }
        mutate { it.insertDrawingKey(layer.id, currentFrame) }
        notice = "Drawing key at frame $currentFrame"
    }

    fun deleteDrawingKey() {
        val layer = activeLayer() ?: return
        if (layer.locked) {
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
        val live = document.layers.flatMap { strokesOf(it) }.map { it.id }.toSet()
        selectedStrokeIds = selectedStrokeIds.intersect(live)
    }

    companion object {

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

        /** Builds an arc bulging above the chord from [a] to [b]. */
        fun arcPoints(a: Vec2, b: Vec2, segments: Int = 32): List<Vec3> {
            val dx = b.x - a.x
            val dy = b.y - a.y
            val length = sqrt(dx * dx + dy * dy)
            if (length < 1e-4f) return listOf(Vec3(a.x, a.y, 0f))
            val nx = -dy / length
            val ny = dx / length
            val bulge = length * 0.28f
            val cx = (a.x + b.x) * 0.5f + nx * bulge
            val cy = (a.y + b.y) * 0.5f + ny * bulge
            // Quadratic Bezier through the control point, sampled uniformly.
            return (0..segments).map { i ->
                val t = i.toFloat() / segments
                val u = 1f - t
                Vec3(
                    u * u * a.x + 2f * u * t * cx + t * t * b.x,
                    u * u * a.y + 2f * u * t * cy + t * t * b.y,
                    0f,
                )
            }
        }

        fun distance(a: Vec3, b: Vec2): Float =
            abs(sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y)))
    }
}
