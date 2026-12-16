package com.abhiproooo.cosmos.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CurveJoinTest {

    private fun curveStroke(id: Long, curve: CurveData, width: Float = 8f): Stroke {
        val built = CurveStroke.of(CurveEvaluator.samples(curve), StrokeSettings(width = width))
        return Stroke(
            id = id,
            points = built.points,
            settings = built.settings,
            closed = curve.isClosed,
            curve = curve,
        )
    }

    private fun polyStroke(id: Long, vararg points: Pair<Float, Float>, closed: Boolean = false): Stroke =
        Stroke(
            id = id,
            points = points.map { (x, y) -> StrokePoint(Vec3(x, y, 0f), 1f) },
            settings = StrokeSettings(width = 8f),
            closed = closed,
        )

    private fun anchors(curve: CurveData): List<Vec2> =
        CurveEvaluator.sample(curve)

    @Test
    fun `two arcs that share both endpoints weld into a closed curve`() {
        val top = CurvePrimitives.bezierArc(Vec2(0f, 0f), Vec2(100f, 0f), Vec2(50f, 80f))
        val bottom = CurvePrimitives.bezierArc(Vec2(100f, 0f), Vec2(0f, 0f), Vec2(50f, -80f))
        val result = CurveJoin.join(
            listOf(curveStroke(1L, top), curveStroke(2L, bottom)),
            tolerance = 2f,
        )
        assertTrue(result.ok, "weld failed with ${result.failure}")
        assertTrue(result.closed)
        val curve = assertNotNull(result.curve)
        assertTrue(curve.cyclic)
        assertEquals(CurveKind.BEZIER, curve.kind)
        // Two arcs joined at both ends become a two-anchor cyclic curve.
        assertEquals(2, curve.points.size)
        val samples = anchors(curve)
        val maxY = samples.maxOf { it.y }
        val minY = samples.minOf { it.y }
        assertTrue(maxY > 35f, "top of lens was $maxY")
        assertTrue(minY < -35f, "bottom of lens was $minY")
    }

    @Test
    fun `two arcs joined at one end stay open`() {
        val left = CurvePrimitives.bezierArc(Vec2(0f, 0f), Vec2(100f, 0f), Vec2(50f, 40f))
        val right = CurvePrimitives.bezierArc(Vec2(100f, 0f), Vec2(200f, 0f), Vec2(150f, 40f))
        val result = CurveJoin.join(
            listOf(curveStroke(1L, left), curveStroke(2L, right)),
            tolerance = 2f,
        )
        assertTrue(result.ok, "weld failed with ${result.failure}")
        assertTrue(!result.closed)
        val curve = assertNotNull(result.curve)
        assertTrue(!curve.cyclic)
        assertEquals(3, curve.points.size)
        assertEquals(0f, curve.points.first().position.x, 0.01f)
        assertEquals(200f, curve.points.last().position.x, 0.01f)
    }

    @Test
    fun `welding reverses a stroke whose far end meets the chain`() {
        val left = CurvePrimitives.bezierArc(Vec2(0f, 0f), Vec2(100f, 0f), Vec2(50f, 50f))
        val reversedRight = CurvePrimitives.bezierArc(Vec2(200f, 0f), Vec2(100f, 0f), Vec2(150f, 50f))
        val result = CurveJoin.join(
            listOf(curveStroke(1L, left), curveStroke(2L, reversedRight)),
            tolerance = 2f,
        )
        assertTrue(result.ok, "weld failed with ${result.failure}")
        val curve = assertNotNull(result.curve)
        val points = curve.points
        assertEquals(3, points.size)
        assertEquals(0f, points.first().position.x, 0.01f)
        assertEquals(200f, points.last().position.x, 0.01f)
        // Still open because the free ends are far apart.
        assertTrue(!result.closed)
    }

    @Test
    fun `remote endpoints are refused instead of drawing a bridge`() {
        val a = CurvePrimitives.bezierArc(Vec2(0f, 0f), Vec2(100f, 0f), Vec2(50f, 40f))
        val b = CurvePrimitives.bezierArc(Vec2(130f, 0f), Vec2(230f, 0f), Vec2(180f, 40f))
        val result = CurveJoin.join(
            listOf(curveStroke(1L, a), curveStroke(2L, b)),
            tolerance = 5f,
        )
        assertTrue(!result.ok)
        assertEquals(CurveJoin.Failure.ENDS_TOO_FAR, result.failure)
        assertNull(result.curve)
    }

    @Test
    fun `closed strokes and NURBS curves are rejected`() {
        val circle = curveStroke(1L, CurvePrimitives.bezierCircle(Vec2(0f, 0f), 40f))
        val arc = curveStroke(2L, CurvePrimitives.bezierArc(Vec2(40f, 0f), Vec2(80f, 0f), Vec2(60f, 30f)))
        assertEquals(
            CurveJoin.Failure.CLOSED_STROKE,
            CurveJoin.join(listOf(circle, arc), tolerance = 5f).failure,
        )

        val nurbs = CurveData(
            kind = CurveKind.NURBS,
            points = listOf(
                CurvePoint(Vec2(0f, 0f)),
                CurvePoint(Vec2(20f, 20f)),
                CurvePoint(Vec2(40f, 0f)),
            ),
        )
        val plainArc = curveStroke(3L, CurvePrimitives.bezierArc(Vec2(40f, 0f), Vec2(80f, 0f), Vec2(60f, 30f)))
        assertEquals(
            CurveJoin.Failure.UNSUPPORTED_CURVE,
            CurveJoin.join(listOf(curveStroke(4L, nurbs), plainArc), tolerance = 5f).failure,
        )
    }

    @Test
    fun `two polylines weld into a closed polygon and keep plain points`() {
        val first = polyStroke(1L, 0f to 0f, 50f to 40f, 100f to 0f)
        val second = polyStroke(2L, 100f to 0f, 0f to 0f)
        val result = CurveJoin.join(listOf(first, second), tolerance = 2f)
        assertTrue(result.ok, "weld failed with ${result.failure}")
        assertTrue(result.closed)
        assertNull(result.curve)
        assertEquals(3, result.points.size)
        val xs = result.points.map { it.position.x }
        assertTrue(xs.any { abs(it - 50f) < 0.01f })
        assertTrue(xs.any { abs(it - 100f) < 0.01f })
    }

    @Test
    fun `welding an arc with a straight stroke makes a closed editable curve`() {
        val arc = CurvePrimitives.bezierArc(Vec2(0f, 0f), Vec2(100f, 0f), Vec2(50f, 80f))
        val chord = polyStroke(2L, 100f to 0f, 0f to 0f)
        val result = CurveJoin.join(
            listOf(curveStroke(1L, arc), chord),
            tolerance = 2f,
        )
        assertTrue(result.ok, "weld failed with ${result.failure}")
        assertTrue(result.closed)
        val curve = assertNotNull(result.curve)
        assertTrue(curve.cyclic)
        assertEquals(2, curve.points.size)
        val samples = anchors(curve)
        assertTrue(samples.any { it.y > 35f }, "arc half was lost")
        assertTrue(samples.any { it.y < 1f }, "straight chord half was lost")
    }

    @Test
    fun `welded curve keeps the brush width and the closed flag`() {
        val top = CurvePrimitives.bezierArc(Vec2(0f, 0f), Vec2(100f, 0f), Vec2(50f, 80f))
        val bottom = CurvePrimitives.bezierArc(Vec2(100f, 0f), Vec2(0f, 0f), Vec2(50f, -80f))
        val result = CurveJoin.join(
            listOf(curveStroke(1L, top, width = 12f), curveStroke(2L, bottom, width = 12f)),
            tolerance = 2f,
        )
        assertTrue(result.ok)
        // CurveStroke multiplies the brush width by MAX_RADIUS once.
        assertEquals(12f * CurveStroke.MAX_RADIUS, result.settings.width, 0.01f)
        assertEquals(0f, result.settings.minPressureScale, 0.001f)
    }
}
