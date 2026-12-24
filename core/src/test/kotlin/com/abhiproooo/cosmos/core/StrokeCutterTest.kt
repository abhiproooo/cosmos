package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse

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

class RegionFillTest {

    private fun pt(x: Float, y: Float) = StrokePoint(Vec3(x, y, 0f), 1f)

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
    }
}
