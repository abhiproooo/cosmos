package com.abhiproooo.cosmos.core

import kotlin.math.roundToInt

/**
 * The resolved appearance of one stroke on one layer, combining the shared
 * material, the per-slot override, and the object's slot table.
 *
 * This is the single source of truth used by the GL renderer, live preview,
 * onion skins, mask content, and Gallery thumbnails so every consumer agrees
 * on whether a stroke draws fill, outline, both, or neither.
 */
data class StrokeStyle(
    /** The material after applying any per-slot override, or null if nothing can be resolved. */
    val material: Material?,
    /** Effective fill colour with material fillAlpha applied (ARGB int). */
    val fillColorArgb: Int,
    /** Effective outline colour with material strokeAlpha applied (ARGB int). */
    val strokeColorArgb: Int,
    /** True when the stroke draws any visible output. */
    val drawsAnything: Boolean,
    /** The object slot index that resolved this material (-1 when falling back to document default). */
    val slotIndex: Int,
)

/**
 * Resolves the material for [stroke] on [layer] of [obj], applying any
 * per-slot override before returning.
 *
 * Falls back to [obj].materialIds[0] when [stroke].materialSlot is out of
 * range, and to [document].materials.firstOrNull() when the object has no
 * slots at all.
 */
fun resolveMaterial(document: Document, obj: GpObject, stroke: Stroke): Material? {
    if (obj.materialIds.isEmpty()) return document.materials.firstOrNull()
    val slot = if (stroke.materialSlot < 0 || stroke.materialSlot >= obj.materialIds.size) 0 else stroke.materialSlot
    val materialId = obj.materialIds[slot]
    val base = document.material(materialId) ?: document.materials.firstOrNull()
    return base?.let { applyMaterialOverride(it, obj.slotOverrides[slot]) }
}

/**
 * Applies one object's per-slot override on top of the shared material.
 * Null override fields mean "use the data-block's own value".
 */
fun applyMaterialOverride(base: Material, override: MaterialOverride?): Material {
    if (override == null) return base
    return base.copyWith(
        visible = override.visible ?: base.visible,
        locked = override.locked ?: base.locked,
        blend = override.blend ?: base.blend,
        showInOnion = override.showInOnion ?: base.showInOnion,
    )
}

/**
 * Resolves the full [StrokeStyle] for [stroke] on [layer] belonging to [obj].
 *
 * Applies the per-slot override ([GpObject.slotOverrides] at [stroke].
 * materialSlot) before evaluating the predicates, so an object can hide or
 * lock one material instance without changing the shared data-block.
 */
fun resolveStrokeStyle(
    document: Document,
    obj: GpObject,
    stroke: Stroke,
    layer: Layer,
): StrokeStyle {
    if (obj.materialIds.isEmpty()) {
        val fallback = document.materials.firstOrNull()
        return StrokeStyle(
            material = fallback,
            fillColorArgb = effectiveFillColor(fallback),
            strokeColorArgb = effectiveStrokeColor(fallback),
            drawsAnything = materialDrawsAnything(fallback, stroke, stroke.mode),
            slotIndex = -1,
        )
    }
    val slot = if (stroke.materialSlot < 0 || stroke.materialSlot >= obj.materialIds.size) 0 else stroke.materialSlot
    val materialId = obj.materialIds[slot]
    val base = document.material(materialId) ?: document.materials.firstOrNull() ?: return StrokeStyle(
        material = null,
        fillColorArgb = 0,
        strokeColorArgb = 0,
        drawsAnything = false,
        slotIndex = slot,
    )
    val material = applyMaterialOverride(base, obj.slotOverrides[slot])
    return StrokeStyle(
        material = material,
        fillColorArgb = effectiveFillColor(material),
        strokeColorArgb = effectiveStrokeColor(material),
        drawsAnything = materialDrawsAnything(material, stroke, stroke.mode),
        slotIndex = slot,
    )
}

private fun effectiveFillColor(material: Material?): Int {
    if (material == null) return 0
    val a = ((material.fillAlpha.coerceIn(0f, 1f) * 255).roundToInt() and 0xFF) shl 24
    val rgb = material.fillColorArgb and 0xFFFFFF
    return a or rgb
}

private fun effectiveStrokeColor(material: Material?): Int {
    if (material == null) return 0
    val a = ((material.strokeAlpha.coerceIn(0f, 1f) * 255).roundToInt() and 0xFF) shl 24
    val rgb = material.strokeColorArgb and 0xFFFFFF
    return a or rgb
}

/**
 * True when [stroke] draws the fill half of [material] under [mode].
 *
 * Includes material.visible so callers cannot forget the visibility check.
 * A fill object ([fillOnly]) has no outline but can still draw fill.
 */
fun drawsFill(material: Material?, stroke: Stroke, mode: StrokeMode): Boolean {
    if (material == null || !material.visible) return false
    return material.fillEnabled && !stroke.outlineOnly &&
        (stroke.closed || stroke.fillOnly) && mode != StrokeMode.STROKE
}

/**
 * True when [stroke] draws the outline half of [material] under [mode].
 *
 * A fill object ([fillOnly]) has no outline. A brush Stroke Mode of Fill
 * suppresses outlines; Stroke and Both keep them when the material enables
 * stroke.
 */
fun drawsOutline(material: Material?, stroke: Stroke, mode: StrokeMode): Boolean {
    if (material == null || !material.visible) return false
    return material.strokeEnabled && !stroke.fillOnly && mode != StrokeMode.FILL
}

/** True when the material draws anything for this stroke under this mode. */
fun materialDrawsAnything(material: Material?, stroke: Stroke, mode: StrokeMode): Boolean {
    if (material == null || !material.visible) return false
    return drawsFill(material, stroke, mode) || drawsOutline(material, stroke, mode)
}

