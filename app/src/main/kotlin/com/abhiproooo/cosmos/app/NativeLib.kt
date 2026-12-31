package com.abhiproooo.cosmos.app

import com.abhiproooo.cosmos.core.Stroke
import com.abhiproooo.cosmos.core.StrokeMode
import com.abhiproooo.cosmos.core.StrokePoint
import com.abhiproooo.cosmos.core.StrokeSettings
import com.abhiproooo.cosmos.core.Vec3
import com.abhiproooo.cosmos.core.expandedPoints

/** Result of a native tessellation call. */
class NativeMesh(val vertices: FloatArray, val indices: IntArray)

/** Flat representation of a [Stroke] for crossing the JNI boundary. */
class NativeStroke(
    val id: Long = 0,
    val pointCount: Int = 0,
    val pointsX: FloatArray = floatArrayOf(),
    val pointsY: FloatArray = floatArrayOf(),
    val pointsZ: FloatArray = floatArrayOf(),
    val pressures: FloatArray = floatArrayOf(),
    val closed: Boolean = false,
    val materialSlot: Int = 0,
    val width: Float = 8f,
    val colorArgb: Int = 0xFF141414.toInt(),
    val minPressureScale: Float = 0.2f,
    val opacity: Float = 1f,
    val roughness: Float = 0f,
    val bleed: Float = 0f,
    val capRound: Boolean = true,
    val fillOnly: Boolean = false,
    val outlineOnly: Boolean = false,
    val mode: Int = StrokeMode.BOTH.ordinal,
    val holeCount: Int = 0,
    val holePointCounts: IntArray = intArrayOf(),
    val holeX: FloatArray = floatArrayOf(),
    val holeY: FloatArray = floatArrayOf(),
) {
    fun toStroke(): Stroke {
        val n = pointCount
        val points = List(n) { i ->
            StrokePoint(
                position = Vec3(pointsX[i], pointsY[i], pointsZ[i]),
                pressure = pressures.getOrElse(i) { 1f },
            )
        }
        val settings = StrokeSettings(
            width = width,
            colorArgb = colorArgb,
            minPressureScale = minPressureScale,
            opacity = opacity,
            roughness = roughness,
            bleed = bleed,
            capRound = capRound,
        )
        val holes = List(holeCount) { hi ->
            val start = holePointCounts.take(hi).sum()
            val count = holePointCounts[hi]
            List(count) { j ->
                val idx = start + j
                StrokePoint(
                    position = Vec3(holeX[idx], holeY[idx], 0f),
                    pressure = 1f,
                )
            }
        }
        return Stroke(
            id = id,
            points = points,
            settings = settings,
            materialSlot = materialSlot,
            closed = closed,
            fillOnly = fillOnly,
            outlineOnly = outlineOnly,
            mode = StrokeMode.values().getOrElse(mode) { StrokeMode.BOTH },
            holes = holes,
        )
    }

    companion object {
        fun fromStroke(s: Stroke): NativeStroke {
            val pts = s.expandedPoints()
            val n = pts.size
            val allHoleX = s.holes.flatMap { h -> h.map { it.position.x } }.toFloatArray()
            val allHoleY = s.holes.flatMap { h -> h.map { it.position.y } }.toFloatArray()
            val holeCounts = s.holes.map { it.size }.toIntArray()
            return NativeStroke(
                id = s.id,
                pointCount = n,
                pointsX = FloatArray(n) { pts[it].position.x },
                pointsY = FloatArray(n) { pts[it].position.y },
                pointsZ = FloatArray(n) { pts[it].position.z },
                pressures = FloatArray(n) { pts[it].pressure },
                closed = s.closed,
                materialSlot = s.materialSlot,
                width = s.settings.width,
                colorArgb = s.settings.colorArgb,
                minPressureScale = s.settings.minPressureScale,
                opacity = s.settings.opacity,
                roughness = s.settings.roughness,
                bleed = s.settings.bleed,
                capRound = s.settings.capRound,
                fillOnly = s.fillOnly,
                outlineOnly = s.outlineOnly,
                mode = s.mode.ordinal,
                holeCount = s.holes.size,
                holePointCounts = holeCounts,
                holeX = allHoleX,
                holeY = allHoleY,
            )
        }
    }
}

/**
 * Bridge to the C++20 native core. All heavy math (tessellation, Trim, Carver,
 * Interpolate) runs in native code; this class only marshals data across JNI.
 */
object NativeLib {

    init {
        System.loadLibrary("cosmos")
    }

    // ------------------------------------------------------------------ tessellate

    external fun tessellateRibbon(
        px: FloatArray, py: FloatArray, pz: FloatArray, pressures: FloatArray,
        width: Float, minPressureScale: Float, colorArgb: Int,
        capRound: Boolean, closed: Boolean,
    ): NativeMesh

