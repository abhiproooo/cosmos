package com.abhiproooo.cosmos.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Material Fill shading maths shared by the CPU tessellator and the renderer.
 *
 * Gradient fills are baked into vertex colours (linear gradients are exactly
 * linear across triangles; radial gradients use the same per-vertex mapping)
 * while image textures are sampled in the fragment shader. Keeping stop/mapping
 * evaluation here gives unit tests and the renderer a single definition.
 */

/** Multiplies an ARGB colour's alpha channel by [factor] (clamped to 0..1). */
fun scaleArgbAlpha(argb: Int, factor: Float): Int {
    val a = (((argb ushr 24) and 0xFF) * factor.coerceIn(0f, 1f)).roundToInt().coerceIn(0, 255)
    return (a shl 24) or (argb and 0xFFFFFF)
}

/** Evaluates a sorted/unordered Color Ramp at [t] in 0..1. */
fun evaluateGradientStops(stops: List<GradientStop>, t: Float): Int {
    if (stops.isEmpty()) return 0xFFFFFFFF.toInt()
    val sorted = stops.sortedBy { it.position }
    if (sorted.size == 1 || t <= sorted.first().position) return sorted.first().colorArgb
    if (t >= sorted.last().position) return sorted.last().colorArgb
    for (i in 0 until sorted.size - 1) {
        val a = sorted[i]
        val b = sorted[i + 1]
        if (t >= a.position && t <= b.position) {
            val span = b.position - a.position
            val k = if (span <= 1e-6f) 0f else (t - a.position) / span
            return lerpArgb(a.colorArgb, b.colorArgb, k)
        }
    }
    return sorted.last().colorArgb
}

/** Reverses a Color Ramp (Blender's Flip Color Ramp operator). */
fun flippedGradientStops(stops: List<GradientStop>): List<GradientStop> =
    stops.map { GradientStop(1f - it.position.coerceIn(0f, 1f), it.colorArgb) }.sortedBy { it.position }

private fun lerpArgb(a: Int, b: Int, t: Float): Int {
    val k = t.coerceIn(0f, 1f)
    fun channel(shift: Int): Int {
        val av = (a ushr shift) and 0xFF
        val bv = (b ushr shift) and 0xFF
        return (av + (bv - av) * k).roundToInt().coerceIn(0, 255)
    }
    return (channel(24) shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}

/**
 * Maps a world/object point into the normalized gradient space for [material]:
 * centre of the fill bounds is (0, 0), +X crosses the fill width and +Y its
 * height. Mapping location, rotation and scale are applied in that space.
 */
fun fillMappingPoint(material: Material, point: Vec2, bounds: Polygons.Bounds?): Vec2 {
    val minX = bounds?.minX ?: 0f
    val minY = bounds?.minY ?: 0f
    val sizeX = (bounds?.width ?: 1f).let { if (it < 1e-4f) 1f else it }
    val sizeY = (bounds?.height ?: 1f).let { if (it < 1e-4f) 1f else it }
    val cx = minX + sizeX * 0.5f
    val cy = minY + sizeY * 0.5f
    var nx = (point.x - cx) / sizeX
    var ny = (point.y - cy) / sizeY
    val mapping = material.fillMapping
    nx -= mapping.locationX
    ny -= mapping.locationY
    val rad = -mapping.rotationDeg * PI / 180.0
    val c = cos(rad).toFloat()
    val s = sin(rad).toFloat()
    val rx = nx * c - ny * s
    val ry = nx * s + ny * c
    nx = rx / mapping.scaleX.coerceAtLeast(0.001f)
    ny = ry / mapping.scaleY.coerceAtLeast(0.001f)
    return Vec2(nx, ny)
}

/** Gradient parameter 0..1 at [point] for this material's type and mapping. */
fun fillGradientParameter(material: Material, point: Vec2, bounds: Polygons.Bounds?): Float {
    val p = fillMappingPoint(material, point, bounds)
    return when (material.fillGradientType) {
        GradientType.LINEAR -> (p.x + 0.5f).coerceIn(0f, 1f)
        GradientType.RADIAL -> (sqrt(p.x * p.x + p.y * p.y) * 2f).coerceIn(0f, 1f)
    }
}

/**
 * Final ARGB for a fill vertex: Gradient uses the Color Ramp (with material
 * fill opacity applied); Solid/Texture use [baseColorArgb], which already has
 * fillAlpha packed by [resolveStrokeStyle].
 */
fun fillVertexColor(
    material: Material,
    point: Vec2,
    bounds: Polygons.Bounds?,
    baseColorArgb: Int,
): Int {
    if (material.fillStyle != FillStyle.GRADIENT) return baseColorArgb
    val t = fillGradientParameter(material, point, bounds)
    return scaleArgbAlpha(evaluateGradientStops(material.fillGradientStops, t), material.fillAlpha)
}
