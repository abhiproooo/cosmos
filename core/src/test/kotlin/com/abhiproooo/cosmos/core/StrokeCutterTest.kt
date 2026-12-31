package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import kotlin.test.assertSame

class StrokeCutterTest {

    private fun pt(x: Float, y: Float) = StrokePoint(Vec3(x, y, 0f), 1f)

    private fun stroke(id: Long, points: List<Pair<Float, Float>>, closed: Boolean = false): Stroke =
        Stroke(id = id, points = points.map { pt(it.first, it.second) }, closed = closed)

    // Horizontal stroke sampled every 4 units; a vertical stroke crosses it at (10, 0).
    private val crossingScene = listOf(
        stroke(1L, listOf(0f to 0f, 4f to 0f, 8f to 0f, 12f to 0f, 16f to 0f, 20f to 0f)), // id 1
        stroke(2L, listOf(10f to -10f, 10f to 10f)), // id 2, crosses id 1 at (10, 0)
    )

    @Test
    fun `trim inside lasso removes the middle and snaps cuts to the crossing`() {
        val lasso = listOf(Vec2(6f, -2f), Vec2(14f, -2f), Vec2(14f, 2f), Vec2(6f, 2f))
        val result = StrokeCutter.trim(
            strokes = crossingScene,
            lasso = lasso,
            newId = { 100L },
            flatCaps = false,
        )
        // Vertical stroke untouched; horizontal stroke cut into two pieces snapped at x=10.
        assertEquals(3, result.size, "unexpected result: $result")
        // Both horizontal pieces end at the snapped crossing x=10. The vertical
        // stroke sits entirely at x=10 so it does not count as a cut piece.
        val snapped = result.filter { it.points.any { p -> abs(p.position.x - 10f) < 0.01f } &&
            it.points.any { p -> p.position.x != 10f } }
        assertEquals(2, snapped.size, "expected both pieces to snap to the crossing: $result")
        // No interior samples survive inside the lasso.
        assertFalse(result.any { it.points.any { p ->
            p.position.x > 6f && p.position.x < 14f && abs(p.position.x - 10f) > 0.01f
        }})
    }

    @Test
    fun `trim lasso containing a whole stroke removes it`() {
        val lasso = listOf(Vec2(2f, -2f), Vec2(22f, -2f), Vec2(22f, 2f), Vec2(2f, 2f))
        val result = StrokeCutter.trim(
            strokes = crossingScene, lasso = lasso, newId = { 100L },
            flatCaps = false,
        )
        assertEquals(1, result.size) // only the vertical stroke survives
        assertEquals(2L, result.first().id)
    }

    @Test
    fun `trim lasso containing nothing leaves everything`() {
        val lasso = listOf(Vec2(100f, 100f), Vec2(120f, 100f), Vec2(120f, 120f), Vec2(100f, 120f))
        val result = StrokeCutter.trim(
            strokes = crossingScene, lasso = lasso, newId = { 100L },
            flatCaps = false,
        )
        assertEquals(2, result.size)
    }

    @Test
    fun `trim skips locked materials`() {
        val unlocked = stroke(1L, listOf(0f to 0f, 20f to 0f))
        val locked = stroke(2L, listOf(0f to 10f, 20f to 10f)).copy(materialSlot = 99)
        val scene = listOf(unlocked, locked)
        val lasso = listOf(Vec2(5f, 9f), Vec2(15f, 9f), Vec2(15f, 11f), Vec2(5f, 11f))
        val result = StrokeCutter.trim(
            strokes = scene, lasso = lasso, newId = { 100L },
            flatCaps = false,
            locked = { it.materialSlot == 99 },
        )
        assertEquals(2, result.size) // locked stroke untouched but still present
    }

    @Test
    fun `carve lasso inside a closed stroke creates a hole`() {
        val square = stroke(
            1L,
            listOf(0f to 0f, 20f to 0f, 20f to 20f, 0f to 20f),
            closed = true,
        )
        val lasso = listOf(Vec2(8f, 8f), Vec2(12f, 8f), Vec2(12f, 12f), Vec2(8f, 12f))
        val result = StrokeCutter.carve(
            strokes = listOf(square),
            lasso = lasso,
            newId = { 100L },
            fills = { true },
            outlines = { false },
        )
        assertTrue(result.any { it.holes.isNotEmpty() }, "expected a hole: $result")
        assertEquals(1, result.first().holes.size)
        assertEquals(4, result.first().holes.first().size)
    }

