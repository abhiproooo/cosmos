package com.abhiproooo.cosmos.core

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Colour conversions behind the HSV colour wheel.
 *
 * ARGB is the storage format everywhere in Cosmos; HSV is only the editing
 * space of the wheel (hue around the disc, saturation from the centre, value
 * on the bar under it).
 */

/** ARGB to HSV; hue in degrees 0..360, saturation and value 0..1. */
fun argbToHsv(argb: Int): FloatArray {
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    val hue = when {
        delta < 1e-6f -> 0f
        max == r -> 60f * (((g - b) / delta) % 6f)
        max == g -> 60f * ((b - r) / delta + 2f)
        else -> 60f * ((r - g) / delta + 4f)
    }
    return floatArrayOf(
        ((hue % 360f) + 360f) % 360f,
        if (max <= 1e-6f) 0f else delta / max,
        max,
    )
}

/** HSV (hue degrees, saturation and value 0..1) to ARGB with [alpha]. */
fun hsvToArgb(h: Float, s: Float, v: Float, alpha: Int = 255): Int {
    val hue = ((h % 360f) + 360f) % 360f
    val sat = s.coerceIn(0f, 1f)
    val value = v.coerceIn(0f, 1f)
    val c = value * sat
    val hp = hue / 60f
    val x = c * (1f - abs(hp % 2f - 1f))
    val (r, g, b) = when (hp.toInt()) {
        0 -> Triple(c, x, 0f)
        1 -> Triple(x, c, 0f)
        2 -> Triple(0f, c, x)
        3 -> Triple(0f, x, c)
        4 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val m = value - c
    return ((alpha and 0xFF) shl 24) or
        (((r + m) * 255f).roundToInt().coerceIn(0, 255) shl 16) or
        (((g + m) * 255f).roundToInt().coerceIn(0, 255) shl 8) or
        (((b + m) * 255f).roundToInt().coerceIn(0, 255))
}
