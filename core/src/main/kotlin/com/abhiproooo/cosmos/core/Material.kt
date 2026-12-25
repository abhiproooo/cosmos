package com.abhiproooo.cosmos.core

import kotlin.math.roundToInt

/**
 * How a stroke's line is rasterised.
 *
 * Mirrors Grease Pencil's material line types, without reusing any of its
 * implementation: a continuous ribbon, a chain of dots, or a chain of squares.
 */
enum class LineType { LINE, DOTS, SQUARES }

/** Blender 5.3 Placement options for Dots and Squares. */
enum class LinePlacement(val label: String) {
    COUNT("Count"),
    RADIUS("Radius"),
    DENSITY("Density"),
}

/** Orientation mode for generated Dots and Squares. */
enum class LineAlignment(val label: String) {
    PATH("Path"),
    OBJECT("Object"),
    FIXED("Fixed"),
}

/** Stroke shading style: a solid fill colour or an image texture. */
enum class StrokeSurfaceStyle(val label: String) {
    SOLID("Solid"),
    TEXTURE("Texture"),
}

/** Fill shading style. */
enum class FillStyle(val label: String) {
    SOLID("Solid"),
    GRADIENT("Gradient"),
    TEXTURE("Texture"),
}

/** Gradient coordinate mode. */
enum class GradientType(val label: String) {
    LINEAR("Linear"),
    RADIAL("Radial"),
}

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
    /** Radius mode: spacing as a multiple of the stroke diameter. */
    val spacing: Float = 1.5f,
    val squareRotationDeg: Float = 0f,
    /** Dots/Squares placement mode (Blender 5.3 Placement). */
    val placement: LinePlacement = LinePlacement.RADIUS,
    /** Count mode: shapes per stroke segment. */
    val count: Int = 1,
    /** Density mode: shapes per 100 world units. */
    val density: Float = 20f,
) {
    fun withDotSize(dotSize: Float) = copy(dotSize = dotSize.coerceIn(0.1f, 4f))
    fun withSpacing(spacing: Float) = copy(spacing = spacing.coerceIn(0.5f, 10f))
    fun withSquareRotationDeg(squareRotationDeg: Float) =
        copy(squareRotationDeg = squareRotationDeg.coerceIn(-90f, 90f))
    fun withCount(count: Int) = copy(count = count.coerceIn(1, 200))
    fun withDensity(density: Float) = copy(density = density.coerceIn(0.1f, 200f))
}

/** Blender 5.3 Stroke → Randomize fields. All ranges are 0..1 factors. */
data class StrokeRandomize(
    val size: Float = 0f,
    val strength: Float = 0f,
    val rotation: Float = 0f,
    val hue: Float = 0f,
    val saturation: Float = 0f,
    val value: Float = 0f,
    val noiseScale: Float = 1f,
) {
    fun withSize(value: Float) = copy(size = value.coerceIn(0f, 1f))
    fun withStrength(value: Float) = copy(strength = value.coerceIn(0f, 1f))
    fun withRotation(value: Float) = copy(rotation = value.coerceIn(0f, 1f))
    fun withHue(value: Float) = copy(hue = value.coerceIn(0f, 1f))
    fun withSaturation(value: Float) = copy(saturation = value.coerceIn(0f, 1f))
    fun withValue(value: Float) = copy(value = value.coerceIn(0f, 1f))
    fun withNoiseScale(value: Float) = copy(noiseScale = value.coerceIn(0.01f, 50f))
}

/** One stop in a fill Color Ramp. Position is 0..1, colour is ARGB. */
data class GradientStop(
    val position: Float = 0.5f,
    val colorArgb: Int = 0xFFFFFFFF.toInt(),
)

/** Mapping shared by Gradient and Texture fills. */
data class FillMapping(
    val locationX: Float = 0f,
    val locationY: Float = 0f,
    val rotationDeg: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
)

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
    /** Per-slot Show/Hide in Ghosts. */
    val showInOnion: Boolean? = null,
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
    // ------------------------------------------------- Blender 5.3 Surface fields
    val strokeStyle: StrokeSurfaceStyle = StrokeSurfaceStyle.SOLID,
    /** Image path used by Stroke → Style → Texture. */
    val strokeTexturePath: String? = null,
    /** Texture ↔ Base Color mix, 0 = base colour, 1 = texture. */
    val strokeTextureBlend: Float = 1f,
    val strokeUvFactor: Float = 1f,
    val strokeAlignment: LineAlignment = LineAlignment.PATH,
    val strokeHoldout: Boolean = false,
    val selfOverlap: Boolean = true,
    val strokeRandomize: StrokeRandomize = StrokeRandomize(),
    val fillStyle: FillStyle = FillStyle.SOLID,
    val fillGradientType: GradientType = GradientType.LINEAR,
    val fillGradientStops: List<GradientStop> = listOf(
        GradientStop(0f, 0xFFFFFFFF.toInt()),
        GradientStop(1f, 0xFF000000.toInt()),
    ),
    val fillTexturePath: String? = null,
    val fillTextureBlend: Float = 1f,
    val fillHoldout: Boolean = false,
    val fillMapping: FillMapping = FillMapping(),
    val fillClipTexture: Boolean = false,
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
        strokeStyle: StrokeSurfaceStyle? = null,
        strokeTexturePath: String? = null,
        strokeTextureBlend: Float? = null,
        strokeUvFactor: Float? = null,
        strokeAlignment: LineAlignment? = null,
        strokeHoldout: Boolean? = null,
        selfOverlap: Boolean? = null,
        strokeRandomize: StrokeRandomize? = null,
        fillStyle: FillStyle? = null,
        fillGradientType: GradientType? = null,
        fillGradientStops: List<GradientStop>? = null,
        fillTexturePath: String? = null,
        fillTextureBlend: Float? = null,
        fillHoldout: Boolean? = null,
        fillMapping: FillMapping? = null,
        fillClipTexture: Boolean? = null,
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
            strokeStyle = strokeStyle ?: this.strokeStyle,
            strokeTexturePath = strokeTexturePath ?: this.strokeTexturePath,
            strokeTextureBlend = strokeTextureBlend ?: this.strokeTextureBlend,
            strokeUvFactor = strokeUvFactor ?: this.strokeUvFactor,
            strokeAlignment = strokeAlignment ?: this.strokeAlignment,
            strokeHoldout = strokeHoldout ?: this.strokeHoldout,
            selfOverlap = selfOverlap ?: this.selfOverlap,
            strokeRandomize = strokeRandomize ?: this.strokeRandomize,
            fillStyle = fillStyle ?: this.fillStyle,
            fillGradientType = fillGradientType ?: this.fillGradientType,
            fillGradientStops = fillGradientStops ?: this.fillGradientStops,
            fillTexturePath = fillTexturePath ?: this.fillTexturePath,
            fillTextureBlend = fillTextureBlend ?: this.fillTextureBlend,
            fillHoldout = fillHoldout ?: this.fillHoldout,
            fillMapping = fillMapping ?: this.fillMapping,
            fillClipTexture = fillClipTexture ?: this.fillClipTexture,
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