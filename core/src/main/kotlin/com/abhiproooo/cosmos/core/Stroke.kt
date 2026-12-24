package com.abhiproooo.cosmos.core

/** One sampled point of a stroke. Pressure is 0..1. */
data class StrokePoint(
    val position: Vec3,
    val pressure: Float = 1f,
    /**
     * Shared id for plain-stroke points welded in Edit Mode (see [PointWeld]).
     * Curve anchors keep their own weld id on [CurvePoint.weldId].
     */
    val weldId: Long? = null,
    /**
     * On a [Stroke.smooth] stroke, breaks the smooth spline at this control
     * point so a sharp tip or corner stays one exact anchor.
     */
    val corner: Boolean = false,
) {
    val x: Float get() = position.x
    val y: Float get() = position.y

    fun xy(): Vec2 = Vec2(position.x, position.y)
}

/**
 * Which halves of the material a stroke draws.
 *
 * Mirrors the Draw brush's Stroke Mode (Stroke / Fill / Both), not a material
 * property: the same material can be drawn as an outline-only or fill-only
 * stroke depending on the brush mode used.
 */
enum class StrokeMode { STROKE, FILL, BOTH }

/**
 * Per-stroke appearance. Width is in world units (px at zoom 1).
 *
 * Colour is normally resolved from the stroke's [Material]; [colorArgb] is the
 * base colour used for in-progress strokes and as a fallback.
 */
data class StrokeSettings(
    val width: Float = 8f,
    val colorArgb: Int = 0xFF141414.toInt(),
    /** Width multiplier at zero pressure (0..1). */
    val minPressureScale: Float = 0.2f,
    /** Overall alpha multiplier, used by the brush Strength control. */
    val opacity: Float = 1f,
    /** 0..1 per-sample width irregularity (bleeding ink pen / Ink Pen Rough). */
    val roughness: Float = 0f,
    /** 0..1 feathered ink spill outside the core of the stroke. */
    val bleed: Float = 0f,
    /** Round caps match the Draw brush's default; Trim can create flat ends. */
    val capRound: Boolean = true,
)

/**
 * A stroke is the authoring unit. It is converted once into a GPU mesh and from
 * then on only deformed, never rebuilt.
 *
 * [closed] is set when a freehand stroke ends near its start, when the brush's
 * Cyclic option is on, or when a shape tool creates a closed loop. A closed
 * stroke with a fill-enabled material is drawn filled, which is the
 * materials-first colouring path.
 *
 * [fillOnly] marks a fill object created by the Fill tool: it has no outline.
 * [outlineOnly] is the opposite: it draws its outline but never auto-fills, used
 * for the rim of a hole carved into a filled shape.
 *
 * [holes] are inner rings (already closed, without a duplicated end point) used
 * by the fill tessellator, so a Carver hole is a real hole and not a same-colour
 * island.
 */
data class Stroke(
    val id: Long,
    val points: List<StrokePoint>,
    val settings: StrokeSettings = StrokeSettings(),
    /**
     * Index into the owning object's ordered [GpObject.materialIds] slot list.
     * Slot 0 is the first slot; the renderer resolves the shared material via
     * the object's slots. Falls back to slot 0 (or the document's first
     * material) when the slot is missing or out of range.
     */
    val materialSlot: Int = 0,
    val closed: Boolean = false,
    val fillOnly: Boolean = false,
    val outlineOnly: Boolean = false,
    val mode: StrokeMode = StrokeMode.BOTH,
    val holes: List<List<StrokePoint>> = emptyList(),
    /**
     * The editable curve this stroke was built from, or null for a freehand
     * stroke. When present, [points] is its sampled cache; see the curve
     * contract in docs/specs/0005-curve-tool.md.
     */
    val curve: CurveData? = null,
    /**
     * True when [points] are sparse control points produced by
     * [StrokeSimplifier]: rendering/geometry expands them as a smooth spline
     * (broken at [StrokePoint.corner] anchors). False keeps the original
     * straight polyline behaviour for every other stroke.
     */
    val smooth: Boolean = false,
) {
    val isCurve: Boolean get() = curve != null

    fun ring(): List<Vec2> = points.map { it.xy() }

    fun holeRings(): List<List<Vec2>> = holes.map { hole -> hole.map { it.xy() } }

    /**
     * Moves every authored point, used by the Tweak tool's drag.
     *
     * A curve's control points and handles move with the samples, so the two
     * representations never drift apart.
     */
    fun translated(dx: Float, dy: Float): Stroke = copy(
        points = points.map { p ->
            p.copy(position = Vec3(p.position.x + dx, p.position.y + dy, p.position.z))
        },
        holes = holes.map { hole ->
            hole.map { p ->
                p.copy(position = Vec3(p.position.x + dx, p.position.y + dy, p.position.z))
            }
        },
        curve = curve?.translated(dx, dy),
    )

    /**
     * Scales then rotates every point, hole and curve handle around [origin].
     * Rotation is in degrees; z depth is unchanged.
     */
    fun transformed(
        origin: Vec2,
        scaleX: Float,
        scaleY: Float,
        rotationDegrees: Float,
    ): Stroke {
        fun map(p: Vec3): Vec3 {
            val q = transformPoint(
                Vec2(p.x, p.y), origin, scaleX, scaleY, rotationDegrees,
            )
            return Vec3(q.x, q.y, p.z)
        }
        return copy(
            points = points.map { it.copy(position = map(it.position)) },
            holes = holes.map { hole -> hole.map { it.copy(position = map(it.position)) } },
            curve = curve?.transformed(origin, scaleX, scaleY, rotationDegrees),
        )
    }

    /**
     * Replaces the sampled points. A curve no longer matches the new points, so
     * it is dropped and the stroke continues as a polyline.
     */
    fun withPoints(newPoints: List<StrokePoint>): Stroke =
        copy(points = newPoints, curve = null)
}

/**
 * True when [this] stroke draws the fill half of [material].
 *
 * Shared by the GL renderer (committed strokes, onion skins, masks and live
 * preview) and the project Gallery so a brush Stroke Mode and the material's
 * Stroke/Fill toggles mean the same thing everywhere.
 */
fun Stroke.drawsFill(material: Material): Boolean =
    material.fillEnabled && !outlineOnly &&
        (closed || fillOnly) && mode != StrokeMode.STROKE

/**
 * True when [this] stroke draws the outline half of [material].
 *
 * A fill object ([fillOnly]) has no outline. A brush Stroke Mode of Fill
 * suppresses outlines; Stroke and Both keep them when the material enables
 * stroke.
 */
fun Stroke.drawsOutline(material: Material): Boolean =
    material.strokeEnabled && !fillOnly && mode != StrokeMode.FILL
