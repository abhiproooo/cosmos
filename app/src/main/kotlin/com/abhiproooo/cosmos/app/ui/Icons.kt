package com.abhiproooo.cosmos.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp

/** Every icon in Cosmos is drawn here; no third-party icon assets are used. */
enum class Glyph {
    CURSOR,
    SELECT_TWEAK,
    SELECT_BOX,
    SELECT_CIRCLE,
    SELECT_LASSO,
    BRUSH,
    SMOOTH_BRUSH,
    ERASE,
    FILL,
    SHAPE_BOX,
    SHAPE_CIRCLE,
    SHAPE_LINE,
    SHAPE_POLYLINE,
    SHAPE_CURVE,
    EYEDROPPER,
    TRIM,
    CARVER,
    INTERPOLATE,
    EYE,
    EYE_OFF,
    ONION,
    LOCK,
    UNLOCK,
    PLUS,
    MINUS,
    CHEVRON_DOWN,
    CHEVRON_UP,
    CHEVRON_LEFT,
    CHEVRON_RIGHT,
    PLAY,
    PAUSE,
    UNDO,
    REDO,
    TRASH,
    LAYER,
    OBJECT,
    MATERIAL,
    SETTINGS,
    MONITOR,
    KEYFRAME,
    EDIT,
    CHECK,
    SEARCH,
    DOTS,
    ARROW_UP,
    ARROW_DOWN,
    COSMOS_LOGO,
    SHARE,
    EXPORT,
}

@Composable
fun CosmosIcon(
    glyph: Glyph,
    modifier: Modifier = Modifier,
    tint: Color = Blender.text,
) {
    Canvas(modifier) {
        val s = size.minDimension
        val w = (s * 0.085f).coerceAtLeast(1.1.dp.toPx())
        drawGlyph(glyph, tint, s, w)
    }
}

