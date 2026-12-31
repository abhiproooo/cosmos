package com.abhiproooo.cosmos.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abhiproooo.cosmos.app.EditorState
import com.abhiproooo.cosmos.app.Tool

/**
 * Blender's left tool rail. Seven buttons expose fifteen tools: the two group
 * buttons switch face (Select and Shape) and open a list on their caret.
 * Every tool behind them is implemented in the canvas.
 *
 * v0.3 adds the three draw tools that were previously hidden: Trim, Carver and
 * Interpolate, for eighteen working tools in total.
 */
@Composable
fun ToolRail(state: EditorState, modifier: Modifier = Modifier) {
    var selectOpen by remember { mutableStateOf(false) }
    var shapeOpen by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier
            .width(42.dp)
            .fillMaxHeight()
            .background(Blender.panel),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scroll),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Top,
        ) {
            Spacer(modifier = Modifier.height(4.dp))
            RailButton(
            glyph = Glyph.CURSOR,
            active = state.activeTool == Tool.CURSOR,
            onClick = { state.selectTool(Tool.CURSOR) },
        )

        Box {
            RailButton(
                glyph = glyphFor(state.activeSelectTool),
                active = state.activeTool.isSelect,
                onClick = { state.selectTool(state.activeSelectTool) },
                onCaret = { selectOpen = true },
            )
            ToolGroupMenu(
                expanded = selectOpen,
                onDismiss = { selectOpen = false },
                tools = Tool.selectTools,
                active = state.activeSelectTool,
                onPick = {
                    state.activeSelectTool = it
                    state.selectTool(it)
                    selectOpen = false
                },
            )
        }

        RailGap()

        RailButton(
            glyph = Glyph.BRUSH,
            active = state.activeTool == Tool.BRUSH,
            onClick = { state.selectTool(Tool.BRUSH) },
        )
        RailButton(
            glyph = Glyph.ERASE,
            active = state.activeTool == Tool.ERASE,
            onClick = { state.selectTool(Tool.ERASE) },
        )
        RailButton(
            glyph = Glyph.FILL,
            active = state.activeTool == Tool.FILL,
            onClick = { state.selectTool(Tool.FILL) },
        )
        RailButton(
            glyph = Glyph.TRIM,
            active = state.activeTool == Tool.TRIM,
            onClick = { state.selectTool(Tool.TRIM) },
        )
        RailButton(
            glyph = Glyph.CARVER,
            active = state.activeTool == Tool.CARVER,
            onClick = { state.selectTool(Tool.CARVER) },
        )

        RailGap()

        Box {
            RailButton(
                glyph = glyphFor(state.activeShapeTool),
                active = state.activeTool.isShape,
                onClick = { state.selectTool(state.activeShapeTool) },
                onCaret = { shapeOpen = true },
            )
            ToolGroupMenu(
                expanded = shapeOpen,
                onDismiss = { shapeOpen = false },
                tools = Tool.shapeTools,
                active = state.activeShapeTool,
                onPick = {
                    state.activeShapeTool = it
                    state.selectTool(it)
                    shapeOpen = false
                },
            )
        }

        RailButton(
            glyph = Glyph.EYEDROPPER,
            active = state.activeTool == Tool.EYEDROPPER,
            onClick = { state.selectTool(Tool.EYEDROPPER) },
        )
        RailButton(
            glyph = Glyph.INTERPOLATE,
            active = state.activeTool == Tool.INTERPOLATE,
            onClick = { state.selectTool(Tool.INTERPOLATE) },
        )
        RailButton(
            glyph = Glyph.SMOOTH_BRUSH,
            active = state.activeTool == Tool.SMOOTH_BRUSH,
            onClick = { state.selectTool(Tool.SMOOTH_BRUSH) },
        )

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "${Tool.total}",
                fontSize = 8.sp,
                color = Blender.textFaint,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }

        if (scroll.maxValue > 0) {
            val viewportPx = with(density) { maxHeight.toPx() }
            val fraction = (viewportPx / (viewportPx + scroll.maxValue)).coerceIn(0.1f, 1f)
            val thumbHeight = maxHeight * fraction
            val offset = (maxHeight - thumbHeight) * (scroll.value.toFloat() / scroll.maxValue)
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(y = offset)
                    .width(2.dp)
                    .height(thumbHeight)
                    .background(Blender.textFaint.copy(alpha = 0.55f), RoundedCornerShape(1.dp)),
            )
        }
    }
}