    @Test
    fun `carve lasso crossing an open stroke splits it`() {
        val open = stroke(1L, listOf(0f to 0f, 10f to 0f, 20f to 0f))
        val lasso = listOf(Vec2(8f, -2f), Vec2(12f, -2f), Vec2(12f, 2f), Vec2(8f, 2f))
        val result = StrokeCutter.carve(
            strokes = listOf(open),
            lasso = lasso,
            newId = { 100L },
            fills = { false },
            outlines = { false },
        )
        assertTrue(result.size >= 2, "expected the stroke to split: $result")
    }
    @Test
    fun `trim leaves uncut and locked strokes exactly unchanged`() {
        val uncut = stroke(1L, listOf(0f to 0f, 10f to 0f))
        val locked = stroke(2L, listOf(5f to 5f, 15f to 5f))
        val lasso = listOf(Vec2(4f, 4f), Vec2(16f, 4f), Vec2(16f, 6f), Vec2(4f, 6f))
        val result = StrokeCutter.trim(
            strokes = listOf(uncut, locked),
            lasso = lasso,
            newId = { 100L },
            flatCaps = false,
            locked = { it.id == 2L },
        )
        assertEquals(2, result.size)
        assertSame(uncut, result[0])
        assertSame(locked, result[1])
    }

    @Test
    fun `trim with lasso missing everything keeps same stroke instances`() {
        val result = StrokeCutter.trim(
            strokes = crossingScene,
            lasso = listOf(Vec2(100f, 100f), Vec2(120f, 100f), Vec2(120f, 120f), Vec2(100f, 120f)),
            newId = { 100L },
            flatCaps = false,
        )
        assertEquals(2, result.size)
        assertSame(crossingScene[0], result[0])
        assertSame(crossingScene[1], result[1])
    }

    @Test
    fun `carve leaves uncut and locked strokes exactly unchanged`() {
        val uncut = stroke(1L, listOf(0f to 0f, 10f to 0f))
        val locked = stroke(2L, listOf(5f to 5f, 15f to 5f))
        val lasso = listOf(Vec2(4f, 4f), Vec2(16f, 4f), Vec2(16f, 6f), Vec2(4f, 6f))
        val result = StrokeCutter.carve(
            strokes = listOf(uncut, locked),
            lasso = lasso,
            newId = { 100L },
            fills = { false },
            outlines = { false },
            locked = { it.id == 2L },
        )
        assertEquals(2, result.size)
        assertSame(uncut, result[0])
        assertSame(locked, result[1])
    }
}

class StrokeInterpolatorTest {

    private fun pt(x: Float, y: Float, p: Float = 1f) = StrokePoint(Vec3(x, y, 0f), p)

    @Test
    fun `interpolating two single-point strokes lands at the midpoint`() {
        val from = listOf(Stroke(id = 1L, points = listOf(pt(0f, 0f))))
        val to = listOf(Stroke(id = 2L, points = listOf(pt(10f, 0f))))
        val result = StrokeInterpolator.interpolate(from, to, 0.5f, InterpolationSettings()) { 10L }
        assertEquals(1, result.size)
        assertEquals(5f, result.first().points.first().position.x, 0.001f)
        assertEquals(0f, result.first().points.first().position.y, 0.001f)
    }

    @Test
    fun `factor 0 returns the from stroke, factor 1 returns the to stroke`() {
        val from = listOf(Stroke(id = 1L, points = listOf(pt(0f, 0f))))
        val to = listOf(Stroke(id = 2L, points = listOf(pt(10f, 0f))))
        assertEquals(0f, StrokeInterpolator.interpolate(from, to, 0f) { 10L }.first().points.first().position.x, 0.001f)
        assertEquals(10f, StrokeInterpolator.interpolate(from, to, 1f) { 10L }.first().points.first().position.x, 0.001f)
    }

    @Test
    fun `flip automatic picks the shorter travel`() {
        // from=(0,0)->(10,0), to listed in reverse. AUTO flip reverses the next
        // stroke so points stay put instead of crossing over, so at factor 0.5
        // the result equals the from stroke rather than the crossed midpoint.
        val from = listOf(Stroke(id = 1L, points = listOf(pt(0f, 0f), pt(10f, 0f))))
        val to = listOf(Stroke(id = 2L, points = listOf(pt(10f, 0f), pt(0f, 0f))))
        val result = StrokeInterpolator.interpolate(from, to, 0.5f,
            InterpolationSettings(flipMode = FlipMode.AUTO)) { 10L }
        assertEquals(1, result.size)
        assertEquals(2, result.first().points.size)
        assertEquals(0f, result.first().points.first().position.x, 0.001f)
        assertEquals(10f, result.first().points.last().position.x, 0.001f)
    }

