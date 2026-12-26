package com.abhiproooo.cosmos.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abhiproooo.cosmos.app.EditorState
import com.abhiproooo.cosmos.app.PropertiesTab
import com.abhiproooo.cosmos.app.ShapeSnap
import com.abhiproooo.cosmos.app.Tool
import com.abhiproooo.cosmos.core.CurveFill
import com.abhiproooo.cosmos.core.CurveKind
import com.abhiproooo.cosmos.core.CurvePrimitive
import com.abhiproooo.cosmos.core.Document
import com.abhiproooo.cosmos.core.FlipMode
import com.abhiproooo.cosmos.core.HandleType
import com.abhiproooo.cosmos.core.Layer
import com.abhiproooo.cosmos.core.LayerBlendMode
import com.abhiproooo.cosmos.core.LayerCollection
import com.abhiproooo.cosmos.core.GpObject
import com.abhiproooo.cosmos.core.LineType
import com.abhiproooo.cosmos.core.Material
import com.abhiproooo.cosmos.core.MaterialBlend
import com.abhiproooo.cosmos.core.FillBoundary
import com.abhiproooo.cosmos.core.FillDirection
import com.abhiproooo.cosmos.core.FillLayers
import com.abhiproooo.cosmos.core.FillSolver
import com.abhiproooo.cosmos.core.FillStyle
import com.abhiproooo.cosmos.core.FillUnit
import com.abhiproooo.cosmos.core.GapClosureMode
import com.abhiproooo.cosmos.core.GradientStop
import com.abhiproooo.cosmos.core.GradientType
import com.abhiproooo.cosmos.core.LineAlignment
import com.abhiproooo.cosmos.core.LinePlacement
import com.abhiproooo.cosmos.core.StrokeSurfaceStyle
import com.abhiproooo.cosmos.core.StrokeRandomize
import com.abhiproooo.cosmos.core.FillMapping
import com.abhiproooo.cosmos.core.flippedGradientStops
import com.abhiproooo.cosmos.core.StrokeMode

@Composable
fun PropertiesPanel(
    state: EditorState,
    modifier: Modifier = Modifier,
    onPickTexture: (Boolean) -> Unit = {},
) {
    val density = LocalDensity.current

    Row(
        modifier = modifier
            .width(state.propertiesWidthDp.dp)
            .fillMaxHeight()
            .background(Blender.panel),
    ) {
        Box(
            modifier = Modifier
                .width(7.dp)
                .fillMaxHeight()
                .background(Blender.window)
                .pointerInput(Unit) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        state.propertiesWidthDp =
                            (state.propertiesWidthDp - drag.x / density.density).coerceIn(200f, 420f)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .height(46.dp)
                    .background(Blender.line, RoundedCornerShape(1.dp)),
            )
        }

        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = state.propertiesTab.label,
                    fontSize = 12.sp,
                    color = Blender.text,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier.size(20.dp).clickable { state.propertiesVisible = false },
                    contentAlignment = Alignment.Center,
                ) {
                    CosmosIcon(Glyph.CHEVRON_RIGHT, modifier = Modifier.size(11.dp), tint = Blender.textDim)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                when (state.propertiesTab) {
                    PropertiesTab.OBJECT -> ObjectTab(state)
                    PropertiesTab.LAYER -> LayerTab(state)
                    PropertiesTab.MATERIAL -> MaterialTab(state, onPickTexture)
                    PropertiesTab.BRUSH -> BrushTab(state)
                    PropertiesTab.TOOL -> ToolTab(state)
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }

        Column(
            modifier = Modifier
                .width(32.dp)
                .fillMaxHeight()
                .background(Blender.window),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.height(4.dp))
            PropertyTabButton(Glyph.OBJECT, state.propertiesTab == PropertiesTab.OBJECT) {
                state.propertiesTab = PropertiesTab.OBJECT
            }
            PropertyTabButton(Glyph.LAYER, state.propertiesTab == PropertiesTab.LAYER) {
                state.propertiesTab = PropertiesTab.LAYER
            }
            PropertyTabButton(Glyph.MATERIAL, state.propertiesTab == PropertiesTab.MATERIAL) {
                state.propertiesTab = PropertiesTab.MATERIAL
            }
            PropertyTabButton(Glyph.SETTINGS, state.propertiesTab == PropertiesTab.BRUSH) {
                state.propertiesTab = PropertiesTab.BRUSH
            }
            PropertyTabButton(Glyph.TRIM, state.propertiesTab == PropertiesTab.TOOL) {
                state.propertiesTab = PropertiesTab.TOOL
            }
        }
    }
}

@Composable
private fun PropertyTabButton(glyph: Glyph, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .padding(vertical = 2.dp)
            .size(28.dp)
            .background(if (active) Blender.accent else Color.Transparent, RoundedCornerShape(4.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        CosmosIcon(
            glyph = glyph,
            modifier = Modifier.size(16.dp),
            tint = if (active) Blender.accentText else Blender.textDim,
        )
    }
}

@Composable
private fun ObjectTab(state: EditorState) {
    var renameTarget by remember { mutableStateOf<RenameTarget?>(null) }
    val activeObject = state.activeObject()

    SectionHeader("Objects")
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        SmallAction("New Object") { state.addObject() }
        SmallAction("Delete") { state.removeActiveObject() }
        SmallAction("Up") { state.moveActiveObject(1) }
        SmallAction("Down") { state.moveActiveObject(-1) }
    }
    Spacer(modifier = Modifier.height(4.dp))

    for (row in buildObjectOutlinerRows(state)) {
        when (row) {
            is OutlinerRow.Collection -> {
                val collection = row.collection
                CollectionRow(
                    name = collection.name,
                    count = state.document.objectCountInCollection(collection.id),
                    collapsed = state.isCollapsed(collection.id),
                    visible = collection.visible,
                    locked = collection.locked,
                    depth = row.depth,
                    onToggle = { state.toggleCollectionCollapsed(collection.id) },
                    onToggleVisible = { state.toggleCollectionVisible(collection.id) },
                    onToggleLocked = { state.toggleCollectionLocked(collection.id) },
                    onRename = {
                        renameTarget = RenameTarget(
                            "Rename Collection",
                            collection.name,
                        ) { state.renameCollection(collection.id, it) }
                    },
                    onDelete = { state.removeCollection(collection.id) },
                )
            }
            is OutlinerRow.ObjectItem -> {
                val obj = row.obj
                GpObjectRow(
                    name = obj.name,
                    count = obj.layers.size,
                    collapsed = state.isCollapsed(obj.id),
                    visible = obj.visible,
                    locked = obj.locked,
                    selected = obj.id == activeObject?.id,
                    multiSelected = state.isObjectSelected(obj.id),
                    depth = row.depth,
                    onSelect = { state.selectObject(obj.id) },
                    onToggleMultiSelect = { state.toggleObjectSelected(obj.id) },
                    onToggle = { state.toggleObjectCollapsed(obj.id) },
                    onToggleVisible = { state.toggleObjectVisible(obj.id) },
                    onToggleLocked = { state.toggleObjectLocked(obj.id) },
                    onRename = {
                        renameTarget = RenameTarget(
                            "Rename Object",
                            obj.name,
                        ) { state.renameObject(obj.id, it) }
                    },
                    onDelete = { state.removeObject(obj.id) },
                )
            }
            is OutlinerRow.LayerItem -> {
                val l = row.layer
                LayerRow(
                    state = state,
                    l = l,
                    depth = row.depth,
                    grouped = true,
                    onRename = {
                        renameTarget = RenameTarget("Rename Layer", l.name) {
                            state.renameLayer(l.id, it)
                        }
                    },
                )
            }
        }
    }

    Spacer(modifier = Modifier.height(4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        SmallAction("New Collection") { state.addCollection() }
        SmallAction("Child") { state.addCollection(state.activeCollection()?.id) }
        SmallAction("Del Collection") {
            state.activeCollection()?.let { state.removeCollection(it.id) }
        }
    }
    Text(
        text = "Collections hold objects and child collections. Tap an object or layer to select; the pencil renames it.",
        fontSize = 10.sp,
        color = Blender.textFaint,
        modifier = Modifier.padding(top = 2.dp),
    )

    if (activeObject != null) {
        Spacer(modifier = Modifier.height(8.dp))
        SectionHeader("Object · ${activeObject.name}")
        CheckRow("Visible", checked = activeObject.visible) {
            state.toggleObjectVisible(activeObject.id)
        }
        CheckRow("Locked", checked = activeObject.locked) {
            state.toggleObjectLocked(activeObject.id)
        }
        PropertyRow("Collection") {
            val collections = state.document.collections
            val activeCollection = state.activeCollection()
            val pathOf: (LayerCollection) -> String = { c ->
                state.document.collectionChain(c.id)
                    .joinToString(" / ") { it.name }
                    .ifEmpty { c.name }
            }
            ChoiceField(
                value = activeCollection?.let(pathOf) ?: "None",
                options = listOf("None") + collections.map(pathOf),
                onPick = { index ->
                    state.setActiveObjectCollection(
                        if (index == 0) null else collections.getOrNull(index - 1)?.id,
                    )
                },
            )
        }
        val bounds = state.objectBounds(activeObject.id)
        if (bounds == null) {
            Text(
                text = "Draw inside this object to enable object transforms.",
                fontSize = 10.sp,
                color = Blender.textFaint,
                modifier = Modifier.padding(top = 3.dp),
            )
        } else {
            PropertyRow("Position") {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    NumberField(
                        value = activeObject.location.x,
                        onChange = { state.moveActiveObjectTo(it, activeObject.location.y) },
                        modifier = Modifier.weight(1f),
                        min = -100000f,
                        max = 100000f,
                        step = 4f,
                        decimals = 0,
                    )
                    NumberField(
                        value = activeObject.location.y,
                        onChange = { state.moveActiveObjectTo(activeObject.location.x, it) },
                        modifier = Modifier.weight(1f),
                        min = -100000f,
                        max = 100000f,
                        step = 4f,
                        decimals = 0,
                    )
                }
            }
            PropertyRow("Scale") {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    NumberField(
                        value = activeObject.scale.x,
                        onChange = { state.setObjectScale(it, activeObject.scale.y) },
                        modifier = Modifier.weight(1f),
                        min = 0.01f,
                        max = 100f,
                        step = 0.1f,
                        decimals = 2,
                    )
                    NumberField(
                        value = activeObject.scale.y,
                        onChange = { state.setObjectScale(activeObject.scale.x, it) },
                        modifier = Modifier.weight(1f),
                        min = 0.01f,
                        max = 100f,
                        step = 0.1f,
                        decimals = 2,
                    )
                }
            }
            PropertyRow("Rotate") {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    NumberField(
                        value = activeObject.rotation,
                        onChange = { state.setObjectRotation(it) },
                        modifier = Modifier.weight(1f),
                        min = -3600f,
                        max = 3600f,
                        step = 15f,
                        decimals = 0,
                    )
                    SmallAction("90° Left") { state.rotateActiveObject(-90f) }
                    SmallAction("90° Right") { state.rotateActiveObject(90f) }
                }
            }
            PropertyRow("Flip") {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SmallAction("Horizontal") { state.flipActiveObject(horizontal = true) }
                    SmallAction("Vertical") { state.flipActiveObject(horizontal = false) }
                }
            }
            Text(
                text = "Position, size, rotate and flip act on every layer in this object together, like a Blender Grease Pencil object.",
                fontSize = 10.sp,
                color = Blender.textFaint,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
        if (activeObject.layers.isEmpty()) {
            Text(
                text = "This object has no layers. Open the Layer tab and tap New.",
                fontSize = 10.sp,
                color = Blender.textFaint,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }

    renameTarget?.let { target ->
        RenameDialog(
            title = target.title,
            initial = target.initial,
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                target.apply(name)
                renameTarget = null
            },
        )
    }
}