@Composable
private fun RailGap() {
    Spacer(modifier = Modifier.height(6.dp))
}

@Composable
private fun RailButton(
    glyph: Glyph,
    active: Boolean,
    onClick: () -> Unit,
    onCaret: (() -> Unit)? = null,
) {
    Box(
        modifier = Modifier
            .padding(vertical = 2.dp)
            .size(width = 38.dp, height = 34.dp)
            .background(
                if (active) Blender.accent else Blender.header,
                RoundedCornerShape(5.dp),
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        CosmosIcon(
            glyph = glyph,
            modifier = Modifier.size(18.dp),
            tint = if (active) Blender.accentText else Blender.text,
        )
        if (onCaret != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(15.dp)
                    .clickable(onClick = onCaret),
                contentAlignment = Alignment.Center,
            ) {
                CosmosIcon(
                    glyph = Glyph.CHEVRON_DOWN,
                    modifier = Modifier.size(9.dp),
                    tint = if (active) Blender.accentText else Blender.textDim,
                )
            }
        }
    }
}

@Composable
private fun ToolGroupMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    tools: List<Tool>,
    active: Tool,
    onPick: (Tool) -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        offset = DpOffset(42.dp, (-8).dp),
        modifier = Modifier
            .width(190.dp)
            .background(Blender.popup),
    ) {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            for (tool in tools) {
                val selected = tool == active
                Row(
                    modifier = Modifier
                        .height(30.dp)
                        .background(if (selected) Blender.accent else Blender.popup)
                        .clickable { onPick(tool) }
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CosmosIcon(
                        glyph = glyphFor(tool),
                        modifier = Modifier.size(16.dp),
                        tint = if (selected) Blender.accentText else Blender.text,
                    )
                    Text(
                        text = tool.label,
                        fontSize = 12.sp,
                        color = if (selected) Blender.accentText else Blender.text,
                        modifier = Modifier.weight(1f),
                    )
                    if (selected) {
                        CosmosIcon(
                            glyph = Glyph.CHECK,
                            modifier = Modifier.size(12.dp),
                            tint = Blender.accentText,
                        )
                    }
                }
            }
        }
    }
}

fun glyphFor(tool: Tool): Glyph = when (tool) {
    Tool.CURSOR -> Glyph.CURSOR
    Tool.SELECT_TWEAK -> Glyph.SELECT_TWEAK
    Tool.SELECT_BOX -> Glyph.SELECT_BOX
    Tool.SELECT_CIRCLE -> Glyph.SELECT_CIRCLE
    Tool.SELECT_LASSO -> Glyph.SELECT_LASSO
    Tool.BRUSH -> Glyph.BRUSH
    Tool.ERASE -> Glyph.ERASE
    Tool.FILL -> Glyph.FILL
    Tool.AIRBRUSH -> Glyph.FILL
    Tool.SHAPE_BOX -> Glyph.SHAPE_BOX
    Tool.SHAPE_CIRCLE -> Glyph.SHAPE_CIRCLE
    Tool.SHAPE_LINE -> Glyph.SHAPE_LINE
    Tool.SHAPE_POLYLINE -> Glyph.SHAPE_POLYLINE
    Tool.SHAPE_CURVE -> Glyph.SHAPE_CURVE
    Tool.EYEDROPPER -> Glyph.EYEDROPPER
    Tool.TRIM -> Glyph.TRIM
    Tool.CARVER -> Glyph.CARVER
    Tool.INTERPOLATE -> Glyph.INTERPOLATE
    Tool.SMOOTH_BRUSH -> Glyph.SMOOTH_BRUSH
}