    @Test
    fun `strokes present in only one key pass through unchanged`() {
        val from = listOf(Stroke(id = 1L, points = listOf(pt(0f, 0f))))
        val to = listOf(
            Stroke(id = 2L, points = listOf(pt(10f, 0f))),
            Stroke(id = 3L, points = listOf(pt(50f, 50f))),
        )
        val result = StrokeInterpolator.interpolate(from, to, 0.5f,
            InterpolationSettings(flipMode = FlipMode.NONE)) { 10L }
        assertEquals(2, result.size) // one blended + the extra carried over
        assertTrue(result.any { it.points.any { p -> p.position.x == 50f } })
    }

    @Test
    fun `smooth moves interior points toward their neighbours`() {
        val from = listOf(Stroke(id = 1L, points = listOf(pt(0f, 0f), pt(10f, 10f), pt(20f, 0f))))
        val to = listOf(Stroke(id = 2L, points = listOf(pt(0f, 0f), pt(10f, 0f), pt(20f, 0f))))
        val plain = StrokeInterpolator.interpolate(from, to, 0.5f,
            InterpolationSettings(flipMode = FlipMode.NONE, smooth = false)) { 10L }
        val smooth = StrokeInterpolator.interpolate(from, to, 0.5f,
            InterpolationSettings(flipMode = FlipMode.NONE, smooth = true, iterations = 4)) { 10L }
        val pPlain = abs(plain.first().points[1].position.y)
        val pSmooth = abs(smooth.first().points[1].position.y)
        assertTrue(pSmooth <= pPlain,
            "expected smoothing to flatten: plain=$pPlain smooth=$pSmooth")
    }
}

private fun abs(v: Float): Float = if (v < 0f) -v else v

class FillTessellatorHoleTest {

    @Test
    fun `concave square loop with a central hole tessellates`() {
        val outer = listOf(
            pt(0f, 0f), pt(20f, 0f), pt(20f, 20f), pt(0f, 20f),
        )
        val hole = listOf(
            pt(8f, 8f), pt(12f, 8f), pt(12f, 12f), pt(8f, 12f),
        )
        val mesh = FillTessellator.tessellate(outer, 0xFF112233.toInt(), holes = listOf(hole))
        assertTrue(mesh.indexCount > 0, "expected a non-empty fill mesh with a hole: ${mesh.indexCount}")
    }

    @Test
    fun `FillTessellator still accepts the two-arg call`() {
        val loop = listOf(pt(0f, 0f), pt(10f, 0f), pt(10f, 10f), pt(0f, 10f))
        val mesh = FillTessellator.tessellate(loop, 0xFF112233.toInt())
        assertEquals(2 * 3, mesh.indexCount)
    }

    private fun pt(x: Float, y: Float) = StrokePoint(Vec3(x, y, 0f), 1f)
}

class StrokeRenderModeTest {

    private val both = Material(
        id = 1L,
        name = "Both",
        strokeColorArgb = 0xFF000000.toInt(),
        fillColorArgb = 0xFFFFFFFF.toInt(),
        strokeEnabled = true,
        fillEnabled = true,
    )

    @Test
    fun `stroke mode gates fill and outline independently`() {
        val closed = Stroke(id = 1L, points = listOf(StrokePoint(Vec3(0f, 0f, 0f))), closed = true)
        assertTrue(closed.copy(mode = StrokeMode.BOTH).drawsFill(both))
        assertTrue(closed.copy(mode = StrokeMode.BOTH).drawsOutline(both))
        assertFalse(closed.copy(mode = StrokeMode.STROKE).drawsFill(both))
        assertTrue(closed.copy(mode = StrokeMode.STROKE).drawsOutline(both))
        assertTrue(closed.copy(mode = StrokeMode.FILL).drawsFill(both))
        assertFalse(closed.copy(mode = StrokeMode.FILL).drawsOutline(both))
    }

    @Test
    fun `fill outline flags and material toggles gate each half`() {
        val closed = Stroke(id = 1L, points = listOf(StrokePoint(Vec3(0f, 0f, 0f))), closed = true)
        assertFalse(closed.copy(fillOnly = true, mode = StrokeMode.BOTH).drawsOutline(both))
        assertTrue(closed.copy(fillOnly = true, mode = StrokeMode.BOTH).drawsFill(both))
        assertFalse(closed.copy(outlineOnly = true, mode = StrokeMode.BOTH).drawsFill(both))
        assertTrue(closed.copy(outlineOnly = true, mode = StrokeMode.BOTH).drawsOutline(both))
        val strokeOnly = both.copy(fillEnabled = false)
        assertFalse(closed.drawsFill(strokeOnly))
        val fillOnly = both.copy(strokeEnabled = false)
        assertFalse(closed.drawsOutline(fillOnly))
        assertFalse(closed.copy(closed = false).copy(mode = StrokeMode.BOTH).drawsFill(both))
    }
}

