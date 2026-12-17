package com.abhiproooo.cosmos.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.PopupProperties

/** Blender's dark theme palette, recreated as Cosmos chrome colours. */
object Blender {
    val window = Color(0xFF1D1D1D)
    val header = Color(0xFF2B2B2B)
    val headerLight = Color(0xFF333333)
    val panel = Color(0xFF242424)
    val popup = Color(0xFF1F1F1F)
    val field = Color(0xFF3C3C3C)
    val fieldHover = Color(0xFF484848)
    val border = Color(0xFF111111)
    val line = Color(0xFF3A3A3A)
    val text = Color(0xFFE6E6E6)
    val textDim = Color(0xFFA8A8A8)
    val textFaint = Color(0xFF7A7A7A)
    val accent = Color(0xFF4772B3)
    val accentLight = Color(0xFF5B8AC9)
    val accentText = Color(0xFFF2F5FA)
    val warning = Color(0xFFFFB74D)
}

val BodyStyle = TextStyle(
    color = Blender.text,
    fontSize = 12.sp,
    fontWeight = FontWeight.Normal,
)

@Composable
fun ChromeTextButton(
    label: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    enabled: Boolean = true,
    height: Dp = 24.dp,
    fontSize: TextUnit = 12.sp,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .height(height)
            .background(if (active) Blender.accent else Color.Transparent, RoundedCornerShape(4.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = fontSize,
            color = if (!enabled) Blender.textFaint else if (active) Blender.accentText else Blender.text,
            maxLines = 1,
        )
    }
}

/** Shared dropdown surface and item row, used by every menu in the app. */
@Composable
fun CosmosDropdown(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    width: Int = 220,
    offset: DpOffset = DpOffset(0.dp, 2.dp),
    content: @Composable () -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier.width(width.dp).background(Blender.popup),
        offset = offset,
        properties = PopupProperties(focusable = true),
    ) {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            content()
        }
    }
}

@Composable
fun MenuRow(
    label: String,
    shortcut: String? = null,
    checked: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .height(26.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(16.dp)) {
            if (checked) {
                CosmosIcon(Glyph.CHECK, modifier = Modifier.size(13.dp), tint = Blender.accentText)
            }
        }
        Text(
            text = label,
            fontSize = 12.sp,
            color = if (enabled) Blender.text else Blender.textFaint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (shortcut != null) {
            Text(text = shortcut, fontSize = 10.sp, color = Blender.textFaint)
        }
    }
}

/**
 * Inline expandable submenu inside a dropdown. Avoids a nested popup so it
 * behaves reliably on touch; the parent menu stays open while it is expanded.
 */
@Composable
fun MenuSubmenu(
    label: String,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    MenuRow(
        label = label,
        shortcut = if (open) "▾" else "▸",
        enabled = enabled,
        onClick = { open = !open },
    )
    if (open && enabled) {
        Column(modifier = Modifier.padding(start = 12.dp)) {
            content()
        }
    }
}

@Composable
fun MenuSeparator() {
    Spacer(
        modifier = Modifier
            .padding(vertical = 4.dp, horizontal = 8.dp)
            .height(1.dp)
            .fillMaxWidth()
            .background(Blender.line),
    )
}

/**
 * Blender-style numeric field: steppers plus tap-to-type. No slider.
 */
@Composable
fun NumberField(
    value: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    min: Float = 0f,
    max: Float = 1f,
    step: Float = 0.05f,
    decimals: Int = 3,
    suffix: String = "",
) {
    var editing by remember { mutableStateOf(false) }
    val shown = formatNumber(value, decimals) + suffix

    Row(
        modifier = modifier
            .height(24.dp)
            .background(Blender.field, RoundedCornerShape(3.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(width = 20.dp, height = 24.dp)
                .clickable { onChange((value - step).coerceIn(min, max)) },
            contentAlignment = Alignment.Center,
        ) {
            CosmosIcon(Glyph.MINUS, modifier = Modifier.size(10.dp), tint = Blender.textDim)
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .height(24.dp)
                .clickable { editing = true },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = shown,
                fontSize = 12.sp,
                color = Blender.text,
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
        }
        Box(
            modifier = Modifier
                .size(width = 20.dp, height = 24.dp)
                .clickable { onChange((value + step).coerceIn(min, max)) },
            contentAlignment = Alignment.Center,
        ) {
            CosmosIcon(Glyph.PLUS, modifier = Modifier.size(10.dp), tint = Blender.textDim)
        }
    }

    if (editing) {
        NumberDialog(
            initial = value,
            title = "Set value",
            onDismiss = { editing = false },
            onConfirm = {
                onChange(it.coerceIn(min, max))
                editing = false
            },
        )
    }
}

@Composable
private fun NumberDialog(
    initial: Float,
    title: String,
    onDismiss: () -> Unit,
    onConfirm: (Float) -> Unit,
) {
    var text by remember { mutableStateOf(trimNumber(initial)) }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(240.dp)
                .background(Blender.popup, RoundedCornerShape(6.dp))
                .border(1.dp, Blender.border, RoundedCornerShape(6.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = title, fontSize = 13.sp, color = Blender.text)
            Box(
                modifier = Modifier
                    .height(28.dp)
                    .background(Blender.field, RoundedCornerShape(3.dp))
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    textStyle = TextStyle(color = Blender.text, fontSize = 13.sp),
                    singleLine = true,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChromeTextButton("Cancel", modifier = Modifier.weight(1f), onClick = onDismiss)
                ChromeTextButton(
                    "OK",
                    modifier = Modifier.weight(1f),
                    active = true,
                    onClick = { onConfirm(text.toFloatOrNull() ?: initial) },
                )
            }
        }
    }
}

/** Small colour bar with an inline palette, used for stroke and fill colour. */
@Composable
fun ColorField(
    label: String,
    color: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    Column(modifier = modifier) {
        Text(text = label, fontSize = 12.sp, color = Blender.textDim)
        Spacer(modifier = Modifier.height(3.dp))
        Box(
            modifier = Modifier
                .height(24.dp)
                .background(Color(color), RoundedCornerShape(3.dp))
                .border(1.dp, Blender.border, RoundedCornerShape(3.dp))
                .clickable { open = !open },
        )
        if (open) {
            Spacer(modifier = Modifier.height(6.dp))
            PaletteRow(selected = color, onPick = { onChange(it); open = false })
        }
    }
}

@Composable
fun PaletteRow(selected: Int, onPick: (Int) -> Unit) {
    val colors = listOf(
        0xFF141414.toInt(),
        0xFFFFFFFF.toInt(),
        0xFFB9BEC6.toInt(),
        0xFF9E2B2B.toInt(),
        0xFFE0702A.toInt(),
        0xFFE0C22A.toInt(),
        0xFF4E9A45.toInt(),
        0xFF2A9C96.toInt(),
        0xFF2C5FBF.toInt(),
        0xFF6C4BB6.toInt(),
        0xFFC24B93.toInt(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        for (c in colors) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .background(Color(c), RoundedCornerShape(3.dp))
                    .border(
                        width = if (c == selected) 2.dp else 1.dp,
                        color = if (c == selected) Blender.accentLight else Blender.border,
                        shape = RoundedCornerShape(3.dp),
                    )
                    .clickable { onPick(c) },
            )
        }
    }
}

fun formatNumber(value: Float, decimals: Int): String =
    if (decimals <= 0) value.toInt().toString() else "%.${decimals}f".format(value)

fun trimNumber(value: Float): String {
    val s = "%.3f".format(value)
    return s.trimEnd('0').trimEnd('.')
}