    external fun tessellateFill(
        px: FloatArray, py: FloatArray, pz: FloatArray,
        colorArgb: Int,
        holeX: FloatArray, holeY: FloatArray, holePointCounts: IntArray,
    ): NativeMesh

    external fun tessellateStamps(
        px: FloatArray, py: FloatArray, pz: FloatArray,
        colorArgb: Int, width: Float, lineType: Int,
    ): NativeMesh

    // ------------------------------------------------------------------ trim / carver
    // All strokes are passed as concatenated flat arrays with pointCount per stroke.
    // Output strokes are returned as an Array<NativeStroke>.

    external fun trim(
        ids: LongArray,
        pointCounts: IntArray,
        px: FloatArray, py: FloatArray, pz: FloatArray, pressures: FloatArray,
        closed: BooleanArray, materialIds: IntArray,
        widths: FloatArray, colors: IntArray, minPressureScales: FloatArray, opacities: FloatArray,
        roughnesses: FloatArray, bleeds: FloatArray,
        capRounds: BooleanArray,
        fillOnly: BooleanArray,
        outlineOnly: BooleanArray,
        modes: IntArray,
        userLocked: BooleanArray,
        lassoX: FloatArray, lassoY: FloatArray,
        threshold: Float, flatCaps: Boolean,
    ): Array<NativeStroke>

    external fun carve(
        ids: LongArray,
        pointCounts: IntArray,
        px: FloatArray, py: FloatArray, pz: FloatArray, pressures: FloatArray,
        closed: BooleanArray, materialIds: IntArray,
        widths: FloatArray, colors: IntArray, minPressureScales: FloatArray, opacities: FloatArray,
        roughnesses: FloatArray, bleeds: FloatArray, capRounds: BooleanArray,
        fillOnly: BooleanArray,
        outlineOnly: BooleanArray,
        modes: IntArray,
        userFillable: BooleanArray,
        userOutline: BooleanArray,
        userLocked: BooleanArray,
        lassoX: FloatArray, lassoY: FloatArray,
    ): Array<NativeStroke>

    // ------------------------------------------------------------------ interpolate
    // Each stroke is passed as a NativeStroke object (simpler for two-sided matching).

    external fun interpolate(
        from: Array<NativeStroke>,
        to: Array<NativeStroke>,
        factor: Float,
        flipMode: Int,
        smooth: Boolean,
        iterations: Int,
    ): Array<NativeStroke>

    // ------------------------------------------------------------------ convenience wrappers

    fun tessellateStroke(stroke: Stroke): NativeMesh {
        val pts = stroke.expandedPoints()
        val n = pts.size
        return tessellateRibbon(
            FloatArray(n) { pts[it].position.x },
            FloatArray(n) { pts[it].position.y },
            FloatArray(n) { pts[it].position.z },
            FloatArray(n) { pts[it].pressure },
            stroke.settings.width,
            stroke.settings.minPressureScale,
            stroke.settings.colorArgb,
            stroke.settings.capRound,
            stroke.closed,
        )
    }

    fun tessellateFill(points: List<StrokePoint>, colorArgb: Int,
                       holes: List<List<StrokePoint>>): NativeMesh {
        val n = points.size
        val allHoleX = holes.flatMap { h -> h.map { it.position.x } }.toFloatArray()
        val allHoleY = holes.flatMap { h -> h.map { it.position.y } }.toFloatArray()
        val holeCounts = holes.map { it.size }.toIntArray()
        return tessellateFill(
            FloatArray(n) { points[it].position.x },
            FloatArray(n) { points[it].position.y },
            FloatArray(n) { points[it].position.z },
            colorArgb,
            allHoleX, allHoleY, holeCounts,
        )
    }

