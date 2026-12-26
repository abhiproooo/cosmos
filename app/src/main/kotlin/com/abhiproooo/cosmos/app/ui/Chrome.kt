package com.abhiproooo.cosmos.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.PopupProperties
import com.abhiproooo.cosmos.app.CanvasBackground
import com.abhiproooo.cosmos.app.CanvasView
import com.abhiproooo.cosmos.app.EditorState
import com.abhiproooo.cosmos.app.Tool
import com.abhiproooo.cosmos.core.Material

@Composable
fun TopBar(
    state: EditorState,
    canvas: () -> CanvasView?,
    onAbout: () -> Unit,
    onImportImage: () -> Unit,
    onSave: () -> Unit,
    onSaveAs: () -> Unit,
    onShareProject: () -> Unit,
    onExportImage: () -> Unit,
    onOpenGallery: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(20.dp)
            .background(Blender.header),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(width = 28.dp, height = 20.dp)
                .clickable(onClick = onAbout),
            contentAlignment = Alignment.Center,
        ) {
            CosmosIcon(Glyph.COSMOS_LOGO, modifier = Modifier.size(15.dp), tint = Blender.text)
        }

        MenubarMenu("File") { close ->
            MenuRow("New Project", onClick = { close(); state.newDocument() })
            MenuRow("Open Gallery…", onClick = { close(); onOpenGallery() })
            MenuRow("Save Project", shortcut = state.projectName, onClick = { close(); onSave() })
            MenuRow("Save As…", onClick = { close(); onSaveAs() })
            MenuSeparator()
            MenuRow("Share Project…", onClick = { close(); onShareProject() })
            MenuRow("Export Image…", enabled = state.document.layers.any { it.strokes.isNotEmpty() || it.drawings.isNotEmpty() }, onClick = { close(); onExportImage() })
            MenuSeparator()
            MenuRow("New Layer", onClick = { close(); state.addLayer() })
            MenuRow("New Material", onClick = { close(); state.addMaterial() })
            MenuSeparator()
            MenuRow("Import Reference Image", onClick = { close(); onImportImage() })
            MenuSeparator()
            MenuRow("Clear Layer", onClick = { close(); state.clearActiveLayer() })
        }
        MenubarMenu("Edit") { close ->
            MenuRow("Undo", shortcut = "Ctrl+Z", enabled = state.canUndo, onClick = {
                close()
                state.undo()
                canvas()?.refreshCurvePreview()
            })
            MenuRow("Redo", shortcut = "Ctrl+Shift+Z", enabled = state.canRedo, onClick = {
                close()
                state.redo()
                canvas()?.refreshCurvePreview()
            })
            MenuSeparator()
            MenuRow("Insert Drawing Key", onClick = { close(); state.insertDrawingKey() })
            MenuRow("Delete Drawing Key", onClick = { close(); state.deleteDrawingKey() })
            MenuRow("Insert Opacity Key", onClick = { close(); state.insertKeyframe() })
            MenuSeparator()
            MenuRow("Select All", onClick = { close(); state.selectAll() })
            MenuRow("Deselect All", onClick = { close(); state.deselectAll() })
            MenuRow("Delete Selected", enabled = state.selectedStrokeIds.isNotEmpty(), onClick = { close(); state.deleteSelected() })
            MenuSubmenu(
                label = "Cleanup",
                enabled = state.activeLayer()?.let { !it.locked && !it.isReference } == true,
            ) {
                MenuRow("Merge by Distance", onClick = {
                    close()
                    canvas()?.mergeCurveAnchorsByDistance()
                })
            }
        }
        MenubarMenu("Render") { close ->
            MenuRow("Frame All", onClick = { close(); canvas()?.frameAll() })
            MenuRow("Zoom In", onClick = { close(); canvas()?.zoomBy(1.25f) })
            MenuRow("Zoom Out", onClick = { close(); canvas()?.zoomBy(0.8f) })
            MenuRow("Reset View", onClick = { close(); canvas()?.resetView() })
        }
        MenubarMenu("Window") { close ->
            MenuRow(
                "Properties",
                checked = state.propertiesVisible,
                onClick = { close(); state.propertiesVisible = !state.propertiesVisible },
            )
            MenuRow(
                "Timeline",
                checked = state.timelineHeightDp > 80f,
                onClick = {
                    close()
                    state.timelineHeightDp = if (state.timelineHeightDp > 80f) 34f else 172f
                },
            )
            MenuRow(
                "Full Canvas",
                checked = state.fullCanvas,
                onClick = { close(); state.fullCanvas = !state.fullCanvas },
            )
        }
        MenubarMenu("Help") { close ->
            MenuRow("About Cosmos", onClick = { close(); onAbout() })
            MenuRow("Drawing Help", onClick = {
                close()
                state.notice = "One finger draws · two fingers pan and zoom"
            })
        }

        Spacer(modifier = Modifier.weight(1f))

        Text(
            text = state.projectName + if (state.isDirty) " *" else "",
            fontSize = 9.sp,
            color = if (state.isDirty) Blender.warning else Blender.textDim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 130.dp).padding(horizontal = 4.dp),
        )
        WorkspaceTab("2D Animation", active = !state.fullCanvas) { state.fullCanvas = false }
        WorkspaceTab("2D Full Canvas", active = state.fullCanvas) { state.fullCanvas = true }
        Spacer(modifier = Modifier.width(8.dp))
    }
}