@Composable
private fun LayerTab(state: EditorState) {
    val obj = state.activeObject()
    var renameTarget by remember { mutableStateOf<RenameTarget?>(null) }

    SectionHeader(if (obj != null) "Layers · ${obj.name}" else "Layers")
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        SmallAction("New") { state.addLayer() }
        SmallAction("Delete") { state.removeActiveLayer() }
        SmallAction("Up") { state.moveActiveLayer(1) }
        SmallAction("Down") { state.moveActiveLayer(-1) }
    }
    Spacer(modifier = Modifier.height(4.dp))

    if (obj == null) {
        Text(
            text = "Create an object in the Object tab, then add layers here.",
            fontSize = 10.sp,
            color = Blender.textFaint,
        )
    } else {
        for (l in obj.layers.asReversed()) {
            LayerRow(
                state = state,
                l = l,
                depth = 0,
                grouped = false,
                onRename = {
                    renameTarget = RenameTarget("Rename Layer", l.name) {
                        state.renameLayer(l.id, it)
                    }
                },
            )
        }
        if (obj.layers.isEmpty()) {
            Text(
                text = "No layers in this object. Tap New to add one.",
                fontSize = 10.sp,
                color = Blender.textFaint,
                modifier = Modifier.padding(vertical = 3.dp),
            )
        }
    }

    val layer = state.activeLayer()
    val frame = state.currentFrame
    if (layer != null) {
        if (layer.isReference) {
            Spacer(modifier = Modifier.height(8.dp))
            SectionHeader("Reference Image")
            PropertyRow("Position") {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    NumberField(
                        value = layer.image?.x ?: 0f,
                        onChange = { v -> state.updateReference { it.copy(x = v) } },
                        modifier = Modifier.weight(1f),
                        min = -100000f,
                        max = 100000f,
                        step = 4f,
                        decimals = 0,
                    )
                    NumberField(
                        value = layer.image?.y ?: 0f,
                        onChange = { v -> state.updateReference { it.copy(y = v) } },
                        modifier = Modifier.weight(1f),
                        min = -100000f,
                        max = 100000f,
                        step = 4f,
                        decimals = 0,
                    )
                }
            }
            PropertyRow("Size") {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    NumberField(
                        value = layer.image?.width ?: 1f,
                        onChange = { v -> state.updateReference { it.copy(width = v.coerceAtLeast(1f)) } },
                        modifier = Modifier.weight(1f),
                        min = 1f,
                        max = 100000f,
                        step = 4f,
                        decimals = 0,
                    )
                    NumberField(
                        value = layer.image?.height ?: 1f,
                        onChange = { v -> state.updateReference { it.copy(height = v.coerceAtLeast(1f)) } },
                        modifier = Modifier.weight(1f),
                        min = 1f,
                        max = 100000f,
                        step = 4f,
                        decimals = 0,
                    )
                }
            }
            Text(
                text = "The reference is a locked tracing layer: it draws the image but never takes strokes.",
                fontSize = 10.sp,
                color = Blender.textFaint,
                modifier = Modifier.padding(top = 3.dp),
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        SectionHeader("Layer")
        PropertyRow("Opacity") {
            NumberField(
                value = layer.opacityAt(frame),
                onChange = { state.setActiveLayerOpacity(it) },
                modifier = Modifier.fillMaxWidth(),
                min = 0f,
                max = 1f,
                step = 0.05f,
                decimals = 3,
            )
        }
        PropertyRow("Lines") {
            NumberField(
                value = layer.lineOpacity,
                onChange = { state.setActiveLayerLineOpacity(it) },
                modifier = Modifier.fillMaxWidth(),
                min = 0f,
                max = 1f,
                step = 0.05f,
                decimals = 2,
            )
        }
        PropertyRow("Fills") {
            NumberField(
                value = layer.fillOpacity,
                onChange = { state.setActiveLayerFillOpacity(it) },
                modifier = Modifier.fillMaxWidth(),
                min = 0f,
                max = 1f,
                step = 0.05f,
                decimals = 2,
            )
        }
        PropertyRow("Blend") {
            ChoiceField(
                value = layer.blendMode.label,
                options = LayerBlendMode.values().map { it.label },
                onPick = { state.setActiveLayerBlend(LayerBlendMode.values()[it]) },
            )
        }

        val maskCandidates = state.document.objectLayersOf(layer).asReversed().filter {
            !it.isReference && it.id != layer.id
        }
        var addMaskOpen by remember { mutableStateOf(false) }
        Spacer(modifier = Modifier.height(8.dp))
        SectionHeader("Masks")
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 26.dp, max = 110.dp)
                .background(Blender.field, RoundedCornerShape(3.dp))
                .border(1.dp, Blender.border, RoundedCornerShape(3.dp))
                .padding(3.dp),
        ) {
            if (layer.masks.isEmpty()) {
                Text(
                    text = "No mask layers",
                    fontSize = 11.sp,
                    color = Blender.textFaint,
                    modifier = Modifier.padding(4.dp),
                )
            }
            for (entry in layer.masks) {
                val name = state.document.layer(entry.layerId)?.name ?: "Missing layer"
                Row(
                    modifier = Modifier.fillMaxWidth().height(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = name,
                        fontSize = 11.sp,
                        color = if (entry.enabled) Blender.text else Blender.textFaint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    MiniToggle("Inv", entry.invert) { state.toggleLayerMaskInvert(entry.layerId) }
                    MiniToggle(if (entry.enabled) "On" else "Off", entry.enabled) {
                        state.toggleLayerMaskEnabled(entry.layerId)
                    }
                    Box(modifier = Modifier.width(72.dp)) {
                        PropertyRow("Expand") {
                            NumberField(
                                value = entry.expansion,
                                onChange = { state.setLayerMaskExpansion(entry.layerId, it) },
                                modifier = Modifier.fillMaxWidth(),
                                min = -200f,
                                max = 200f,
                                step = 1f,
                                decimals = 0,
                            )
                        }
                    }
                    MiniToggle("×", active = false) { state.removeLayerMask(entry.layerId) }
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box {
                SmallAction("Add Mask") { addMaskOpen = true }
                CosmosDropdown(addMaskOpen, { addMaskOpen = false }, width = 160) {
                    if (maskCandidates.isEmpty()) {
                        MenuRow(label = "No layers available", enabled = false) {}
                    } else {
                        for (candidate in maskCandidates) {
                            MenuRow(
                                label = candidate.name,
                                checked = layer.masks.any { it.layerId == candidate.id },
                                onClick = {
                                    addMaskOpen = false
                                    state.addLayerMask(candidate.id)
                                },
                            )
                        }
                    }
                }
            }
            SmallAction("Clear") { state.clearActiveLayerMasks() }
        }

        Spacer(modifier = Modifier.height(8.dp))
        SectionHeader("Animation")
        Text(
            text = "${layer.drawings.size} drawing key(s) · frame $frame",
            fontSize = 10.sp,
            color = Blender.textDim,
            modifier = Modifier.padding(vertical = 2.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            SmallAction("Key Drawing") { state.insertDrawingKey() }
            SmallAction("Delete Key") { state.deleteDrawingKey() }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "${layer.opacityKeys.size} opacity key(s)",
            fontSize = 10.sp,
            color = Blender.textDim,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            SmallAction("Opacity Key") { state.insertKeyframe() }
            SmallAction("Del Opacity") { state.deleteKeyframe() }
        }

        Spacer(modifier = Modifier.height(8.dp))
        SectionHeader("Onion Skin")
        CheckRow(
            label = "Show Onion Skin",
            checked = state.onionSkinEnabled,
            onClick = { state.onionSkinEnabled = !state.onionSkinEnabled },
        )
        PropertyRow("Before") {
            NumberField(
                value = state.onionSkinBefore.toFloat(),
                onChange = { state.onionSkinBefore = it.toInt().coerceIn(0, 8) },
                modifier = Modifier.fillMaxWidth(),
                min = 0f,
                max = 8f,
                step = 1f,
                decimals = 0,
            )
        }
        PropertyRow("After") {
            NumberField(
                value = state.onionSkinAfter.toFloat(),
                onChange = { state.onionSkinAfter = it.toInt().coerceIn(0, 8) },
                modifier = Modifier.fillMaxWidth(),
                min = 0f,
                max = 8f,
                step = 1f,
                decimals = 0,
            )
        }
        PropertyRow("Opacity") {
            NumberField(
                value = state.onionSkinOpacity,
                onChange = { state.onionSkinOpacity = it },
                modifier = Modifier.fillMaxWidth(),
                min = 0.05f,
                max = 1f,
                step = 0.05f,
                decimals = 2,
            )
        }
        Text(
            text = "Ghosts of the previous and next drawing keys, red before and green after.",
            fontSize = 10.sp,
            color = Blender.textFaint,
            modifier = Modifier.padding(top = 2.dp),
        )
    }

    renameTarget?.let { target ->
        RenameDialog(
            title = target.title,
            initial = target.initial,
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                target.apply(name)
                renameTarget = null
            },
        )
    }
}

@Composable
private fun MaterialTab(state: EditorState, onPickTexture: (Boolean) -> Unit) {
    val material = state.activeMaterial()
    var renameTarget by remember { mutableStateOf<RenameTarget?>(null) }
    var addSlotOpen by remember { mutableStateOf(false) }
    var specialsOpen by remember { mutableStateOf(false) }

    // Blender's Material Properties: materials data-blocks list first, then the
    // Grease Pencil object's Material Slots, then Surface (Stroke / Fill) and
    // Settings. The panel is always drawn, even with zero materials, so New is
    // always reachable.
    MaterialPanel(title = "Materials") {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            SmallAction("New") { state.addMaterial() }
            if (material != null) {
                SmallAction("Duplicate") { state.duplicateActiveMaterial() }
                SmallAction("Delete") { state.removeActiveMaterial() }
                SmallAction("Up") { state.moveMaterial(-1) }
                SmallAction("Down") { state.moveMaterial(1) }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        if (material == null) {
            Text(
                text = "No materials yet. New creates a shared material data-block and adds it to the active object's slots.",
                fontSize = 10.sp,
                color = Blender.textFaint,
            )
        } else {
            for (m in state.document.materials) {
                MaterialRow(
                    name = m.name,
                    preview = if (m.strokeEnabled) m.strokeColorArgb else m.fillColorArgb,
                    selected = m.id == state.activeMaterialId,
                    visible = m.visible,
                    locked = m.locked,
                    strokeEnabled = m.strokeEnabled,
                    fillEnabled = m.fillEnabled,
                    onSelect = { state.setActiveMaterial(m.id) },
                    onToggleVisible = { state.setMaterialVisible(m.id, !m.visible) },
                    onToggleLock = { state.setMaterialLocked(m.id, !m.locked) },
                    onRename = {
                        renameTarget = RenameTarget("Rename Material", m.name) {
                            state.renameMaterial(m.id, it)
                        }
                    },
                )
            }
        }
        if (material != null) {
            Spacer(modifier = Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SmallAction("Assign to Selection") { state.assignActiveMaterialToSelected() }
            }
            Text(
                text = "Select strokes in Edit Mode, then assign this material to give them their own colour.",
                fontSize = 9.sp,
                color = Blender.textFaint,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }

    // ------------------------------------------------- Blender Material Slots
    val slots = state.activeMaterialSlots()
    val activeSlot = state.activeMaterialSlot()
    val objectName = state.activeMaterialObjectName().ifBlank { "No Object" }
    MaterialPanel(
        title = "Material Slots · $objectName",
        trailing = {
            SlotIconButton(
                glyph = Glyph.LOCK,
                enabled = slots.size > 1,
                tint = if (state.isActiveMaterialLockIsolated()) Blender.accentText else Blender.textDim,
                background = if (state.isActiveMaterialLockIsolated()) Blender.accent else Color.Transparent,
                onClick = { state.toggleMaterialLockIsolation() },
            )
            SlotIconButton(
                glyph = Glyph.EYE,
                enabled = slots.size > 1,
                tint = if (state.isActiveMaterialVisibilityIsolated()) Blender.accentText else Blender.textDim,
                background = if (state.isActiveMaterialVisibilityIsolated()) Blender.accent else Color.Transparent,
                onClick = { state.toggleMaterialVisibilityIsolation() },
            )
        },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Box {
                SlotIconButton(
                    glyph = Glyph.PLUS,
                    tint = Blender.text,
                    background = Blender.field,
                    onClick = { addSlotOpen = true },
                )
                CosmosDropdown(addSlotOpen, { addSlotOpen = false }, width = 220) {
                    MenuRow(label = "New Material", onClick = {
                        addSlotOpen = false
                        state.addMaterial()
                    })
                    if (state.document.materials.isNotEmpty()) MenuSeparator()
                    for (m in state.document.materials) {
                        val present = m.id in slots
                        MenuRow(
                            label = m.name,
                            preview = if (m.strokeEnabled) m.strokeColorArgb else m.fillColorArgb,
                            checked = present,
                            enabled = !present,
                            onClick = {
                                addSlotOpen = false
                                state.addActiveMaterialSlot(m.id)
                            },
                        )
                    }
                }
            }
            SlotIconButton(
                glyph = Glyph.MINUS,
                enabled = activeSlot >= 0,
                tint = Blender.text,
                background = Blender.field,
                onClick = { state.removeActiveSlot() },
            )
            SlotIconButton(
                glyph = Glyph.ARROW_UP,
                enabled = activeSlot > 0,
                tint = Blender.text,
                background = Blender.field,
                onClick = { state.moveActiveSlot(-1) },
            )
            SlotIconButton(
                glyph = Glyph.ARROW_DOWN,
                enabled = activeSlot >= 0 && activeSlot < slots.lastIndex,
                tint = Blender.text,
                background = Blender.field,
                onClick = { state.moveActiveSlot(1) },
            )
            Spacer(modifier = Modifier.weight(1f))
            Box {
                SmallAction("Specials") { specialsOpen = true }
                CosmosDropdown(specialsOpen, { specialsOpen = false }, width = 240) {
                    MenuRow("Show All", onClick = { specialsOpen = false; state.showAllMaterials() })
                    MenuRow("Hide Others", onClick = { specialsOpen = false; state.hideOtherMaterials() })
                    MenuSeparator()
                    MenuRow("Lock All", onClick = { specialsOpen = false; state.lockAllMaterials() })
                    MenuRow("Unlock All", onClick = { specialsOpen = false; state.unlockAllMaterials() })
                    MenuRow("Lock Unselected", onClick = { specialsOpen = false; state.lockUnselectedMaterials() })
                    MenuRow("Lock Unused", onClick = { specialsOpen = false; state.lockUnusedMaterials() })
                    MenuSeparator()
                    MenuRow(
                        label = "Copy Material to Selected",
                        onClick = { specialsOpen = false; state.copyActiveMaterialToSelected() },
                    )
                    MenuRow(
                        label = "Copy All Materials to Selected",
                        onClick = { specialsOpen = false; state.copyAllMaterialsToSelected() },
                    )
                    MenuSeparator()
                    MenuRow("Remove Unused Slots", onClick = { specialsOpen = false; state.removeUnusedMaterialSlots() })
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        if (slots.isEmpty()) {
            Text(
                text = "No slots on ${state.activeMaterialObjectName().ifBlank { "this object" }}. + adds a shared material to this object's palette; new strokes use the active slot.",
                fontSize = 10.sp,
                color = Blender.textFaint,
            )
        } else {
            for ((slotIndex, materialId) in slots.withIndex()) {
                val slotMaterial = state.activeSlotMaterial(slotIndex) ?: continue
                MaterialSlotRow(
                    material = slotMaterial,
                    selected = materialId == state.activeMaterialId && slotIndex == activeSlot,
                    onSelect = { state.selectMaterial(materialId) },
                    onToggleOnion = { state.setSlotShowInOnion(slotIndex, !slotMaterial.showInOnion) },
                    onToggleVisible = { state.setSlotVisible(slotIndex, !slotMaterial.visible) },
                    onToggleLock = { state.setSlotLocked(slotIndex, !slotMaterial.locked) },
                )
            }
            val effective = state.activeEffectiveMaterial()
            if (activeSlot >= 0 && effective != null) {
                PropertyRow("Slot Blend") {
                    ChoiceField(
                        value = effective.blend.name.lowercase().replaceFirstChar { it.uppercase() },
                        options = MaterialBlend.values().map { it.name.lowercase().replaceFirstChar { c -> c.uppercase() } },
                        onPick = { index ->
                            state.setSlotBlend(activeSlot, MaterialBlend.values()[index])
                        },
                    )
                }
            }
        }
        Text(
            text = "Slot eye/lock/ghost overrides apply only to ${state.activeMaterialObjectName().ifBlank { "this object" }}; shared material data stays untouched. Selected objects: ${state.selectedObjectIds.size}. Use the object checkbox in the Outliner to multi-select for Copy to Selected.",
            fontSize = 9.sp,
            color = Blender.textFaint,
            modifier = Modifier.padding(top = 3.dp),
        )
    }

    if (material == null) {
        Text(
            text = "Create a material above to edit its Stroke and Fill Surface.",
            fontSize = 10.sp,
            color = Blender.textFaint,
            modifier = Modifier.padding(horizontal = 2.dp, vertical = 4.dp),
        )
    } else {
        // -------------------------------------------------- Blender Surface
        MaterialPanel(title = "Surface") {
            MaterialPanel(
                title = "Stroke",
                checked = material.strokeEnabled,
                onToggle = { state.setActiveMaterialStrokeEnabled(!material.strokeEnabled) },
            ) {
                PropertyRow("Line Type") {
                    ChoiceField(
                        value = when (material.lineType) {
                            LineType.LINE -> "Line"
                            LineType.DOTS -> "Dots"
                            LineType.SQUARES -> "Squares"
                        },
                        options = listOf("Line", "Dots", "Squares"),
                        onPick = { index ->
                            state.updateActiveMaterial {
                                it.copy(lineType = LineType.values()[index])
                            }
                        },
                    )
                }
                if (material.lineType != LineType.LINE) {
                    PropertyRow("Placement") {
                        ChoiceField(
                            value = material.lineTypeParams.placement.label,
                            options = LinePlacement.values().map { it.label },
                            onPick = { index ->
                                state.updateActiveMaterial {
                                    it.copy(lineTypeParams = it.lineTypeParams.copy(placement = LinePlacement.values()[index]))
                                }
                            },
                        )
                    }
                    PropertyRow("Dot Size") {
                        NumberField(
                            value = material.lineTypeParams.dotSize,
                            onChange = { value ->
                                state.updateActiveMaterial {
                                    it.copy(lineTypeParams = it.lineTypeParams.withDotSize(value))
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            min = 0.1f,
                            max = 4f,
                            step = 0.05f,
                            decimals = 2,
                        )
                    }
                    if (material.lineTypeParams.placement == LinePlacement.RADIUS) {
                        PropertyRow("Spacing") {
                            NumberField(
                                value = material.lineTypeParams.spacing,
                                onChange = { value ->
                                    state.updateActiveMaterial {
                                        it.copy(lineTypeParams = it.lineTypeParams.withSpacing(value))
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                min = 0.5f,
                                max = 10f,
                                step = 0.1f,
                                decimals = 2,
                            )
                        }
                    } else if (material.lineTypeParams.placement == LinePlacement.COUNT) {
                        PropertyRow("Count") {
                            NumberField(
                                value = material.lineTypeParams.count.toFloat(),
                                onChange = { value ->
                                    state.updateActiveMaterial {
                                        it.copy(lineTypeParams = it.lineTypeParams.withCount(value.toInt()))
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                min = 1f,
                                max = 200f,
                                step = 1f,
                                decimals = 0,
                            )
                        }
                    } else {
                        PropertyRow("Density") {
                            NumberField(
                                value = material.lineTypeParams.density,
                                onChange = { value ->
                                    state.updateActiveMaterial {
                                        it.copy(lineTypeParams = it.lineTypeParams.withDensity(value))
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                min = 0.1f,
                                max = 200f,
                                step = 1f,
                                decimals = 1,
                            )
                        }
                    }
                    PropertyRow("Alignment") {
                        ChoiceField(
                            value = material.strokeAlignment.label,
                            options = LineAlignment.values().map { it.label },
                            onPick = { index ->
                                state.updateActiveMaterial {
                                    it.copy(strokeAlignment = LineAlignment.values()[index])
                                }
                            },
                        )
                    }
                    if (material.lineType == LineType.SQUARES) {
                        PropertyRow("Rotation") {
                            NumberField(
                                value = material.lineTypeParams.squareRotationDeg,
                                onChange = { value ->
                                    state.updateActiveMaterial {
                                        it.copy(lineTypeParams = it.lineTypeParams.withSquareRotationDeg(value))
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                min = -90f,
                                max = 90f,
                                step = 5f,
                                decimals = 0,
                                suffix = "°",
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                PropertyRow("Style") {
                    ChoiceField(
                        value = material.strokeStyle.label,
                        options = StrokeSurfaceStyle.values().map { it.label },
                        onPick = { index ->
                            state.updateActiveMaterial { it.copy(strokeStyle = StrokeSurfaceStyle.values()[index]) }
                        },
                    )
                }
                if (material.strokeStyle == StrokeSurfaceStyle.TEXTURE) {
                    TexturePathRow(
                        label = "Image",
                        path = material.strokeTexturePath,
                        onPick = { onPickTexture(false) },
                        onClear = { state.setStrokeTexture(null) },
                    )
                    PropertyRow("Blend") {
                        NumberField(
                            value = material.strokeTextureBlend,
                            onChange = { value ->
                                state.updateActiveMaterial { it.copy(strokeTextureBlend = value.coerceIn(0f, 1f)) }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            min = 0f,
                            max = 1f,
                            step = 0.05f,
                            decimals = 2,
                        )
                    }
                    PropertyRow("UV Factor") {
                        NumberField(
                            value = material.strokeUvFactor,
                            onChange = { value ->
                                state.updateActiveMaterial { it.copy(strokeUvFactor = value.coerceIn(0.01f, 20f)) }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            min = 0.01f,
                            max = 20f,
                            step = 0.1f,
                            decimals = 2,
                        )
                    }
                }
                ColorField(
                    label = "Base Color",
                    color = material.strokeColorArgb,
                    onChange = { c -> state.updateActiveMaterialColor { it.copy(strokeColorArgb = c) } },
                    modifier = Modifier.fillMaxWidth(),
                    onChangeEnd = { state.endColorEdit() },
                )
                Spacer(modifier = Modifier.height(4.dp))
                PropertyRow("Opacity") {
                    NumberField(
                        value = material.strokeAlpha,
                        onChange = { value ->
                            state.updateActiveMaterial { it.copy(strokeAlpha = value.coerceIn(0f, 1f)) }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        min = 0f,
                        max = 1f,
                        step = 0.05f,
                        decimals = 2,
                    )
                }
                PropertyRow("Blend") {
                    ChoiceField(
                        value = material.blend.name.lowercase().replaceFirstChar { it.uppercase() },
                        options = MaterialBlend.values().map { it.name.lowercase().replaceFirstChar { c -> c.uppercase() } },
                        onPick = { index ->
                            state.updateActiveMaterial { it.copy(blend = MaterialBlend.values()[index]) }
                        },
                    )
                }
                CheckRow("Holdout", material.strokeHoldout) {
                    state.updateActiveMaterial { it.copy(strokeHoldout = !it.strokeHoldout) }
                }
                CheckRow("Self Overlap", material.selfOverlap) {
                    state.updateActiveMaterial { it.copy(selfOverlap = !it.selfOverlap) }
                }
                Spacer(modifier = Modifier.height(4.dp))
                SectionHeader("Randomize")
                RandomizeFields(material.strokeRandomize) { updated ->
                    state.updateActiveMaterial { it.copy(strokeRandomize = updated) }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            MaterialPanel(
                title = "Fill",
                checked = material.fillEnabled,
                onToggle = { state.setActiveMaterialFillEnabled(!material.fillEnabled) },
            ) {
                PropertyRow("Style") {
                    ChoiceField(
                        value = material.fillStyle.label,
                        options = FillStyle.values().map { it.label },
                        onPick = { index ->
                            state.updateActiveMaterial { it.copy(fillStyle = FillStyle.values()[index]) }
                        },
                    )
                }
                when (material.fillStyle) {
                    FillStyle.SOLID -> {
                        ColorField(
                            label = "Base Color",
                            color = material.fillColorArgb,
                            onChange = { c -> state.updateActiveMaterialColor { it.copy(fillColorArgb = c) } },
                            modifier = Modifier.fillMaxWidth(),
                            onChangeEnd = { state.endColorEdit() },
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                    }
                    FillStyle.GRADIENT -> {
                        PropertyRow("Gradient Type") {
                            ChoiceField(
                                value = material.fillGradientType.label,
                                options = GradientType.values().map { it.label },
                                onPick = { index ->
                                    state.updateActiveMaterial { it.copy(fillGradientType = GradientType.values()[index]) }
                                },
                            )
                        }
                        SectionHeader("Color Ramp")
                        val stops = material.fillGradientStops
                        for ((i, stop) in stops.withIndex()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = "#${i + 1}",
                                    fontSize = 10.sp,
                                    color = Blender.textDim,
                                    modifier = Modifier.width(20.dp),
                                )
                                NumberField(
                                    value = stop.position,
                                    onChange = { pos ->
                                        state.setFillGradientStops(
                                            stops.mapIndexed { idx, item ->
                                                if (idx == i) GradientStop(pos.coerceIn(0f, 1f), item.colorArgb) else item
                                            },
                                        )
                                    },
                                    modifier = Modifier.weight(0.6f),
                                    min = 0f,
                                    max = 1f,
                                    step = 0.05f,
                                    decimals = 2,
                                )
                                Box(
                                    modifier = Modifier
                                        .size(width = 52.dp, height = 22.dp)
                                        .background(Color(stop.colorArgb), RoundedCornerShape(3.dp))
                                        .border(1.dp, Blender.border, RoundedCornerShape(3.dp)),
                                )
                                if (stops.size > 2) {
                                    SmallAction("×") {
                                        state.setFillGradientStops(stops.filterIndexed { idx, _ -> idx != i })
                                    }
                                }
                            }
                            ColorField(
                                label = "Stop ${i + 1} Color",
                                color = stop.colorArgb,
                                onChange = { c ->
                                    state.setFillGradientStops(
                                        stops.mapIndexed { idx, item ->
                                            if (idx == i) GradientStop(item.position, c) else item
                                        },
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            SmallAction("Add Stop") {
                                val last = stops.lastOrNull()
                                val prev = stops.dropLast(1).lastOrNull()
                                val pos = if (last != null && prev != null) (last.position + prev.position) * 0.5f else 0.5f
                                state.setFillGradientStops((stops + GradientStop(pos.coerceIn(0f, 1f), last?.colorArgb ?: 0xFFFFFFFF.toInt())).sortedBy { it.position })
                            }
                            SmallAction("Flip Color Ramp") {
                                state.setFillGradientStops(flippedGradientStops(stops))
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                    }
                    FillStyle.TEXTURE -> {
                        TexturePathRow(
                            label = "Image",
                            path = material.fillTexturePath,
                            onPick = { onPickTexture(true) },
                            onClear = { state.setFillTexture(null) },
                        )
                        PropertyRow("Blend") {
                            NumberField(
                                value = material.fillTextureBlend,
                                onChange = { value ->
                                    state.updateActiveMaterial { it.copy(fillTextureBlend = value.coerceIn(0f, 1f)) }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                min = 0f,
                                max = 1f,
                                step = 0.05f,
                                decimals = 2,
                            )
                        }
                        CheckRow("Clip Image Texture", material.fillClipTexture) {
                            state.updateActiveMaterial { it.copy(fillClipTexture = !it.fillClipTexture) }
                        }
                    }
                }
                PropertyRow("Opacity") {
                    NumberField(
                        value = material.fillAlpha,
                        onChange = { value ->
                            state.updateActiveMaterial { it.copy(fillAlpha = value.coerceIn(0f, 1f)) }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        min = 0f,
                        max = 1f,
                        step = 0.05f,
                        decimals = 2,
                    )
                }
                CheckRow("Holdout", material.fillHoldout) {
                    state.updateActiveMaterial { it.copy(fillHoldout = !it.fillHoldout) }
                }
                SectionHeader("Mapping")
                val mapping = material.fillMapping
                fun setMapping(m: FillMapping) {
                    state.updateActiveMaterial { it.copy(fillMapping = m) }
                }
                PropertyRow("Location X") {
                    NumberField(
                        value = mapping.locationX,
                        onChange = { setMapping(mapping.copy(locationX = it)) },
                        modifier = Modifier.fillMaxWidth(),
                        min = -10f, max = 10f, step = 0.05f, decimals = 2,
                    )
                }
                PropertyRow("Location Y") {
                    NumberField(
                        value = mapping.locationY,
                        onChange = { setMapping(mapping.copy(locationY = it)) },
                        modifier = Modifier.fillMaxWidth(),
                        min = -10f, max = 10f, step = 0.05f, decimals = 2,
                    )
                }
                PropertyRow("Rotation") {
                    NumberField(
                        value = mapping.rotationDeg,
                        onChange = { setMapping(mapping.copy(rotationDeg = it)) },
                        modifier = Modifier.fillMaxWidth(),
                        min = -360f, max = 360f, step = 5f, decimals = 0,
                        suffix = "°",
                    )
                }
                PropertyRow("Scale X") {
                    NumberField(
                        value = mapping.scaleX,
                        onChange = { setMapping(mapping.copy(scaleX = it.coerceIn(0.01f, 20f))) },
                        modifier = Modifier.fillMaxWidth(),
                        min = 0.01f, max = 20f, step = 0.1f, decimals = 2,
                    )
                }
                PropertyRow("Scale Y") {
                    NumberField(
                        value = mapping.scaleY,
                        onChange = { setMapping(mapping.copy(scaleY = it.coerceIn(0.01f, 20f))) },
                        modifier = Modifier.fillMaxWidth(),
                        min = 0.01f, max = 20f, step = 0.1f, decimals = 2,
                    )
                }
                Text(
                    text = "Fill only affects regions defined by closed strokes. Gradient/Texture mapping is centered on the fill bounds.",
                    fontSize = 9.sp,
                    color = Blender.textFaint,
                )
            }
        }

        // ------------------------------------------------- Blender Settings
        MaterialPanel(title = "Settings") {
            PropertyRow("Pass Index") {
                NumberField(
                    value = material.passIndex.toFloat(),
                    onChange = { value ->
                        state.updateActiveMaterial {
                            it.copy(passIndex = value.toInt().coerceIn(0, 1000))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    min = 0f,
                    max = 1000f,
                    step = 1f,
                    decimals = 0,
                )
            }
        }

        // -------------------------------------------------- Preview
        MaterialPanel(title = "Preview") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(Color(material.strokeColorArgb), CircleShape)
                        .border(1.dp, Blender.border, CircleShape),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "Stroke", fontSize = 10.sp, color = Blender.textFaint)
                    Text(
                        text = material.strokeColorArgb.toInt().toString(16).padStart(6, '0').uppercase(),
                        fontSize = 11.sp,
                        color = Blender.textDim,
                    )
                }
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(Color(material.fillColorArgb), CircleShape)
                        .border(1.dp, Blender.border, CircleShape),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "Fill", fontSize = 10.sp, color = Blender.textFaint)
                    Text(
                        text = material.fillColorArgb.toInt().toString(16).padStart(6, '0').uppercase(),
                        fontSize = 11.sp,
                        color = Blender.textDim,
                    )
                }
            }
        }
    }

    renameTarget?.let { target ->
        RenameDialog(
            title = target.title,
            initial = target.initial,
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                target.apply(name)
                renameTarget = null
            },
        )
    }
}

@Composable
private fun TexturePathRow(
    label: String,
    path: String?,
    onPick: () -> Unit,
    onClear: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(text = label, fontSize = 12.sp, color = Blender.text, modifier = Modifier.weight(1f))
            SmallAction(if (path == null) "Pick Image" else "Replace", onClick = onPick)
            if (path != null) SmallAction("Clear", onClick = onClear)
        }
        Text(
            text = path?.substringAfterLast('/') ?: "No image selected",
            fontSize = 9.sp,
            color = Blender.textFaint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RandomizeFields(
    randomize: StrokeRandomize,
    onChange: (StrokeRandomize) -> Unit,
) {
    PropertyRow("Size") {
        NumberField(
            value = randomize.size,
            onChange = { onChange(randomize.withSize(it)) },
            modifier = Modifier.fillMaxWidth(),
            min = 0f, max = 1f, step = 0.05f, decimals = 2,
        )
    }
    PropertyRow("Strength") {
        NumberField(
            value = randomize.strength,
            onChange = { onChange(randomize.withStrength(it)) },
            modifier = Modifier.fillMaxWidth(),
            min = 0f, max = 1f, step = 0.05f, decimals = 2,
        )
    }
    PropertyRow("Rotation") {
        NumberField(
            value = randomize.rotation,
            onChange = { onChange(randomize.withRotation(it)) },
            modifier = Modifier.fillMaxWidth(),
            min = 0f, max = 1f, step = 0.05f, decimals = 2,
        )
    }
    PropertyRow("Hue") {
        NumberField(
            value = randomize.hue,
            onChange = { onChange(randomize.withHue(it)) },
            modifier = Modifier.fillMaxWidth(),
            min = 0f, max = 1f, step = 0.05f, decimals = 2,
        )
    }
    PropertyRow("Saturation") {
        NumberField(
            value = randomize.saturation,
            onChange = { onChange(randomize.withSaturation(it)) },
            modifier = Modifier.fillMaxWidth(),
            min = 0f, max = 1f, step = 0.05f, decimals = 2,
        )
    }
    PropertyRow("Value") {
        NumberField(
            value = randomize.value,
            onChange = { onChange(randomize.withValue(it)) },
            modifier = Modifier.fillMaxWidth(),
            min = 0f, max = 1f, step = 0.05f, decimals = 2,
        )
    }
    PropertyRow("Noise Scale") {
        NumberField(
            value = randomize.noiseScale,
            onChange = { onChange(randomize.withNoiseScale(it)) },
            modifier = Modifier.fillMaxWidth(),
            min = 0.01f, max = 50f, step = 0.1f, decimals = 2,
        )
    }
}

@Composable
private fun MaterialPanel(
    title: String,
    checked: Boolean? = null,
    onToggle: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    var expanded by remember { mutableStateOf(true) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
                .background(Blender.headerLight, RoundedCornerShape(3.dp))
                .clickable { expanded = !expanded }
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            CosmosIcon(
                glyph = if (expanded) Glyph.CHEVRON_DOWN else Glyph.CHEVRON_RIGHT,
                modifier = Modifier.size(9.dp),
                tint = Blender.textDim,
            )
            if (checked != null && onToggle != null) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .background(if (checked) Blender.accent else Blender.field, RoundedCornerShape(2.dp))
                        .border(1.dp, Blender.border, RoundedCornerShape(2.dp))
                        .clickable(onClick = onToggle),
                    contentAlignment = Alignment.Center,
                ) {
                    if (checked) CosmosIcon(Glyph.CHECK, modifier = Modifier.size(10.dp), tint = Blender.accentText)
                }
            }
            Text(
                text = title,
                fontSize = 11.sp,
                color = Blender.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            trailing()
        }
        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, top = 4.dp, end = 2.dp),
            ) {
                content()
            }
        }
    }
}

@Composable
private fun SlotIconButton(
    glyph: Glyph,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tint: Color = Blender.textDim,
    background: Color = Color.Transparent,
) {
    Box(
        modifier = Modifier
            .size(20.dp)
            .background(background, RoundedCornerShape(3.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        CosmosIcon(
            glyph = glyph,
            modifier = Modifier.size(12.dp),
            tint = if (enabled) tint else Blender.textFaint.copy(alpha = 0.35f),
        )
    }
}

@Composable
private fun MaterialSlotRow(
    material: Material,
    selected: Boolean,
    onSelect: () -> Unit,
    onToggleOnion: () -> Unit,
    onToggleVisible: () -> Unit,
    onToggleLock: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(26.dp)
            .padding(vertical = 1.dp)
            .background(if (selected) Blender.accent else Blender.field, RoundedCornerShape(3.dp))
            .clickable(onClick = onSelect)
            .padding(start = 6.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(
            modifier = Modifier
                .size(11.dp)
                .background(
                    Color(if (material.strokeEnabled) material.strokeColorArgb else material.fillColorArgb),
                    CircleShape,
                )
                .border(1.dp, Blender.border, CircleShape),
        )
        // Stroke/Fill indicator (Blender-style symbol)
        Row(
            modifier = Modifier.size(14.dp),
            horizontalArrangement = Arrangement.spacedBy(1.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (material.strokeEnabled) {
                CosmosIcon(
                    glyph = Glyph.SHAPE_LINE,
                    modifier = Modifier.size(7.dp),
                    tint = Blender.textDim,
                )
            }
            if (material.fillEnabled) {
                CosmosIcon(
                    glyph = Glyph.FILL,
                    modifier = Modifier.size(7.dp),
                    tint = Blender.textDim,
                )
            }
        }
        Text(
            text = material.name,
            fontSize = 11.sp,
            color = if (selected) Blender.accentText else Blender.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        SlotIconButton(
            glyph = Glyph.ONION,
            tint = when {
                selected -> Blender.accentText.copy(alpha = if (material.showInOnion) 1f else 0.4f)
                material.showInOnion -> Blender.textDim
                else -> Blender.textFaint.copy(alpha = 0.4f)
            },
            onClick = onToggleOnion,
        )
        SlotIconButton(
            glyph = if (material.visible) Glyph.EYE else Glyph.EYE_OFF,
            tint = when {
                selected -> if (material.visible) Blender.accentText else Blender.accentText.copy(alpha = 0.4f)
                material.visible -> Blender.textDim
                else -> Blender.textFaint.copy(alpha = 0.4f)
            },
            onClick = onToggleVisible,
        )
        SlotIconButton(
            glyph = if (material.locked) Glyph.LOCK else Glyph.UNLOCK,
            tint = when {
                selected -> if (material.locked) Blender.accentText else Blender.accentText.copy(alpha = 0.55f)
                material.locked -> Blender.textDim
                else -> Blender.textFaint
            },
            onClick = onToggleLock,
        )
    }
}

@Composable
private fun LineMenuItem(label: String, checked: Boolean, onClick: () -> Unit) {
    MenuRow(label = label, checked = checked, onClick = onClick)
}

@Composable
private fun BrushTab(state: EditorState) {
    SectionHeader("Brush")
    for (brush in state.brushes) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .background(
                    if (brush.name == state.activeBrushName) Blender.accent else Color.Transparent,
                    RoundedCornerShape(3.dp),
                )
                .clickable { state.setBrush(brush.name) }
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CosmosIcon(
                glyph = Glyph.BRUSH,
                modifier = Modifier.size(14.dp),
                tint = if (brush.name == state.activeBrushName) Blender.accentText else Blender.textDim,
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = brush.name,
                fontSize = 12.sp,
                color = if (brush.name == state.activeBrushName) Blender.accentText else Blender.text,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${brush.size.toInt()} px",
                fontSize = 10.sp,
                color = if (brush.name == state.activeBrushName) Blender.accentText else Blender.textFaint,
            )
        }
    }

    Spacer(modifier = Modifier.height(8.dp))
    SectionHeader("Settings")
    PropertyRow("Size") {
        NumberField(
            value = state.brushSize,
            onChange = { state.brushSize = it },
            modifier = Modifier.fillMaxWidth(),
            min = 1f,
            max = 48f,
            step = 1f,
            decimals = 1,
        )
    }
    PropertyRow("Strength") {
        NumberField(
            value = state.brushStrength,
            onChange = { state.brushStrength = it },
            modifier = Modifier.fillMaxWidth(),
            min = 0f,
            max = 1f,
            step = 0.05f,
            decimals = 2,
        )
    }
    PropertyRow("Roughness") {
        NumberField(
            value = state.brushRoughness,
            onChange = { state.brushRoughness = it.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
            min = 0f,
            max = 1f,
            step = 0.05f,
            decimals = 2,
        )
    }
    PropertyRow("Bleed") {
        NumberField(
            value = state.brushBleed,
            onChange = { state.brushBleed = it.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
            min = 0f,
            max = 1f,
            step = 0.05f,
            decimals = 2,
        )
    }
    CheckRow("Pressure", state.pressureEnabled) { state.pressureEnabled = !state.pressureEnabled }
    PropertyRow("Stroke Mode") {
        ChoiceField(
            value = when (state.strokeMode) {
                StrokeMode.STROKE -> "Stroke"
                StrokeMode.FILL -> "Fill"
                StrokeMode.BOTH -> "Both"
            },
            options = listOf("Stroke", "Fill", "Both"),
            onPick = { state.strokeMode = StrokeMode.values()[it] },
        )
    }
    CheckRow("Cyclic", state.cyclic) { state.cyclic = !state.cyclic }
    CheckRow("Stabilize", state.stabilizeStroke) { state.stabilizeStroke = !state.stabilizeStroke }
    PropertyRow("Radius") {
        NumberField(
            value = state.stabilizeRadius,
            onChange = { state.stabilizeRadius = it },
            modifier = Modifier.fillMaxWidth(),
            min = 1f,
            max = 100f,
            step = 1f,
            decimals = 0,
            suffix = " px",
        )
    }
    PropertyRow("Factor") {
        NumberField(
            value = state.stabilizeFactor,
            onChange = { state.stabilizeFactor = it },
            modifier = Modifier.fillMaxWidth(),
            min = 0f,
            max = 1f,
            step = 0.05f,
            decimals = 2,
        )
    }

    Spacer(modifier = Modifier.height(8.dp))
    SectionHeader("Canvas")
    Text(
        text = "Brush: one finger draws, two fingers pan and zoom. Closed loops or Cyclic strokes fill with a fill-enabled material when Stroke Mode includes Fill. In Edit Mode, drag a point onto another to weld it; Close and Weld appear on the bottom bar when available.",
        fontSize = 10.sp,
        color = Blender.textFaint,
    )
    Spacer(modifier = Modifier.height(4.dp))
    Text(
        text = "Selected: ${state.selectedStrokeIds.size} stroke(s)",
        fontSize = 10.sp,
        color = Blender.textDim,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        SmallAction("Select All") { state.selectAll() }
        SmallAction("Delete") { state.deleteSelected() }
    }
}

@Composable
private fun ToolTab(state: EditorState) {
    val tool = state.activeTool
    SectionHeader(tool.label)

    when (tool) {
        Tool.TRIM -> {
            CheckRow("Flat Caps", state.trimFlatCaps) {
                state.trimFlatCaps = !state.trimFlatCaps
            }
            PropertyRow("Threshold") {
                NumberField(
                    value = state.trimThreshold,
                    onChange = { state.trimThreshold = it },
                    modifier = Modifier.fillMaxWidth(),
                    min = 0f,
                    max = 40f,
                    step = 1f,
                    decimals = 1,
                    suffix = " px",
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "The dotted loop deletes points inside it. A cut snaps to a crossing stroke within the threshold, otherwise to the lasso edge. Flat Caps ends the cut with square ends.",
                fontSize = 10.sp,
                color = Blender.textFaint,
            )
        }

        Tool.FILL -> {
            val settings = state.fillSettings
            SectionHeader("Brush")
            PropertyRow("Direction") {
                ChoiceField(
                    value = settings.direction.label,
                    options = FillDirection.values().map { it.label },
                    onPick = { index ->
                        state.updateFillSettings { it.withDirection(FillDirection.values()[index]) }
                    },
                )
            }
            PropertyRow("Solver") {
                ChoiceField(
                    value = settings.solver.label,
                    options = FillSolver.values().map { it.label },
                    onPick = { index ->
                        state.updateFillSettings { it.withSolver(FillSolver.values()[index]) }
                    },
                )
            }
            PropertyRow("Size") {
                NumberField(
                    value = settings.size,
                    onChange = { value -> state.updateFillSettings { it.withSize(value) } },
                    modifier = Modifier.fillMaxWidth(),
                    min = 1f, max = 2000f, step = 1f, decimals = 1,
                )
            }
            PropertyRow("Size Unit") {
                ChoiceField(
                    value = settings.sizeUnit.label,
                    options = FillUnit.values().map { it.label },
                    onPick = { index ->
                        state.updateFillSettings { it.copy(sizeUnit = FillUnit.values()[index]) }
                    },
                )
            }
            PropertyRow("Precision") {
                NumberField(
                    value = settings.precision.toFloat(),
                    onChange = { value -> state.updateFillSettings { it.withPrecision(value.toInt()) } },
                    modifier = Modifier.fillMaxWidth(),
                    min = 64f, max = 1024f, step = 16f, decimals = 0,
                    suffix = " px",
                )
            }
            PropertyRow("Dilate / Contract") {
                NumberField(
                    value = settings.dilateContract.toFloat(),
                    onChange = { value -> state.updateFillSettings { it.withDilateContract(value.toInt()) } },
                    modifier = Modifier.fillMaxWidth(),
                    min = -20f, max = 20f, step = 1f, decimals = 0,
                    suffix = " px",
                )
            }
            PropertyRow("Thickness") {
                NumberField(
                    value = settings.thickness,
                    onChange = { value -> state.updateFillSettings { it.withThickness(value) } },
                    modifier = Modifier.fillMaxWidth(),
                    min = 0.1f, max = 10f, step = 0.1f, decimals = 2,
                    suffix = " px",
                )
            }
            PropertyRow("Simplify") {
                NumberField(
                    value = settings.simplify,
                    onChange = { value -> state.updateFillSettings { it.withSimplify(value) } },
                    modifier = Modifier.fillMaxWidth(),
                    min = 0f, max = 1f, step = 0.05f, decimals = 2,
                    suffix = " px",
                )
            }

            SectionHeader("Boundary")
            PropertyRow("Boundary") {
                ChoiceField(
                    value = settings.boundary.label,
                    options = FillBoundary.values().map { it.label },
                    onPick = { index ->
                        state.updateFillSettings { it.copy(boundary = FillBoundary.values()[index]) }
                    },
                )
            }
            CheckRow("Show Lines", settings.showLines) {
                state.updateFillSettings { it.copy(showLines = !it.showLines) }
            }
            PropertyRow("Layers") {
                ChoiceField(
                    value = settings.layers.label,
                    options = FillLayers.values().map { it.label },
                    onPick = { index ->
                        state.updateFillSettings { it.copy(layers = FillLayers.values()[index]) }
                    },
                )
            }
            CheckRow("Ignore Transparent", settings.ignoreTransparent) {
                state.updateFillSettings { it.copy(ignoreTransparent = !it.ignoreTransparent) }
            }
            PropertyRow("Opacity Threshold") {
                NumberField(
                    value = settings.ignoreTransparentThreshold,
                    onChange = { value -> state.updateFillSettings { it.withIgnoreTransparentThreshold(value) } },
                    modifier = Modifier.fillMaxWidth(),
                    min = 0f, max = 1f, step = 0.05f, decimals = 2,
                )
            }
            CheckRow("Limit to Viewport", settings.limitToViewport) {
                state.updateFillSettings { it.copy(limitToViewport = !it.limitToViewport) }
            }
            CheckRow("Auto-Remove Fill Guides", settings.autoRemoveFillGuides) {
                state.updateFillSettings { it.copy(autoRemoveFillGuides = !it.autoRemoveFillGuides) }
            }

            SectionHeader("Gaps")
            CheckRow("Internal Gaps", settings.internalGaps) {
                state.updateFillSettings { it.copy(internalGaps = !it.internalGaps) }
            }
            PropertyRow("Detection Factor") {
                NumberField(
                    value = settings.detectionFactor,
                    onChange = { value -> state.updateFillSettings { it.withDetectionFactor(value) } },
                    modifier = Modifier.fillMaxWidth(),
                    min = 0.1f, max = 4f, step = 0.05f, decimals = 2,
                )
            }
            PropertyRow("Gap Close") {
                NumberField(
                    value = state.fillGap,
                    onChange = { state.fillGap = it },
                    modifier = Modifier.fillMaxWidth(),
                    min = 0f, max = 500f, step = 1f, decimals = 1,
                    suffix = " px",
                )
            }
            PropertyRow("Mode") {
                ChoiceField(
                    value = settings.gapMode.label,
                    options = GapClosureMode.values().map { it.label },
                    onPick = { index ->
                        state.updateFillSettings { it.copy(gapMode = GapClosureMode.values()[index]) }
                    },
                )
            }
            CheckRow("Visual Aids", settings.showGapAids) {
                state.updateFillSettings { it.copy(showGapAids = !it.showGapAids) }
            }
            CheckRow("Strokes Collision", settings.strokesCollision) {
                state.updateFillSettings { it.copy(strokesCollision = !it.strokesCollision) }
            }

            SectionHeader("Fill Guides")
            CheckRow("Add Guide on Drag", state.fillGuideMode) {
                state.fillGuideMode = !state.fillGuideMode
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SmallAction("Remove Guides") { state.removeFillGuides() }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Tap a closed region to fill it, or drag across several enclosed regions to fill them together without internal borders. Fill Guide mode replaces Alt+LMB: drag with it enabled to add an auxiliary boundary line. Gap Close bridges breaks; Detection Factor controls how small a gap is accepted; Radius connects nearest open ends and Extend extends ends along their direction. Visual Aids draws the temporary bridge lines. Direction Inverted fills outside boundaries.",
                fontSize = 10.sp,
                color = Blender.textFaint,
            )
        }

        Tool.AIRBRUSH -> {
            CheckRow("Pressure Size", false) { }
            PropertyRow("Flow") {
                NumberField(
                    value = state.airbrushFlow,
                    onChange = { state.airbrushFlow = it },
                    modifier = Modifier.fillMaxWidth(),
                    min = 0f,
                    max = 100f,
                    step = 1f,
                    decimals = 0,
                    suffix = " particles/sec",
                )
            }
            PropertyRow("Radius") {
                NumberField(
                    value = state.airbrushRadius,
                    onChange = { state.airbrushRadius = it },
                    modifier = Modifier.fillMaxWidth(),
                    min = 1f,
                    max = 100f,
                    step = 1f,
                    decimals = 1,
                    suffix = " px",
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Sprays fill-colour dots around the cursor. Flow controls particles per second; Radius controls the spray area.",
                fontSize = 10.sp,
                color = Blender.textFaint,
            )
        }

        Tool.CARVER -> {
            CheckRow("Active Layer", state.carverActiveLayerOnly) {
                state.carverActiveLayerOnly = !state.carverActiveLayerOnly
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "The loop removes stroke and fill parts inside it. A loop drawn fully inside a fill cuts a real hole; a material with both stroke and fill also outlines that hole.",
                fontSize = 10.sp,
                color = Blender.textFaint,
            )
        }

        Tool.INTERPOLATE -> {
            PropertyRow("Layer") {
                ChoiceField(
                    value = if (state.interpolateAllLayers) "All Layers" else "Active Layer",
                    options = listOf("Active Layer", "All Layers"),
                    onPick = { state.interpolateAllLayers = it == 1 },
                )
            }
            PropertyRow("Flip") {
                ChoiceField(
                    value = when (state.interpolateFlipMode) {
                        FlipMode.AUTO -> "Automatic"
                        FlipMode.FLIP -> "Flip"
                        FlipMode.NONE -> "No Flip"
                    },
                    options = listOf("Automatic", "Flip", "No Flip"),
                    onPick = { state.interpolateFlipMode = FlipMode.values()[it] },
                )
            }
            CheckRow("Only Selected", state.interpolateOnlySelected) {
                state.interpolateOnlySelected = !state.interpolateOnlySelected
            }
            CheckRow("Exclude Breakdowns", state.interpolateExcludeBreakdowns) {
                state.interpolateExcludeBreakdowns = !state.interpolateExcludeBreakdowns
            }
            CheckRow("Smooth", state.interpolateSmooth) {
                state.interpolateSmooth = !state.interpolateSmooth
            }
            PropertyRow("Iterations") {
                NumberField(
                    value = state.interpolateIterations.toFloat(),
                    onChange = { state.interpolateIterations = it.toInt().coerceIn(1, 16) },
                    modifier = Modifier.fillMaxWidth(),
                    min = 1f,
                    max = 16f,
                    step = 1f,
                    decimals = 0,
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Put the playhead between two drawing keys, then drag left to right in the viewport. Releasing creates a breakdown at the playhead.",
                fontSize = 10.sp,
                color = Blender.textFaint,
            )
        }

        Tool.SHAPE_CURVE -> {
            val curve = state.curve
            SectionHeader("Curve")
            PropertyRow("Primitive") {
                ChoiceField(
                    value = "Insert…",
                    options = CurvePrimitive.values().map { it.label },
                    onPick = { state.addCurvePrimitive(CurvePrimitive.values()[it]) },
                )
            }
            PropertyRow("Type") {
                ChoiceField(
                    value = curve.data.kind.label,
                    options = CurveKind.values().map { it.label },
                    onPick = { curve.setKind(CurveKind.values()[it]) },
                )
            }
            PropertyRow("Resolution") {
                NumberField(
                    value = curve.data.resolution.toFloat(),
                    onChange = { curve.setResolution(it.toInt()) },
                    modifier = Modifier.fillMaxWidth(),
                    min = 2f,
                    max = 128f,
                    step = 1f,
                    decimals = 0,
                )
            }
            if (curve.data.kind == CurveKind.NURBS) {
                PropertyRow("Order") {
                    NumberField(
                        value = curve.data.order.toFloat(),
                        onChange = { curve.setOrder(it.toInt()) },
                        modifier = Modifier.fillMaxWidth(),
                        min = 2f,
                        max = 8f,
                        step = 1f,
                        decimals = 0,
                    )
                }
            }
            CheckRow("Cyclic", curve.data.cyclic) { curve.toggleCyclic() }
            PropertyRow("Fill") {
                ChoiceField(
                    value = curve.data.fill.label,
                    options = CurveFill.values().map { it.label },
                    onPick = { curve.setFill(CurveFill.values()[it]) },
                )
            }

            SectionHeader("Point")
            PropertyRow("Handle") {
                ChoiceField(
                    value = curve.activePoint?.handleType?.label ?: HandleType.AUTO_CLAMPED.label,
                    options = HandleType.values().map { it.label },
                    onPick = { curve.setHandleType(HandleType.values()[it]) },
                )
            }
            PropertyRow("Radius") {
                NumberField(
                    value = curve.activePoint?.radius ?: 1f,
                    onChange = { curve.setRadius(it) },
                    modifier = Modifier.fillMaxWidth(),
                    min = 0f,
                    max = 8f,
                    step = 0.05f,
                    decimals = 2,
                )
            }
            CheckRow("Snap Grid", curve.snapToGrid) { curve.toggleSnap() }
            PropertyRow("Grid") {
                NumberField(
                    value = curve.gridSpacing,
                    onChange = { curve.gridSpacing = it },
                    modifier = Modifier.fillMaxWidth(),
                    min = 1f,
                    max = 512f,
                    step = 4f,
                    decimals = 0,
                )
            }
            CheckRow("Proportional", curve.proportional) { curve.toggleProportional() }
            PropertyRow("Radius") {
                NumberField(
                    value = curve.proportionalRadius,
                    onChange = { curve.proportionalRadius = it },
                    modifier = Modifier.fillMaxWidth(),
                    min = 1f,
                    max = 2000f,
                    step = 8f,
                    decimals = 0,
                )
            }
            CheckRow("Show Indices", curve.showIndices) { curve.showIndices = !curve.showIndices }

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Tap a point or handle and drag to edit. Turn on Add and tap the curve to insert a point on it, or tap empty canvas to place a new anchor (drag to position it). Long-press the curve also inserts on it. Double-tap a selected point to delete it, long-press a handle to cycle its type. Box selects. Done saves the curve; Tweak → tap it to edit its anchors again. A free end dragged near another curve’s anchor snaps to it (ring cue); crossings and snapped ends weld automatically on save, so welded anchors move together. Close on the curve bar closes an open curve; Edit → Cleanup → Merge by Distance merges nearby curve anchors manually.",
                fontSize = 10.sp,
                color = Blender.textFaint,
            )
        }

        Tool.SHAPE_BOX, Tool.SHAPE_CIRCLE, Tool.SHAPE_LINE,
        Tool.SHAPE_POLYLINE -> {
            PropertyRow("Snap") {
                ChoiceField(
                    value = state.shapeSnap.label,
                    options = ShapeSnap.values().map { it.label },
                    onPick = { state.shapeSnap = ShapeSnap.values()[it] },
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Axis keeps a line horizontal or vertical and a box square. 45° snaps to the nearest 45° ray. There are no modifier keys on Android, so the constraint is a tool option.",
                fontSize = 10.sp,
                color = Blender.textFaint,
            )
        }

        else -> {
            Text(
                text = "${tool.label} has no extra tool settings. Brush options live in the Brush tab.",
                fontSize = 10.sp,
                color = Blender.textFaint,
            )
        }
    }
}

@Composable
private fun ChoiceField(
    value: String,
    options: List<String>,
    onPick: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
                .background(Blender.field, RoundedCornerShape(3.dp))
                .clickable { open = true }
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = value,
                fontSize = 11.sp,
                color = Blender.text,
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )
            CosmosIcon(Glyph.CHEVRON_DOWN, modifier = Modifier.size(10.dp), tint = Blender.textDim)
        }
        CosmosDropdown(open, { open = false }, width = 160) {
            options.forEachIndexed { index, label ->
                MenuRow(label = label, checked = label == value, onClick = {
                    open = false
                    onPick(index)
                })
            }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        fontSize = 11.sp,
        color = Blender.textDim,
        modifier = Modifier.padding(top = 4.dp, bottom = 3.dp),
    )
}

@Composable
private fun PropertyRow(label: String, content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(28.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = Blender.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box(modifier = Modifier.weight(1.6f), contentAlignment = Alignment.CenterEnd) {
            content()
        }
    }
}

@Composable
private fun CheckRow(label: String, checked: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(26.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(14.dp)
                .background(if (checked) Blender.accent else Blender.field, RoundedCornerShape(2.dp))
                .border(1.dp, Blender.border, RoundedCornerShape(2.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) CosmosIcon(Glyph.CHECK, modifier = Modifier.size(10.dp), tint = Blender.accentText)
        }
        Spacer(modifier = Modifier.width(6.dp))
        Text(text = label, fontSize = 12.sp, color = Blender.text)
    }
}

private data class RenameTarget(
    val title: String,
    val initial: String,
    val apply: (String) -> Unit,
)

private sealed interface OutlinerRow {
    val depth: Int

    data class Collection(val collection: LayerCollection, override val depth: Int) : OutlinerRow
    data class ObjectItem(val obj: GpObject, override val depth: Int) : OutlinerRow
    data class LayerItem(
        val layer: Layer,
        override val depth: Int,
        val grouped: Boolean = true,
    ) : OutlinerRow
}

/**
 * Builds the Object tab tree: collections nest, then each collection's objects,
 * then the layers inside each expanded object. Top-most objects and layers come
 * first, matching the draw stack. Objects not in any existing collection appear
 * at the root. Collapse is UI-only state kept in [EditorState.collapsedIds].
 */
private fun buildObjectOutlinerRows(state: EditorState): List<OutlinerRow> {
    val doc = state.document
    val rows = ArrayList<OutlinerRow>()
    val emittedCollections = HashSet<Long>()
    val emittedObjects = HashSet<Long>()

    fun emitObject(obj: GpObject, depth: Int) {
        if (!emittedObjects.add(obj.id)) return
        rows.add(OutlinerRow.ObjectItem(obj, depth))
        if (!state.isCollapsed(obj.id)) {
            for (layer in obj.layers.asReversed()) {
                rows.add(OutlinerRow.LayerItem(layer, depth + 1, grouped = true))
            }
        }
    }

    fun emitCollection(collection: LayerCollection, depth: Int) {
        if (!emittedCollections.add(collection.id)) return
        rows.add(OutlinerRow.Collection(collection, depth))
        if (state.isCollapsed(collection.id)) return
        for (child in doc.collections.filter { it.parentId == collection.id }) {
            emitCollection(child, depth + 1)
        }
        for (obj in doc.objects.asReversed()) {
            if (obj.collectionIds.contains(collection.id)) emitObject(obj, depth + 1)
        }
    }

    for (root in doc.collections.filter { it.parentId == null || doc.collection(it.parentId ?: -1L) == null }) {
        emitCollection(root, 0)
    }
    for (obj in doc.objects.asReversed()) {
        val inExistingCollection = obj.collectionIds.any { doc.collection(it) != null }
        if (!inExistingCollection) {
            emitObject(obj, 0)
        }
    }
    return rows
}

@Composable
private fun CollectionRow(
    name: String,
    count: Int,
    collapsed: Boolean,
    visible: Boolean,
    locked: Boolean,
    depth: Int,
    onToggle: () -> Unit,
    onToggleVisible: () -> Unit,
    onToggleLocked: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(24.dp)
            .background(Blender.window, RoundedCornerShape(3.dp))
            .clickable(onClick = onToggle)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (depth > 0) Spacer(modifier = Modifier.width((depth * 12).dp))
        CosmosIcon(
            glyph = Glyph.CHEVRON_DOWN,
            modifier = Modifier.size(10.dp).rotate(if (collapsed) -90f else 0f),
            tint = Blender.textDim,
        )
        Text(
            text = name,
            fontSize = 11.sp,
            color = if (visible) Blender.text else Blender.textFaint,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            modifier = Modifier.size(18.dp).clickable(onClick = onToggleVisible),
            contentAlignment = Alignment.Center,
        ) {
            CosmosIcon(
                glyph = if (visible) Glyph.EYE else Glyph.EYE_OFF,
                modifier = Modifier.size(12.dp),
                tint = if (visible) Blender.textDim else Blender.warning,
            )
        }
        Box(
            modifier = Modifier.size(18.dp).clickable(onClick = onToggleLocked),
            contentAlignment = Alignment.Center,
        ) {
            CosmosIcon(
                glyph = if (locked) Glyph.LOCK else Glyph.UNLOCK,
                modifier = Modifier.size(11.dp),
                tint = if (locked) Blender.warning else Blender.textDim,
            )
        }
        Box(
            modifier = Modifier.size(18.dp).clickable(onClick = onRename),
            contentAlignment = Alignment.Center,
        ) {
            CosmosIcon(Glyph.EDIT, modifier = Modifier.size(10.dp), tint = Blender.textDim)
        }
        Text(text = "$count", fontSize = 9.sp, color = Blender.textFaint)
        Box(
            modifier = Modifier.size(16.dp).clickable(onClick = onDelete),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "×", fontSize = 12.sp, color = Blender.textDim)
        }
    }
}

@Composable
private fun GpObjectRow(
    name: String,
    count: Int,
    collapsed: Boolean,
    visible: Boolean,
    locked: Boolean,
    selected: Boolean,
    multiSelected: Boolean,
    depth: Int,
    onSelect: () -> Unit,
    onToggleMultiSelect: () -> Unit,
    onToggle: () -> Unit,
    onToggleVisible: () -> Unit,
    onToggleLocked: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val fg = if (selected) Blender.accentText else Blender.text
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(24.dp)
            .background(if (selected) Blender.accent else Blender.headerLight, RoundedCornerShape(3.dp))
            .clickable(onClick = onSelect)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (depth > 0) Spacer(modifier = Modifier.width((depth * 12).dp))
        Box(
            modifier = Modifier.size(18.dp).clickable(onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            CosmosIcon(
                glyph = Glyph.CHEVRON_DOWN,
                modifier = Modifier.size(11.dp).rotate(if (collapsed) -90f else 0f),
                tint = if (selected) Blender.accentText else Blender.textDim,
            )
        }
        Box(
            modifier = Modifier
                .size(14.dp)
                .background(
                    if (multiSelected) Blender.accent else Blender.field,
                    RoundedCornerShape(2.dp),
                )
                .border(1.dp, Blender.border, RoundedCornerShape(2.dp))
                .clickable(onClick = onToggleMultiSelect),
            contentAlignment = Alignment.Center,
        ) {
            if (multiSelected) {
                CosmosIcon(Glyph.CHECK, modifier = Modifier.size(9.dp), tint = Blender.accentText)
            }
        }
        Text(
            text = name,
            fontSize = 11.sp,
            color = if (visible) fg else fg.copy(alpha = 0.45f),
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            modifier = Modifier.size(19.dp).clickable(onClick = onToggleVisible),
            contentAlignment = Alignment.Center,
        ) {
            CosmosIcon(
                glyph = if (visible) Glyph.EYE else Glyph.EYE_OFF,
                modifier = Modifier.size(12.dp),
                tint = when {
                    !visible -> Blender.warning
                    selected -> Blender.accentText
                    else -> Blender.textDim
                },
            )
        }
        Box(
            modifier = Modifier.size(19.dp).clickable(onClick = onToggleLocked),
            contentAlignment = Alignment.Center,
        ) {
            CosmosIcon(
                glyph = if (locked) Glyph.LOCK else Glyph.UNLOCK,
                modifier = Modifier.size(11.dp),
                tint = when {
                    locked -> Blender.warning
                    selected -> Blender.accentText
                    else -> Blender.textDim
                },
            )
        }
        Box(
            modifier = Modifier.size(18.dp).clickable(onClick = onRename),
            contentAlignment = Alignment.Center,
        ) {
            CosmosIcon(Glyph.EDIT, modifier = Modifier.size(10.dp), tint = if (selected) Blender.accentText else Blender.textDim)
        }
        Text(text = "$count", fontSize = 9.sp, color = if (selected) Blender.accentText else Blender.textFaint)
        Box(
            modifier = Modifier.size(16.dp).clickable(onClick = onDelete),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "×", fontSize = 12.sp, color = if (selected) Blender.accentText else Blender.textDim)
        }
    }
}

@Composable
private fun LayerRow(
    state: EditorState,
    l: Layer,
    depth: Int,
    grouped: Boolean,
    onRename: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp)
            .background(
                if (l.id == state.activeLayerId) Blender.accent else Color.Transparent,
                RoundedCornerShape(3.dp),
            )
            .clickable { state.selectLayer(l.id) }
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (depth > 0) Spacer(modifier = Modifier.width((depth * 12).dp))
        Box(
            modifier = Modifier.size(20.dp).clickable {
                state.mutate { doc -> doc.updateLayer(l.id) { it.copy(visible = !it.visible) } }
            },
            contentAlignment = Alignment.Center,
        ) {
            CosmosIcon(
                glyph = if (l.visible) Glyph.EYE else Glyph.EYE_OFF,
                modifier = Modifier.size(13.dp),
                tint = if (l.id == state.activeLayerId) Blender.accentText else Blender.textDim,
            )
        }
        Text(
            text = l.name,
            fontSize = 12.sp,
            color = if (l.id == state.activeLayerId) Blender.accentText else Blender.text,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (l.isReference) {
            Text(
                text = "IMG",
                fontSize = 9.sp,
                color = if (l.id == state.activeLayerId) Blender.accentText else Blender.textDim,
            )
        }
        Box(
            modifier = Modifier.size(18.dp).clickable(onClick = onRename),
            contentAlignment = Alignment.Center,
        ) {
            CosmosIcon(
                glyph = Glyph.EDIT,
                modifier = Modifier.size(10.dp),
                tint = if (l.id == state.activeLayerId) Blender.accentText else Blender.textDim,
            )
        }
        Box(
            modifier = Modifier.size(20.dp).clickable {
                state.mutate { doc -> doc.updateLayer(l.id) { it.copy(locked = !it.locked) } }
            },
            contentAlignment = Alignment.Center,
        ) {
            CosmosIcon(
                glyph = if (l.locked) Glyph.LOCK else Glyph.UNLOCK,
                modifier = Modifier.size(12.dp),
                tint = if (l.id == state.activeLayerId) Blender.accentText else Blender.textDim,
            )
        }
    }
}

@Composable
private fun MiniToggle(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(18.dp)
            .background(
                if (active) Blender.accent else Blender.headerLight,
                RoundedCornerShape(3.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 9.sp,
            color = if (active) Blender.accentText else Blender.textDim,
        )
    }
}

@Composable
private fun SmallAction(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(22.dp)
            .background(Blender.field, RoundedCornerShape(3.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, fontSize = 10.sp, color = Blender.text)
    }
}