class RegionFillTest {

    private fun pt(x: Float, y: Float) = StrokePoint(Vec3(x, y, 0f), 1f)

    private fun square(
        id: Long = 1L,
        x0: Float = 0f,
        y0: Float = 0f,
        x1: Float = 40f,
        y1: Float = 40f,
    ) = Stroke(
        id = id,
        points = listOf(pt(x0, y0), pt(x1, y0), pt(x1, y1), pt(x0, y1)),
        settings = StrokeSettings(width = 8f),
        closed = true,
    )

    private fun distanceToStroke(point: Vec2, stroke: Stroke): Float {
        val pts = stroke.expandedPoints().map { it.xy() }
        val pairs = if (stroke.closed) pts.size else pts.size - 1
        var best = Float.MAX_VALUE
        for (i in 0 until pairs) {
            val a = pts[i]
            val b = pts[(i + 1) % pts.size]
            best = minOf(best, Polygons.distanceToSegment(point, a, b))
        }
        return best
    }

    @Test
    fun `closed square fill follows the stroke centerline without inset or steps`() {
        val stroke = square()
        val regions = RegionFill.findRegions(listOf(stroke), seed = Vec2(20f, 20f), precision = 128)
        assertEquals(1, regions.size)
        val outer = regions.first().outer
        assertEquals(4, outer.size, "expected a clean four-corner ring: $outer")
        assertEquals(1600f, abs(Polygons.signedArea(outer)), 0.5f)
        assertTrue(outer.all { distanceToStroke(it, stroke) < 1e-3f }, "ring left the centerline: $outer")
    }

    @Test
    fun `curved fill vertices stay on the authored centerline`() {
        val circle = Stroke(
            id = 1L,
            points = (0 until 40).map { i ->
                val a = (i.toFloat() / 40f) * (Math.PI * 2).toFloat()
                pt(20f + kotlin.math.cos(a) * 20f, 20f + kotlin.math.sin(a) * 20f)
            },
            settings = StrokeSettings(width = 8f),
            closed = true,
        )
        val regions = RegionFill.findRegions(listOf(circle), seed = Vec2(20f, 20f), precision = 128)
        assertEquals(1, regions.size)
        val outer = regions.first().outer
        assertTrue(outer.size >= 12, "too few points for a circle: ${outer.size}")
        assertTrue(
            outer.all { distanceToStroke(it, circle) < 1e-2f },
            "circle fill has an inset or stairstep sample: $outer",
        )
    }

    @Test
    fun `two nested loops produce an outer region with a hole and fill the hole separately`() {
        val outerStroke = square(id = 1L)
        val innerStroke = square(id = 2L, x0 = 12f, y0 = 12f, x1 = 28f, y1 = 28f)
        val ringRegions = RegionFill.findRegions(
            listOf(outerStroke, innerStroke),
            seed = Vec2(5f, 20f),
            precision = 128,
        )
        assertEquals(1, ringRegions.size)
        val ring = ringRegions.first()
        assertEquals(1600f, abs(Polygons.signedArea(ring.outer)), 0.5f)
        assertEquals(1, ring.holes.size)
        assertEquals(256f, abs(Polygons.signedArea(ring.holes.first())), 0.5f)
        assertTrue(RegionFill.containsRegion(ring, Vec2(5f, 20f)))
        assertFalse(RegionFill.containsRegion(ring, Vec2(20f, 20f)))

        val holeRegions = RegionFill.findRegions(
            listOf(outerStroke, innerStroke),
            seed = Vec2(20f, 20f),
            precision = 128,
        )
        assertEquals(1, holeRegions.size)
        assertEquals(256f, abs(Polygons.signedArea(holeRegions.first().outer)), 0.5f)
    }

    @Test
    fun `two separated closed loops each produce a region`() {
        val strokes = listOf(
            Stroke(id = 1L, points = listOf(pt(0f, 0f), pt(10f, 0f), pt(10f, 10f), pt(0f, 10f)), closed = true),
            Stroke(id = 2L, points = listOf(pt(30f, 0f), pt(40f, 0f), pt(40f, 10f), pt(30f, 10f)), closed = true),
        )
        val regions = RegionFill.findRegions(strokes, seed = Vec2(5f, 5f), precision = 128)
        assertEquals(1, regions.size)
        assertFalse(regions.first().touchesBorder)
        val regions2 = RegionFill.findRegions(strokes, seed = Vec2(35f, 5f), precision = 128)
        assertEquals(1, regions2.size)
    }

