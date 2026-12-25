package com.abhiproooo.cosmos.core

import kotlin.math.roundToInt

/**
 * How a stroke's line is rasterised.
 *
 * Mirrors Grease Pencil's material line types, without reusing any of its
 * implementation: a continuous ribbon, a chain of dots, or a chain of squares.
 */
enum class LineType { LINE, DOTS, SQUARES }

/**
 * How a material composites over the layers below it.
 *
 * Blend state is per-material (fill and outline share it). ERASE writes
 * destination-out so the stroke punches a hole through whatever is underneath.
 */
enum class MaterialBlend { NORMAL, MULTIPLY, SCREEN, OVERLAY, ERASE }

/**
 * Parameters for the DOTS and SQUARES line types. Ignored by LINE.
 *
 * [spacing] is world units between stamp centres.
 * [dotSize] scales the dot radius as a fraction of [StrokeSettings.width].
 * [squareRotationDeg] rotates each square around the path tangent (0 = axis-aligned).
 */
data class LineTypeParams(
    val dotSize: Float = 1f,
    val spacing: Float = 1.5f,
    val squareRotationDeg: Float = 0f,
) {
    fun withDotSize(dotSize: Float) = copy(dotSize = dotSize.coerceIn(0.1f, 4f))
    fun withSpacing(spacing: Float) = copy(spacing = spacing.coerceIn(0.5f, 10f))
    fun withSquareRotationDeg(squareRotationDeg: Float) =
        copy(squareRotationDeg = squareRotationDeg.coerceIn(-90f, 90f))
}

/**
 * Per-slot rendering override for an object.
 *
 * Lets an object pin [visible], [locked] or [blend] for one material slot
 * without touching the shared data-block. Null fields mean "use the material's
 * own value".
 */
data class MaterialOverride(
    val visible: Boolean? = null,
    val locked: Boolean? = null,
    val blend: MaterialBlend? = null,
)

/**
 * A material owns the appearance of every stroke that references it.
 *
 * Stroke and fill are independent halves, exactly as in the reference: a
 * material may draw an outline, a fill, both, or neither. Closed strokes are
 * filled with [fillColorArgb] when [fillEnabled] is true.
 *
 * Materials are document-level shared data-blocks: editing one material
 * updates every stroke on every object that references it through its
 * [GpObject.materialIds] slot index.
 */
data class Material(
    val id: Long,
    val name: String,
    val strokeColorArgb: Int,
    val fillColorArgb: Int,
    val strokeEnabled: Boolean = true,
    val fillEnabled: Boolean = false,
    val lineType: LineType = LineType.LINE,
    val lineTypeParams: LineTypeParams = LineTypeParams(),
    val visible: Boolean = true,
    val locked: Boolean = false,
    /** Blender's "Show/Hide in Ghosts": whether onion-skin ghosts use this material. */
    val showInOnion: Boolean = true,
    val blend: MaterialBlend = MaterialBlend.NORMAL,
    val strokeAlpha: Float = 1f,
    val fillAlpha: Float = 1f,
    /** Blender's Grease Pencil "Pass Index" under Settings. */
    val passIndex: Int = 0,
    val groupId: Long? = null,
    val tags: Set<String> = emptySet(),
) {
    /** Returns a copy with only the supplied fields changed; used by UI live edits. */
    fun copyWith(
        name: String? = null,
        strokeColorArgb: Int? = null,
        fillColorArgb: Int? = null,
        strokeEnabled: Boolean? = null,
        fillEnabled: Boolean? = null,
        lineType: LineType? = null,
        lineTypeParams: LineTypeParams? = null,
        visible: Boolean? = null,
        locked: Boolean? = null,
        showInOnion: Boolean? = null,
        blend: MaterialBlend? = null,
        strokeAlpha: Float? = null,
        fillAlpha: Float? = null,
        passIndex: Int? = null,
        groupId: Long? = null,
        tags: Set<String>? = null,
    ): Material =
        copy(
            name = name ?: this.name,
            strokeColorArgb = strokeColorArgb ?: this.strokeColorArgb,
            fillColorArgb = fillColorArgb ?: this.fillColorArgb,
            strokeEnabled = strokeEnabled ?: this.strokeEnabled,
            fillEnabled = fillEnabled ?: this.fillEnabled,
            lineType = lineType ?: this.lineType,
            lineTypeParams = lineTypeParams ?: this.lineTypeParams,
            visible = visible ?: this.visible,
            locked = locked ?: this.locked,
            showInOnion = showInOnion ?: this.showInOnion,
            blend = blend ?: this.blend,
            strokeAlpha = strokeAlpha ?: this.strokeAlpha,
            fillAlpha = fillAlpha ?: this.fillAlpha,
            passIndex = passIndex ?: this.passIndex,
            groupId = groupId ?: this.groupId,
            tags = tags ?: this.tags,
        )
}

/**
 * A material group (folder) for asset-style organisation. Document-level;
 * materials reference their group through [Material.groupId].
 */
data class MaterialGroup(
    val id: Long,
    val name: String,
)

/**
 * Default materials for a brand-new document.
 *
 * By default Cosmos starts with NO materials so the user creates only what
 * they need. To seed a starter palette, set [DefaultMaterials] to a non-empty
 * list before creating the document.
 */
val DefaultMaterials: List<Material> = emptyList()

/** Result of validating / applying a material name rename. */
sealed class RenameResult {
    data class Renamed(val oldName: String, val newName: String) : RenameResult()
    object NoChange : RenameResult()
    data class Empty(val reason: String) : RenameResult()
    data class Duplicate(val existingName: String) : RenameResult()
}

/** Result of removing a material from the document. */
sealed class RemoveResult {
    object NotRemoved : RemoveResult()
    data class Removed(val materialName: String, val reassignedObjects: Int) : RemoveResult()
    data class LastMaterial(val reason: String) : RemoveResult()
}

/** Result of guarding whether mutating strokes on locked materials is allowed. */
sealed class GuardResult {
    object Ok : GuardResult()
    data class Blocked(val materialName: String) : GuardResult()
}

/** Usage report for a material across the document. */
data class MaterialUsage(
    val materialId: Long,
    val strokeCount: Int,
    val objectCount: Int,
    val objects: List<String>,
)