    fun trimStrokes(
        strokes: List<Stroke>,
        lassoX: FloatArray, lassoY: FloatArray,
        threshold: Float, flatCaps: Boolean,
        locked: (Stroke) -> Boolean,
    ): List<Stroke> {
        val n = strokes.size
        val expanded = strokes.map { it.expandedPoints() }
        val ids = LongArray(n) { strokes[it].id }
        val pointCounts = IntArray(n) { expanded[it].size }
        val totalPoints = expanded.sumOf { it.size }
        val px = FloatArray(totalPoints)
        val py = FloatArray(totalPoints)
        val pz = FloatArray(totalPoints)
        val pressures = FloatArray(totalPoints)
        val closed = BooleanArray(n)
        val materialIds = IntArray(n)
        val widths = FloatArray(n)
        val colors = IntArray(n)
        val minPressureScales = FloatArray(n)
        val opacities = FloatArray(n)
        val roughnesses = FloatArray(n)
        val bleeds = FloatArray(n)
        val capRounds = BooleanArray(n)
        val fillOnly = BooleanArray(n)
        val outlineOnly = BooleanArray(n)
        val modes = IntArray(n)
        val userLocked = BooleanArray(n)

        var offset = 0
        for (i in strokes.indices) {
            val s = strokes[i]
            val pts = expanded[i]
            for (j in pts.indices) {
                px[offset + j] = pts[j].position.x
                py[offset + j] = pts[j].position.y
                pz[offset + j] = pts[j].position.z
                pressures[offset + j] = pts[j].pressure
            }
            offset += pts.size
            closed[i] = s.closed
            materialIds[i] = s.materialSlot
            widths[i] = s.settings.width
            colors[i] = s.settings.colorArgb
            minPressureScales[i] = s.settings.minPressureScale
            opacities[i] = s.settings.opacity
            roughnesses[i] = s.settings.roughness
            bleeds[i] = s.settings.bleed
            capRounds[i] = s.settings.capRound
            fillOnly[i] = s.fillOnly
            outlineOnly[i] = s.outlineOnly
            modes[i] = s.mode.ordinal
            userLocked[i] = locked(s)
        }

        val originals = strokes.associateBy { it.id }
        return trim(
            ids, pointCounts, px, py, pz, pressures,
            closed, materialIds,
            widths, colors, minPressureScales, opacities, roughnesses, bleeds, capRounds,
            fillOnly, outlineOnly, modes,
            userLocked,
            lassoX, lassoY, threshold, flatCaps,
        ).map { ns ->
            // Native cutter leaves untouched and locked strokes with their
            // original id and sets modified pieces to id 0. Return the exact
            // original object so smooth/curve/corner data is preserved.
            if (ns.id != 0L) originals[ns.id] ?: ns.toStroke() else ns.toStroke()
        }
    }

    fun carveStrokes(
        strokes: List<Stroke>,
        lassoX: FloatArray, lassoY: FloatArray,
        fills: (Stroke) -> Boolean,
        outlines: (Stroke) -> Boolean,
        locked: (Stroke) -> Boolean,
    ): List<Stroke> {
        val n = strokes.size
        val expanded = strokes.map { it.expandedPoints() }
        val ids = LongArray(n) { strokes[it].id }
        val pointCounts = IntArray(n) { expanded[it].size }
        val totalPoints = expanded.sumOf { it.size }
        val px = FloatArray(totalPoints)
        val py = FloatArray(totalPoints)
        val pz = FloatArray(totalPoints)
        val pressures = FloatArray(totalPoints)
        val closed = BooleanArray(n)
        val materialIds = IntArray(n)
        val widths = FloatArray(n)
        val colors = IntArray(n)
        val minPressureScales = FloatArray(n)
        val opacities = FloatArray(n)
        val roughnesses = FloatArray(n)
        val bleeds = FloatArray(n)
        val capRounds = BooleanArray(n)
        val fillOnly = BooleanArray(n)
        val outlineOnly = BooleanArray(n)
        val modes = IntArray(n)
        val userFillable = BooleanArray(n)
        val userOutline = BooleanArray(n)
        val userLocked = BooleanArray(n)

        var offset = 0
        for (i in strokes.indices) {
            val s = strokes[i]
            val pts = expanded[i]
            for (j in pts.indices) {
                px[offset + j] = pts[j].position.x
                py[offset + j] = pts[j].position.y
                pz[offset + j] = pts[j].position.z
                pressures[offset + j] = pts[j].pressure
            }
            offset += pts.size
            closed[i] = s.closed
            materialIds[i] = s.materialSlot
            widths[i] = s.settings.width
            colors[i] = s.settings.colorArgb
            minPressureScales[i] = s.settings.minPressureScale
            opacities[i] = s.settings.opacity
            roughnesses[i] = s.settings.roughness
            bleeds[i] = s.settings.bleed
            capRounds[i] = s.settings.capRound
            fillOnly[i] = s.fillOnly
            outlineOnly[i] = s.outlineOnly
            modes[i] = s.mode.ordinal
            userFillable[i] = fills(s)
            userOutline[i] = outlines(s)
            userLocked[i] = locked(s)
        }

        val originals = strokes.associateBy { it.id }
        return carve(
            ids, pointCounts, px, py, pz, pressures,
            closed, materialIds,
            widths, colors, minPressureScales, opacities, roughnesses, bleeds, capRounds,
            fillOnly, outlineOnly, modes,
            userFillable,
            userOutline,
            userLocked,
            lassoX, lassoY,
        ).map { ns ->
            if (ns.id != 0L) originals[ns.id] ?: ns.toStroke() else ns.toStroke()
        }
    }
}