private fun DrawScope.drawGlyph(glyph: Glyph, tint: Color, s: Float, w: Float) {
    fun p(x: Float, y: Float) = Offset(x * s, y * s)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float = w) =
        drawLine(tint, p(x1, y1), p(x2, y2), width, StrokeCap.Round)
    fun circle(cx: Float, cy: Float, r: Float, filled: Boolean = false) {
        if (filled) {
            drawCircle(tint, r * s, p(cx, cy))
        } else {
            drawCircle(tint, r * s, p(cx, cy), style = Stroke(width = w))
        }
    }
    fun rect(x: Float, y: Float, ww: Float, hh: Float, filled: Boolean = false) {
        if (filled) {
            drawRect(tint, p(x, y), Size(ww * s, hh * s))
        } else {
            drawRect(tint, p(x, y), Size(ww * s, hh * s), style = Stroke(width = w))
        }
    }
    fun path(block: Path.() -> Unit, filled: Boolean = false) {
        val path = Path()
        path.block()
        if (filled) drawPath(path, tint) else drawPath(path, tint, style = Stroke(width = w, cap = StrokeCap.Round))
    }
    fun dashedRect(x: Float, y: Float, ww: Float, hh: Float) {
        val dash = ww * 0.18f
        val gap = ww * 0.09f
        var d = 0f
        while (d < ww) {
            val end = (d + dash).coerceAtMost(ww)
            line(x + d, y, x + end, y)
            line(x + d, y + hh, x + end, y + hh)
            d += dash + gap
        }
        d = 0f
        while (d < hh) {
            val end = (d + dash).coerceAtMost(hh)
            line(x, y + d, x, y + end)
            line(x + ww, y + d, x + ww, y + end)
            d += dash + gap
        }
    }

    when (glyph) {
        Glyph.CURSOR, Glyph.SELECT_TWEAK -> {
            if (glyph == Glyph.SELECT_TWEAK) dashedRect(0.12f, 0.12f, 0.76f, 0.76f)
            path({
                moveTo(0.30f * s, 0.14f * s)
                lineTo(0.30f * s, 0.76f * s)
                lineTo(0.47f * s, 0.60f * s)
                lineTo(0.57f * s, 0.84f * s)
                lineTo(0.68f * s, 0.78f * s)
                lineTo(0.58f * s, 0.55f * s)
                lineTo(0.76f * s, 0.52f * s)
                close()
            }, filled = true)
        }

        Glyph.SELECT_BOX -> dashedRect(0.15f, 0.15f, 0.70f, 0.70f)

        Glyph.SELECT_CIRCLE -> {
            for (i in 0 until 8) {
                drawArc(
                    color = tint,
                    startAngle = i * 45f + 8f,
                    sweepAngle = 29f,
                    useCenter = false,
                    topLeft = p(0.15f, 0.15f),
                    size = Size(0.70f * s, 0.70f * s),
                    style = Stroke(width = w, cap = StrokeCap.Round),
                )
            }
        }

        Glyph.SELECT_LASSO -> path({
            moveTo(0.18f * s, 0.52f * s)
            cubicTo(0.14f * s, 0.22f * s, 0.62f * s, 0.10f * s, 0.80f * s, 0.32f * s)
            cubicTo(0.96f * s, 0.52f * s, 0.72f * s, 0.74f * s, 0.48f * s, 0.70f * s)
            cubicTo(0.34f * s, 0.68f * s, 0.28f * s, 0.62f * s, 0.30f * s, 0.54f * s)
        })
            .also {
                line(0.36f, 0.72f, 0.28f, 0.90f)
            }

        Glyph.BRUSH -> {
            path({
                moveTo(0.24f * s, 0.78f * s)
                lineTo(0.62f * s, 0.36f * s)
                lineTo(0.76f * s, 0.50f * s)
                lineTo(0.36f * s, 0.88f * s)
                close()
            })
            path({
                moveTo(0.16f * s, 0.88f * s)
                lineTo(0.24f * s, 0.74f * s)
                lineTo(0.38f * s, 0.88f * s)
                close()
            }, filled = true)
            line(0.64f, 0.30f, 0.72f, 0.22f)
        }

        Glyph.SMOOTH_BRUSH -> {
            // A flowing smooth curve with a small droplet, distinct from the
            // angled paintbrush icon used by Brush and Airbrush.
            path({
                moveTo(0.16f * s, 0.62f * s)
                cubicTo(0.30f * s, 0.34f * s, 0.42f * s, 0.86f * s, 0.56f * s, 0.58f * s)
                cubicTo(0.66f * s, 0.38f * s, 0.78f * s, 0.48f * s, 0.86f * s, 0.34f * s)
            })
            circle(0.24f, 0.78f, 0.065f, filled = true)
            line(0.72f, 0.70f, 0.84f, 0.70f)
            line(0.78f, 0.64f, 0.78f, 0.76f)
        }

        Glyph.ERASE -> {
            path({
                moveTo(0.20f * s, 0.60f * s)
                lineTo(0.50f * s, 0.26f * s)
                lineTo(0.80f * s, 0.52f * s)
                lineTo(0.50f * s, 0.86f * s)
                close()
            })
            line(0.32f, 0.88f, 0.74f, 0.88f)
        }

        Glyph.FILL -> {
            path({
                moveTo(0.22f * s, 0.52f * s)
                lineTo(0.52f * s, 0.24f * s)
                lineTo(0.82f * s, 0.54f * s)
                lineTo(0.52f * s, 0.82f * s)
                close()
            })
            line(0.32f, 0.40f, 0.52f, 0.20f)
            circle(0.80f, 0.74f, 0.07f, filled = true)
            circle(0.86f, 0.86f, 0.04f, filled = true)
        }

        Glyph.SHAPE_BOX -> rect(0.18f, 0.18f, 0.64f, 0.64f)

        Glyph.SHAPE_CIRCLE -> circle(0.5f, 0.5f, 0.32f)

        Glyph.SHAPE_LINE -> {
            line(0.20f, 0.80f, 0.80f, 0.20f)
            circle(0.20f, 0.80f, 0.06f, filled = true)
            circle(0.80f, 0.20f, 0.06f, filled = true)
        }

        Glyph.SHAPE_POLYLINE -> {
            line(0.14f, 0.72f, 0.38f, 0.30f)
            line(0.38f, 0.30f, 0.62f, 0.66f)
            line(0.62f, 0.66f, 0.88f, 0.26f)
            circle(0.14f, 0.72f, 0.055f, filled = true)
            circle(0.38f, 0.30f, 0.055f, filled = true)
            circle(0.62f, 0.66f, 0.055f, filled = true)
            circle(0.88f, 0.26f, 0.055f, filled = true)
        }

        Glyph.SHAPE_CURVE -> path({
            moveTo(0.12f * s, 0.72f * s)
            cubicTo(0.26f * s, 0.18f * s, 0.66f * s, 0.18f * s, 0.88f * s, 0.66f * s)
        })

        Glyph.EYEDROPPER -> {
            line(0.18f, 0.84f, 0.56f, 0.44f, w * 1.3f)
            line(0.52f, 0.28f, 0.74f, 0.50f, w * 1.6f)
            circle(0.74f, 0.26f, 0.10f, filled = true)
            line(0.16f, 0.88f, 0.24f, 0.74f)
        }

        Glyph.TRIM -> {
            // Two scissor rings and crossed blades over a dashed cut.
            circle(0.28f, 0.76f, 0.10f)
            circle(0.52f, 0.76f, 0.10f)
            line(0.35f, 0.69f, 0.78f, 0.20f)
            line(0.45f, 0.69f, 0.22f, 0.26f)
            for (i in 0 until 3) {
                val t = 0.58f + i * 0.12f
                line(t, 0.16f, t + 0.06f, 0.30f, w * 0.8f)
            }
        }

        Glyph.CARVER -> {
            path({
                moveTo(0.20f * s, 0.48f * s)
                cubicTo(0.20f * s, 0.18f * s, 0.62f * s, 0.12f * s, 0.80f * s, 0.34f * s)
                cubicTo(0.96f * s, 0.54f * s, 0.82f * s, 0.76f * s, 0.60f * s, 0.80f * s)
                cubicTo(0.38f * s, 0.84f * s, 0.20f * s, 0.70f * s, 0.20f * s, 0.48f * s)
                close()
            })
            path({
                moveTo(0.60f * s, 0.72f * s)
                lineTo(0.86f * s, 0.66f * s)
                lineTo(0.66f * s, 0.38f * s)
                close()
            }, filled = true)
        }

        Glyph.INTERPOLATE -> {
            // Two keys with the in-between breakdown drawn dotted.
            line(0.14f, 0.26f, 0.86f, 0.26f)
            line(0.14f, 0.74f, 0.86f, 0.74f)
            for (i in 0 until 4) {
                val x = 0.18f + i * 0.18f
                line(x, 0.5f, x + 0.09f, 0.5f, w * 0.9f)
            }
        }

        Glyph.EYE, Glyph.EYE_OFF -> {
            path({
                moveTo(0.10f * s, 0.50f * s)
                quadraticBezierTo(0.50f * s, 0.16f * s, 0.90f * s, 0.50f * s)
                quadraticBezierTo(0.50f * s, 0.84f * s, 0.10f * s, 0.50f * s)
                close()
            })
            circle(0.50f, 0.50f, 0.13f)
            if (glyph == Glyph.EYE_OFF) line(0.16f, 0.84f, 0.84f, 0.16f, w * 1.2f)
        }

        Glyph.ONION -> {
            // A small ghost: onion-skin visibility control on material slots.
            path({
                moveTo(0.30f * s, 0.86f * s)
                cubicTo(0.18f * s, 0.74f * s, 0.24f * s, 0.58f * s, 0.24f * s, 0.42f * s)
                cubicTo(0.24f * s, 0.22f * s, 0.36f * s, 0.14f * s, 0.50f * s, 0.14f * s)
                cubicTo(0.64f * s, 0.14f * s, 0.76f * s, 0.22f * s, 0.76f * s, 0.42f * s)
                cubicTo(0.76f * s, 0.58f * s, 0.82f * s, 0.74f * s, 0.70f * s, 0.86f * s)
                lineTo(0.62f * s, 0.80f * s)
                lineTo(0.52f * s, 0.88f * s)
                lineTo(0.42f * s, 0.80f * s)
                lineTo(0.34f * s, 0.88f * s)
                close()
            })
            circle(0.40f, 0.44f, 0.045f, filled = true)
            circle(0.60f, 0.44f, 0.045f, filled = true)
        }

        Glyph.LOCK, Glyph.UNLOCK -> {
            rect(0.24f, 0.46f, 0.52f, 0.40f)
            drawArc(
                color = tint,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = p(0.32f, if (glyph == Glyph.LOCK) 0.18f else 0.10f),
                size = Size(0.36f * s, 0.46f * s),
                style = Stroke(width = w),
            )
        }

        Glyph.PLUS -> {
            line(0.5f, 0.2f, 0.5f, 0.8f)
            line(0.2f, 0.5f, 0.8f, 0.5f)
        }

        Glyph.MINUS -> line(0.2f, 0.5f, 0.8f, 0.5f)

        Glyph.CHEVRON_DOWN -> {
            line(0.26f, 0.38f, 0.5f, 0.62f)
            line(0.5f, 0.62f, 0.74f, 0.38f)
        }

        Glyph.CHEVRON_UP -> {
            line(0.26f, 0.62f, 0.5f, 0.38f)
            line(0.5f, 0.38f, 0.74f, 0.62f)
        }

        Glyph.CHEVRON_LEFT -> {
            line(0.62f, 0.24f, 0.38f, 0.5f)
            line(0.38f, 0.5f, 0.62f, 0.76f)
        }

        Glyph.CHEVRON_RIGHT -> {
            line(0.38f, 0.24f, 0.62f, 0.5f)
            line(0.62f, 0.5f, 0.38f, 0.76f)
        }

        Glyph.ARROW_UP -> {
            line(0.5f, 0.78f, 0.5f, 0.24f)
            line(0.5f, 0.24f, 0.28f, 0.46f)
            line(0.5f, 0.24f, 0.72f, 0.46f)
        }

        Glyph.ARROW_DOWN -> {
            line(0.5f, 0.22f, 0.5f, 0.76f)
            line(0.5f, 0.76f, 0.28f, 0.54f)
            line(0.5f, 0.76f, 0.72f, 0.54f)
        }

        Glyph.PLAY -> path({
            moveTo(0.30f * s, 0.20f * s)
            lineTo(0.80f * s, 0.50f * s)
            lineTo(0.30f * s, 0.80f * s)
            close()
        }, filled = true)

        Glyph.PAUSE -> {
            rect(0.28f, 0.20f, 0.14f, 0.60f, filled = true)
            rect(0.58f, 0.20f, 0.14f, 0.60f, filled = true)
        }

        Glyph.UNDO, Glyph.REDO -> {
            val flip = glyph == Glyph.REDO
            drawArc(
                color = tint,
                startAngle = if (flip) 20f else 160f,
                sweepAngle = if (flip) 200f else -200f,
                useCenter = false,
                topLeft = p(0.18f, 0.22f),
                size = Size(0.64f * s, 0.60f * s),
                style = Stroke(width = w, cap = StrokeCap.Round),
            )
            if (flip) {
                line(0.80f, 0.26f, 0.80f, 0.48f)
                line(0.80f, 0.26f, 0.58f, 0.26f)
            } else {
                line(0.20f, 0.26f, 0.20f, 0.48f)
                line(0.20f, 0.26f, 0.42f, 0.26f)
            }
        }

        Glyph.TRASH -> {
            line(0.16f, 0.28f, 0.84f, 0.28f)
            rect(0.26f, 0.32f, 0.48f, 0.52f)
            line(0.38f, 0.22f, 0.62f, 0.22f)
            line(0.40f, 0.44f, 0.40f, 0.72f, w * 0.75f)
            line(0.60f, 0.44f, 0.60f, 0.72f, w * 0.75f)
        }

        Glyph.EDIT -> {
            path({
                moveTo(0.18f * s, 0.82f * s)
                lineTo(0.24f * s, 0.64f * s)
                lineTo(0.64f * s, 0.24f * s)
                lineTo(0.76f * s, 0.36f * s)
                lineTo(0.36f * s, 0.76f * s)
                close()
            })
            line(0.64f, 0.24f, 0.76f, 0.36f)
            line(0.24f, 0.64f, 0.36f, 0.76f)
        }

        Glyph.LAYER -> {
            path({
                moveTo(0.5f * s, 0.14f * s)
                lineTo(0.84f * s, 0.32f * s)
                lineTo(0.5f * s, 0.50f * s)
                lineTo(0.16f * s, 0.32f * s)
                close()
            })
            path({
                moveTo(0.16f * s, 0.50f * s)
                lineTo(0.5f * s, 0.68f * s)
                lineTo(0.84f * s, 0.50f * s)
            })
            path({
                moveTo(0.16f * s, 0.68f * s)
                lineTo(0.5f * s, 0.86f * s)
                lineTo(0.84f * s, 0.68f * s)
            })
        }

        Glyph.OBJECT -> {
            // A simple wireframe cube for a Grease Pencil object.
            path({
                moveTo(0.5f * s, 0.14f * s)
                lineTo(0.84f * s, 0.34f * s)
                lineTo(0.84f * s, 0.68f * s)
                lineTo(0.5f * s, 0.88f * s)
                lineTo(0.16f * s, 0.68f * s)
                lineTo(0.16f * s, 0.34f * s)
                close()
            })
            line(0.16f, 0.34f, 0.5f, 0.54f)
            line(0.5f, 0.54f, 0.84f, 0.34f)
            line(0.5f, 0.54f, 0.5f, 0.88f)
        }

        Glyph.MATERIAL -> {
            circle(0.5f, 0.5f, 0.32f)
            circle(0.40f, 0.38f, 0.06f, filled = true)
        }

        Glyph.SETTINGS -> {
            circle(0.5f, 0.5f, 0.12f)
            for (i in 0 until 6) {
                val a = (i * 60f) * (Math.PI / 180f)
                val cx = 0.5f + kotlin.math.cos(a).toFloat() * 0.34f
                val cy = 0.5f + kotlin.math.sin(a).toFloat() * 0.34f
                line(0.5f + kotlin.math.cos(a).toFloat() * 0.22f, 0.5f + kotlin.math.sin(a).toFloat() * 0.22f, cx, cy)
            }
        }

        Glyph.MONITOR -> {
            rect(0.12f, 0.20f, 0.76f, 0.48f)
            line(0.5f, 0.68f, 0.5f, 0.82f)
            line(0.34f, 0.84f, 0.66f, 0.84f)
        }

        Glyph.KEYFRAME -> path({
            moveTo(0.5f * s, 0.14f * s)
            lineTo(0.84f * s, 0.5f * s)
            lineTo(0.5f * s, 0.86f * s)
            lineTo(0.16f * s, 0.5f * s)
            close()
        }, filled = true)

        Glyph.CHECK -> {
            line(0.20f, 0.52f, 0.42f, 0.74f, w * 1.2f)
            line(0.42f, 0.74f, 0.80f, 0.28f, w * 1.2f)
        }

        Glyph.SEARCH -> {
            circle(0.42f, 0.42f, 0.24f)
            line(0.60f, 0.60f, 0.84f, 0.84f, w * 1.2f)
        }

        Glyph.DOTS -> {
            circle(0.26f, 0.5f, 0.05f, filled = true)
            circle(0.5f, 0.5f, 0.05f, filled = true)
            circle(0.74f, 0.5f, 0.05f, filled = true)
        }

        Glyph.SHARE -> {
            // Three nodes connected like a share graph.
            circle(0.26f, 0.28f, 0.055f, filled = true)
            circle(0.74f, 0.28f, 0.055f, filled = true)
            circle(0.50f, 0.72f, 0.055f, filled = true)
            line(0.32f, 0.34f, 0.68f, 0.34f, w * 0.9f)
            line(0.38f, 0.44f, 0.50f, 0.66f, w * 0.9f)
            line(0.62f, 0.44f, 0.50f, 0.66f, w * 0.9f)
            line(0.50f, 0.66f, 0.78f, 0.90f, w * 1.1f)
            line(0.50f, 0.66f, 0.22f, 0.90f, w * 1.1f)
        }

        Glyph.EXPORT -> {
            // A frame with an arrow leaving it toward the top right.
            rect(0.16f, 0.16f, 0.68f, 0.68f)
            line(0.52f, 0.52f, 0.72f, 0.32f, w * 1.1f)
            line(0.72f, 0.32f, 0.82f, 0.22f, w * 1.1f)
            line(0.72f, 0.32f, 0.82f, 0.42f, w * 1.1f)
        }

        Glyph.COSMOS_LOGO -> {
            circle(0.5f, 0.5f, 0.10f, filled = true)
            rotate(34f, pivot = p(0.5f, 0.5f)) {
                drawOval(
                    color = tint,
                    topLeft = p(0.06f, 0.28f),
                    size = Size(0.88f * s, 0.44f * s),
                    style = Stroke(width = w * 0.8f),
                )
            }
            rotate(-34f, pivot = p(0.5f, 0.5f)) {
                drawOval(
                    color = tint,
                    topLeft = p(0.06f, 0.28f),
                    size = Size(0.88f * s, 0.44f * s),
                    style = Stroke(width = w * 0.8f),
                )
            }
        }
    }
}