@Composable
private fun WorkspaceTab(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(18.dp)
            .padding(horizontal = 2.dp)
            .background(if (active) Blender.headerLight else Color.Transparent, RoundedCornerShape(4.dp))
            .border(
                width = 1.dp,
                color = if (active) Blender.line else Color.Transparent,
                shape = RoundedCornerShape(4.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, fontSize = 10.sp, color = if (active) Blender.text else Blender.textDim)
    }
}

@Composable
private fun MenubarMenu(
    label: String,
    content: @Composable (close: () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        ChromeTextButton(
            label = label,
            active = open,
            height = 18.dp,
            fontSize = 10.sp,
            onClick = { open = true },
        )
        CosmosDropdown(
            expanded = open,
            onDismissRequest = { open = false },
            width = 220,
        ) {
            content { open = false }
        }
    }
}

@Composable
fun ViewportHeader(
    state: EditorState,
    canvas: () -> CanvasView?,
) {
    var modeOpen by remember { mutableStateOf(false) }
    var originOpen by remember { mutableStateOf(false) }
    var backgroundOpen by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp)
            .background(Blender.header),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box {
            HeaderDropdownButton(
                glyph = Glyph.BRUSH,
                label = if (state.editMode) "Edit Mode" else "Draw Mode",
                open = modeOpen,
                onClick = { modeOpen = true },
            )
            CosmosDropdown(
                expanded = modeOpen,
                onDismissRequest = { modeOpen = false },
                width = 190,
                offset = DpOffset(0.dp, 2.dp),
            ) {
                MenuRow("Draw Mode", checked = !state.editMode, onClick = {
                    modeOpen = false
                    state.setEditorMode(false)
                })
                MenuRow("Edit Mode", checked = state.editMode, onClick = {
                    modeOpen = false
                    state.setEditorMode(true)
                })
            }
        }

        MenubarMenu("View") { close ->
            MenuRow("Frame All", onClick = { close(); canvas()?.frameAll() })
            MenuRow("Reset View", onClick = { close(); canvas()?.resetView() })
            MenuRow("Zoom In", onClick = { close(); canvas()?.zoomBy(1.25f) })
            MenuRow("Zoom Out", onClick = { close(); canvas()?.zoomBy(0.8f) })
            MenuSeparator()
            MenuRow(
                "Properties",
                checked = state.propertiesVisible,
                onClick = { close(); state.propertiesVisible = !state.propertiesVisible },
            )
            MenuRow(
                "Full Canvas",
                checked = state.fullCanvas,
                onClick = { close(); state.fullCanvas = !state.fullCanvas },
            )
        }
        MenubarMenu("Select") { close ->
            MenuRow("Select All", onClick = { close(); state.selectAll() })
            MenuRow("Deselect All", onClick = { close(); state.deselectAll() })
            MenuRow("Delete Selected", enabled = state.selectedStrokeIds.isNotEmpty(), onClick = {
                close()
                state.deleteSelected()
            })
            MenuSeparator()
            MenuRow("Tweak", onClick = { close(); state.selectTool(Tool.SELECT_TWEAK) })
            MenuRow("Box", onClick = { close(); state.selectTool(Tool.SELECT_BOX) })
            MenuRow("Circle", onClick = { close(); state.selectTool(Tool.SELECT_CIRCLE) })
            MenuRow("Lasso", onClick = { close(); state.selectTool(Tool.SELECT_LASSO) })
        }
        MenubarMenu("Draw") { close ->
            MenuRow("Brush", onClick = { close(); state.selectTool(Tool.BRUSH) })
            MenuRow("Erase", onClick = { close(); state.selectTool(Tool.ERASE) })
            MenuRow("Fill", onClick = { close(); state.selectTool(Tool.FILL) })
            MenuRow("Trim", onClick = { close(); state.selectTool(Tool.TRIM) })
            MenuRow("Carver", onClick = { close(); state.selectTool(Tool.CARVER) })
            MenuRow("Interpolate", onClick = { close(); state.selectTool(Tool.INTERPOLATE) })
            MenuSeparator()
            MenuRow("Clear Drawing", onClick = { close(); state.clearActiveLayer() })
            MenuRow("Undo", enabled = state.canUndo, onClick = {
                close()
                state.undo()
                canvas()?.refreshCurvePreview()
            })
        }
        MenubarMenu("Stroke") { close ->
            MenuRow("Increase Size", onClick = { close(); state.brushSize = (state.brushSize + 1f).coerceAtMost(48f) })
            MenuRow("Decrease Size", onClick = { close(); state.brushSize = (state.brushSize - 1f).coerceAtLeast(1f) })
            MenuRow(
                "Pressure",
                checked = state.pressureEnabled,
                onClick = { close(); state.pressureEnabled = !state.pressureEnabled },
            )
            MenuRow("Next Material", onClick = { close(); state.cycleMaterial(1) })
        }

        Spacer(modifier = Modifier.weight(1f))

        Box {
            HeaderDropdownButton(
                glyph = Glyph.MONITOR,
                label = state.canvasBackground.label,
                open = backgroundOpen,
                onClick = { backgroundOpen = true },
            )
            CosmosDropdown(
                expanded = backgroundOpen,
                onDismissRequest = { backgroundOpen = false },
                width = 170,
            ) {
                for (backdrop in CanvasBackground.values()) {
                    MenuRow(
                        label = backdrop.label,
                        checked = state.canvasBackground == backdrop,
                        onClick = {
                            backgroundOpen = false
                            state.canvasBackground = backdrop
                        },
                    )
                }
            }
        }

        Box {
            HeaderDropdownButton(
                glyph = Glyph.SHAPE_CIRCLE,
                label = "Origin",
                open = originOpen,
                onClick = { originOpen = true },
            )
            CosmosDropdown(
                expanded = originOpen,
                onDismissRequest = { originOpen = false },
                width = 200,
            ) {
                MenuRow("World Origin", onClick = {
                    originOpen = false
                    canvas()?.resetView()
                })
                MenuRow("Drawing Extents", onClick = {
                    originOpen = false
                    canvas()?.frameAll()
                })
            }
        }
        Spacer(modifier = Modifier.width(4.dp))
    }
}