    @Test
    fun `a seed outside any loop finds no region`() {
        val strokes = listOf(
            Stroke(id = 1L, points = listOf(pt(0f, 0f), pt(10f, 0f), pt(10f, 10f), pt(0f, 10f)), closed = true),
        )
        val regions = RegionFill.findRegions(strokes, seed = Vec2(50f, 50f), precision = 128)
        assertTrue(regions.isEmpty())
    }

    @Test
    fun `concave L shape keeps its authored corners on the centerline`() {
        val l = Stroke(
            id = 1L,
            points = listOf(
                pt(0f, 0f), pt(40f, 0f), pt(40f, 15f),
                pt(15f, 15f), pt(15f, 40f), pt(0f, 40f),
            ),
            settings = StrokeSettings(width = 8f),
            closed = true,
        )
        val regions = RegionFill.findRegions(listOf(l), seed = Vec2(7f, 30f), precision = 128)
        assertEquals(1, regions.size)
        val outer = regions.first().outer
        assertEquals(6, outer.size, "expected six authored corners: $outer")
        assertEquals(975f, abs(Polygons.signedArea(outer)), 0.5f)
        assertTrue(outer.all { distanceToStroke(it, l) < 1e-3f }, "concave ring left centerline: $outer")
    }

    @Test
    fun `two inner loops become two holes in the outer region`() {
        val outer = square(id = 1L)
        val holeA = square(id = 2L, x0 = 8f, y0 = 8f, x1 = 16f, y1 = 16f)
        val holeB = square(id = 3L, x0 = 24f, y0 = 24f, x1 = 32f, y1 = 32f)
        val ring = RegionFill.findRegions(
            listOf(outer, holeA, holeB),
            seed = Vec2(4f, 20f),
            precision = 128,
        )
        assertEquals(1, ring.size)
        val region = ring.first()
        assertEquals(1600f, abs(Polygons.signedArea(region.outer)), 0.5f)
        assertEquals(2, region.holes.size)
        assertEquals(128f, region.holes.sumOf { abs(Polygons.signedArea(it)).toDouble() }.toFloat(), 1f)
        assertFalse(RegionFill.containsRegion(region, Vec2(12f, 12f)))
        assertFalse(RegionFill.containsRegion(region, Vec2(28f, 28f)))
        assertTrue(RegionFill.containsRegion(region, Vec2(20f, 20f)))

        val insideHole = RegionFill.findRegions(
            listOf(outer, holeA, holeB),
            seed = Vec2(12f, 12f),
            precision = 128,
        )
        assertEquals(1, insideHole.size)
        assertEquals(64f, abs(Polygons.signedArea(insideHole.first().outer)), 0.5f)
    }

    @Test
    fun `carved hole rings on a closed stroke are respected by region fill`() {
        val innerPts = listOf(pt(12f, 12f), pt(28f, 12f), pt(28f, 28f), pt(12f, 28f))
        val carved = square(id = 1L).copy(
            holes = listOf(innerPts),
        )
        val ring = RegionFill.findRegions(listOf(carved), seed = Vec2(5f, 20f), precision = 128)
        assertEquals(1, ring.size)
        assertEquals(1600f, abs(Polygons.signedArea(ring.first().outer)), 0.5f)
        assertEquals(1, ring.first().holes.size)
        assertEquals(256f, abs(Polygons.signedArea(ring.first().holes.first())), 0.5f)

        val inside = RegionFill.findRegions(listOf(carved), seed = Vec2(20f, 20f), precision = 128)
        assertEquals(1, inside.size)
        assertEquals(256f, abs(Polygons.signedArea(inside.first().outer)), 0.5f)
    }

    @Test
    fun `gap closure bridges a small break in an open outline`() {
        // A square ring with an 8-unit break in its left edge.
        val stroke = Stroke(
            id = 1L,
            points = listOf(pt(0f, 0f), pt(40f, 0f), pt(40f, 40f), pt(0f, 40f), pt(0f, 8f)),
            settings = StrokeSettings(width = 2f),
        )
        val open = RegionFill.findRegions(listOf(stroke), seed = Vec2(20f, 20f), precision = 128)
        assertTrue(open.isEmpty())
        val bridged = RegionFill.findRegions(
            listOf(stroke),
            seed = Vec2(20f, 20f),
            precision = 128,
            gap = 12f,
        )
        assertEquals(1, bridged.size)
        assertFalse(bridged.first().touchesBorder)
        assertEquals(1600f, abs(Polygons.signedArea(bridged.first().outer)), 0.5f)
    }
}
