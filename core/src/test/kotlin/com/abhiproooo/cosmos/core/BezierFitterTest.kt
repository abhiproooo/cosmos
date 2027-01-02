package com.abhiproooo.cosmos.core

import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BezierFitterTest {

    private fun pt(x: Float, y: Float, pressure: Float = 1f, corner: Boolean = false) =
        StrokePoint(Vec3(x, y, 0f), pressure, corner = corner)

    @Test
    fun `straight line fits to three bezier anchors and keeps pressure`() {
        val points = List(61) { i ->
            val t = i / 60f
            pt(
                x = 240f * t,
                y = if (i % 2 == 0) 0.25f else -0.25f,
                pressure = t,
            )
        }
        val stroke = Stroke(
            id = 1L,
            points = points,
            settings = StrokeSettings(width = 7f, colorArgb = 0xFF123456.toInt()),
        )

        val fitted = BezierFitter.fit(stroke, maxError = 3.5f)
        val curve = fitted.curve
        assertNotNull(curve)
        assertEquals(3, curve.points.size)
        assertFalse(curve.cyclic)
        assertFalse(fitted.closed)
        assertEquals(7f, fitted.settings.width, 1e-5f)

        val expanded = fitted.expandedPoints()
        assertTrue(expanded.size > 3)
        assertTrue(expanded.first().pressure < 0.02f)
        assertTrue(expanded.last().pressure > 0.98f)
        for (p in expanded) {
            assertTrue(kotlin.math.abs(p.position.y) < 0.75f, "line drifted: ${p.position.y}")
        }
    }

    @Test
    fun `closed circle fits to four bezier anchors`() {
        val points = List(96) { i ->
            val angle = 2f * Math.PI.toFloat() * i / 96f
            pt(100f * cos(angle), 100f * sin(angle))
        }
        val stroke = Stroke(id = 2L, points = points, closed = true)

        val fitted = BezierFitter.fit(stroke, maxError = 3f)
        val curve = fitted.curve
        assertNotNull(curve)
        assertEquals(4, curve.points.size)
        assertTrue(curve.cyclic)
        assertTrue(fitted.closed)

        val expanded = fitted.expandedPoints()
        assertTrue(expanded.size >= 32)
        for (p in expanded) {
            val radius = kotlin.math.sqrt(
                p.position.x * p.position.x + p.position.y * p.position.y,
            )
            assertTrue(radius in 98.5f..101.5f, "bad circle radius $radius")
        }
    }

    @Test
    fun `eraser geometry cuts fitted bezier sampled geometry`() {
        val points = List(61) { i ->
            val t = i / 60f
            pt(200f * t, 0f)
        }
        val fitted = BezierFitter.fit(Stroke(id = 9L, points = points), 3f)
        val sampledBefore = fitted.expandedPoints()
        assertTrue(sampledBefore.size > 10)

        val result = EraserGeometry.eraseStroke(
            stroke = fitted,
            from = Vec2(90f, -20f),
            to = Vec2(110f, 20f),
            radius = 12f,
            newId = { 900L },
        )

        assertTrue(result.changed)
        assertTrue(result.strokes.isNotEmpty())
        val remaining = result.strokes.flatMap { it.expandedPoints() }
        assertTrue(remaining.none { it.position.x in 92f..108f && kotlin.math.abs(it.position.y) < 12f })
    }

    @Test
    fun `sharp corner keeps independent bezier handles`() {
        val points = listOf(
            pt(0f, 0f),
            pt(50f, 50f, corner = true),
            pt(100f, 0f),
        )
        val stroke = Stroke(id = 3L, points = points)

        val fitted = BezierFitter.fit(stroke, maxError = 3f)
        val curve = fitted.curve
        assertNotNull(curve)
        assertEquals(3, curve.points.size)
        assertTrue(fitted.points[1].corner)

        val tip = curve.points[1]
        val incomingHandle = tip.left - tip.position
        val outgoingHandle = tip.right - tip.position
        val cross = incomingHandle.x * outgoingHandle.y - incomingHandle.y * outgoingHandle.x
        assertTrue(kotlin.math.abs(cross) > 1f, "corner handles were smoothed together")

        val expanded = fitted.expandedPoints()
        assertTrue(expanded.any { it.position.x in 48f..52f && it.position.y in 48f..52f })
    }
}