@Composable
fun DatablockHeader(state: EditorState, canvas: () -> CanvasView?) {
    var brushOpen by remember { mutableStateOf(false) }
    var materialOpen by remember { mutableStateOf(false) }
    val material = state.activeMaterial()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(24.dp)
            .background(Blender.header),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Spacer(modifier = Modifier.width(3.dp))

        Box {
            DatablockButton(
                glyph = Glyph.BRUSH,
                label = "* ${state.activeBrushName}",
                width = 138.dp,
                open = brushOpen,
                onClick = { brushOpen = true },
            )
            CosmosDropdown(
                expanded = brushOpen,
                onDismissRequest = { brushOpen = false },
                width = 190,
            ) {
                for (brush in state.brushes) {
                    MenuRow(
                        label = brush.name,
                        shortcut = "${brush.size.toInt()} px",
                        checked = state.activeBrushName == brush.name,
                        onClick = {
                            state.setBrush(brush.name)
                            brushOpen = false
                        },
                    )
                }
            }
        }

        Box {
            DatablockButton(
                glyph = Glyph.MATERIAL,
                label = material?.name ?: "No Material",
                width = 164.dp,
                open = materialOpen,
                onClick = { materialOpen = true },
                swatch = material?.let {
                    if (it.strokeEnabled) it.strokeColorArgb else it.fillColorArgb
                },
            )
            MaterialPopup(state, expanded = materialOpen, onDismiss = { materialOpen = false })
        }

        Spacer(modifier = Modifier.width(4.dp))

        IconToggle(
            glyph = Glyph.BRUSH,
            active = material?.strokeEnabled == true,
            onClick = {
                state.updateActiveMaterial { it.copy(strokeEnabled = !it.strokeEnabled) }
            },
        )
        IconToggle(
            glyph = Glyph.FILL,
            active = material?.fillEnabled == true,
            onClick = {
                state.updateActiveMaterial { it.copy(fillEnabled = !it.fillEnabled) }
            },
        )
        IconToggle(
            glyph = if (material?.visible == true) Glyph.EYE else Glyph.EYE_OFF,
            active = material?.visible == true,
            onClick = {
                state.updateActiveMaterial { it.copy(visible = !it.visible) }
            },
        )

        Spacer(modifier = Modifier.weight(1f))

        Text(text = "Size", fontSize = 9.sp, color = Blender.textDim)
        NumberField(
            value = state.brushSize,
            onChange = { state.brushSize = it },
            modifier = Modifier.width(88.dp),
            min = 1f,
            max = 48f,
            step = 1f,
            decimals = 1,
        )
        Spacer(modifier = Modifier.width(4.dp))
    }
}

@Composable
private fun HeaderDropdownButton(
    glyph: Glyph,
    label: String,
    open: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .height(18.dp)
            .background(if (open) Blender.fieldHover else Blender.headerLight, RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        CosmosIcon(glyph, modifier = Modifier.size(12.dp), tint = Blender.text)
        Text(text = label, fontSize = 10.sp, color = Blender.text)
        CosmosIcon(Glyph.CHEVRON_DOWN, modifier = Modifier.size(8.dp), tint = Blender.textDim)
    }
}

@Composable
private fun DatablockButton(
    glyph: Glyph,
    label: String,
    width: androidx.compose.ui.unit.Dp,
    open: Boolean,
    onClick: () -> Unit,
    swatch: Int? = null,
) {
    Row(
        modifier = Modifier
            .width(width)
            .height(20.dp)
            .background(if (open) Blender.fieldHover else Blender.field, RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (swatch != null) {
            Box(
                modifier = Modifier
                    .size(11.dp)
                    .background(Color(swatch), CircleShape)
                    .border(1.dp, Blender.border, CircleShape),
            )
        } else {
            CosmosIcon(glyph, modifier = Modifier.size(12.dp), tint = Blender.textDim)
        }
        Text(
            text = label,
            fontSize = 10.sp,
            color = Blender.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        CosmosIcon(Glyph.CHEVRON_DOWN, modifier = Modifier.size(9.dp), tint = Blender.textDim)
    }
}

@Composable
private fun IconToggle(glyph: Glyph, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(18.dp)
            .background(if (active) Blender.field else Color.Transparent, RoundedCornerShape(4.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        CosmosIcon(
            glyph = glyph,
            modifier = Modifier.size(12.dp),
            tint = if (active) Blender.text else Blender.textFaint,
        )
    }
}

@Composable
private fun MaterialPopup(
    state: EditorState,
    expanded: Boolean,
    onDismiss: () -> Unit,
) {
    val material = state.activeMaterial()
    var renameTarget by remember { mutableStateOf<Material?>(null) }
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier
            .width(392.dp)
            .background(Blender.popup),
        properties = PopupProperties(focusable = true),
    ) {
        Column(
            modifier = Modifier
                .padding(8.dp)
                .heightIn(max = 286.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Row {
                Column(modifier = Modifier.weight(1f)) {
                    if (state.document.materials.isEmpty()) {
                        Text(
                            text = "No materials yet",
                            fontSize = 11.sp,
                            color = Blender.textFaint,
                            modifier = Modifier.padding(vertical = 6.dp),
                        )
                    }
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
                            onRename = { renameTarget = m },
                        )
                    }
                }
                Column(
                    modifier = Modifier.width(34.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .background(Blender.field, RoundedCornerShape(3.dp))
                            .clickable { onDismiss() },
                        contentAlignment = Alignment.Center,
                    ) {
                        CosmosIcon(Glyph.CHEVRON_DOWN, modifier = Modifier.size(12.dp), tint = Blender.textDim)
                    }
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .background(Blender.field, RoundedCornerShape(3.dp))
                            .clickable { state.moveMaterial(-1) },
                        contentAlignment = Alignment.Center,
                    ) {
                        CosmosIcon(Glyph.ARROW_UP, modifier = Modifier.size(13.dp), tint = Blender.textDim)
                    }
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .background(Blender.field, RoundedCornerShape(3.dp))
                            .clickable { state.moveMaterial(1) },
                        contentAlignment = Alignment.Center,
                    ) {
                        CosmosIcon(Glyph.ARROW_DOWN, modifier = Modifier.size(13.dp), tint = Blender.textDim)
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Blender.line))
            Spacer(modifier = Modifier.height(6.dp))

            if (material != null) {
                ColorField(
                    label = "Stroke Color:",
                    color = material.strokeColorArgb,
                    onChange = { c ->
                        state.updateActiveMaterialColor { it.copy(strokeColorArgb = c) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    onChangeEnd = { state.endColorEdit() },
                )
                Spacer(modifier = Modifier.height(8.dp))
                ColorField(
                    label = "Fill Color:",
                    color = material.fillColorArgb,
                    onChange = { c ->
                        state.updateActiveMaterialColor { it.copy(fillColorArgb = c) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    onChangeEnd = { state.endColorEdit() },
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .background(Color(material.strokeColorArgb), CircleShape)
                            .border(1.dp, Blender.border, CircleShape),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = "Stroke",
                            fontSize = 9.sp,
                            color = Blender.textFaint,
                        )
                        Text(
                            text = material.strokeColorArgb.toInt().toString(16).padStart(6, '0').uppercase(),
                            fontSize = 10.sp,
                            color = Blender.textDim,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .background(Color(material.fillColorArgb), CircleShape)
                            .border(1.dp, Blender.border, CircleShape),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = "Fill",
                            fontSize = 9.sp,
                            color = Blender.textFaint,
                        )
                        Text(
                            text = material.fillColorArgb.toInt().toString(16).padStart(6, '0').uppercase(),
                            fontSize = 10.sp,
                            color = Blender.textDim,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                NumberField(
                    value = material.strokeAlpha,
                    onChange = { c ->
                        state.updateActiveMaterial { it.copy(strokeAlpha = c.coerceIn(0f, 1f)) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    min = 0f,
                    max = 1f,
                    step = 0.05f,
                    decimals = 2,
                    suffix = "",
                )
                Text(
                    text = "Stroke opacity",
                    fontSize = 9.sp,
                    color = Blender.textFaint,
                )
                Spacer(modifier = Modifier.height(4.dp))
                NumberField(
                    value = material.fillAlpha,
                    onChange = { c ->
                        state.updateActiveMaterial { it.copy(fillAlpha = c.coerceIn(0f, 1f)) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    min = 0f,
                    max = 1f,
                    step = 0.05f,
                    decimals = 2,
                    suffix = "",
                )
                Text(
                    text = "Fill opacity",
                    fontSize = 9.sp,
                    color = Blender.textFaint,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChromeTextButton("New", active = true) { state.addMaterial() }
                    ChromeTextButton("Duplicate") { state.duplicateActiveMaterial() }
                    ChromeTextButton("Delete") { state.removeActiveMaterial() }
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = "${state.document.materials.size} materials",
                        fontSize = 10.sp,
                        color = Blender.textFaint,
                    )
                }
            } else {
                ChromeTextButton("New Material", active = true) { state.addMaterial() }
            }
        }
    }

    val renaming = renameTarget
    if (renaming != null) {
        RenameDialog(
            title = "Rename Material",
            initial = renaming.name,
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                state.renameMaterial(renaming.id, name)
                renameTarget = null
            },
        )
    }
}

@Composable
fun MaterialRow(
    name: String,
    preview: Int,
    selected: Boolean,
    visible: Boolean,
    locked: Boolean,
    strokeEnabled: Boolean = true,
    fillEnabled: Boolean = false,
    onSelect: () -> Unit,
    onToggleVisible: () -> Unit,
    onToggleLock: () -> Unit,
    onRename: (() -> Unit)? = null,
    indentDp: Int = 0,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(32.dp)
            .background(if (selected) Blender.accent else Color.Transparent, RoundedCornerShape(3.dp))
            .clickable(onClick = onSelect)
            .padding(start = (5 + indentDp).dp, end = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .background(Color(preview), CircleShape)
                .border(1.dp, Blender.border, CircleShape),
        )
        Text(
            text = name,
            fontSize = 12.sp,
            color = if (selected) Blender.accentText else Blender.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        // Stroke/Fill indicator (Blender-style symbol)
        Row(
            modifier = Modifier.size(22.dp),
            horizontalArrangement = Arrangement.spacedBy(1.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (strokeEnabled) {
                CosmosIcon(
                    glyph = Glyph.SHAPE_LINE,
                    modifier = Modifier.size(10.dp),
                    tint = Blender.textDim,
                )
            }
            if (fillEnabled) {
                CosmosIcon(
                    glyph = Glyph.FILL,
                    modifier = Modifier.size(10.dp),
                    tint = Blender.textDim,
                )
            }
        }
        if (onRename != null) {
            Box(
                modifier = Modifier.size(20.dp).clickable(onClick = onRename),
                contentAlignment = Alignment.Center,
            ) {
                CosmosIcon(
                    glyph = Glyph.EDIT,
                    modifier = Modifier.size(11.dp),
                    tint = if (selected) Blender.accentText else Blender.textDim,
                )
            }
        }
        Box(
            modifier = Modifier.size(22.dp).clickable(onClick = onToggleVisible),
            contentAlignment = Alignment.Center,
        ) {
            CosmosIcon(
                glyph = if (visible) Glyph.EYE else Glyph.EYE_OFF,
                modifier = Modifier.size(14.dp),
                tint = if (selected) Blender.accentText else Blender.textDim,
            )
        }
        Box(
            modifier = Modifier.size(22.dp).clickable(onClick = onToggleLock),
            contentAlignment = Alignment.Center,
        ) {
            CosmosIcon(
                glyph = if (locked) Glyph.LOCK else Glyph.UNLOCK,
                modifier = Modifier.size(13.dp),
                tint = if (selected) Blender.accentText else Blender.textDim,
            )
        }
    }
}

@Composable
fun AboutDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(340.dp)
                .background(Blender.popup, RoundedCornerShape(8.dp))
                .border(1.dp, Blender.border, RoundedCornerShape(8.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = "Cosmos", fontSize = 18.sp, color = Blender.text)
            Text(
                text = "2.5D grease-pencil drawing and armature rigging for Android.",
                fontSize = 12.sp,
                color = Blender.textDim,
            )
            Text(
                text = "Clean-room implementation. Behaviour and maths are recreated from the public Blender 5.3 manual; no Blender or Moho code or assets are used. All icons are drawn by Cosmos.",
                fontSize = 11.sp,
                color = Blender.textDim,
            )
            Text(text = "Version 0.3 · 18 tools · drawing keys, Trim, Carver, Interpolate", fontSize = 10.sp, color = Blender.textFaint)
            Spacer(modifier = Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.End) {
                ChromeTextButton("Close", active = true, onClick = onDismiss)
            }
        }
    }
}
