package com.abhiproooo.cosmos.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class StrokeResamplerTest {

    private fun pt(x: Float, y: Float, pressure: Float = 1f, corner: Boolean = false) =
        StrokePoint(Vec3(x, y, 0f), pressure, corner = corner)

    @Test
    fun `resample keeps endpoints and spreads points evenly`() {
        val stroke = Stroke(
            id = 1L,
            points = listOf(pt(0f, 0f), pt(10f, 0f)),
        )
        val result = StrokeResampler.resample(stroke, spacing = 2f)
        assertEquals(6, result.points.size)
        assertEquals(0f, result.points.first().position.x, 1e-4f)
        assertEquals(10f, result.points.last().position.x, 1e-4f)
        // Even spacing: 0, 2, 4, 6, 8, 10
        for (i in result.points.indices) {
            assertEquals(i.toFloat() * 2f, result.points[i].position.x, 1e-4f)
        }
    }

    @Test
    fun `resample preserves corners exactly`() {
        val stroke = Stroke(
            id = 1L,
            points = listOf(
                pt(0f, 0f),
                pt(5f, 0f, corner = true),
                pt(5f, 10f, corner = true),
                pt(10f, 10f),
            ),
        )
        val result = StrokeResampler.resample(stroke, spacing = 3f)
        // Corners at (5,0) and (5,10) must appear exactly.
        assertTrue(result.points.any { p -> p.position.x == 5f && p.position.y == 0f })
        assertTrue(result.points.any { p -> p.position.x == 5f && p.position.y == 10f })
        assertEquals(0f, result.points.first().position.x, 1e-4f)
        assertEquals(10f, result.points.last().position.x, 1e-4f)
        assertEquals(10f, result.points.last().position.y, 1e-4f)
    }

    @Test
    fun `resample interpolates pressure`() {
        val stroke = Stroke(
            id = 1L,
            points = listOf(pt(0f, 0f, pressure = 0f), pt(10f, 0f, pressure = 1f)),
        )
        val result = StrokeResampler.resample(stroke, spacing = 2.5f)
        // Point at x=5 should have pressure 0.5
        val mid = result.points.first { abs(it.position.x - 5f) < 1e-4f }
        assertEquals(0.5f, mid.pressure, 1e-4f)
    }

    @Test
    fun `resample does not modify curve-backed strokes`() {
        val curveStroke = Stroke(
            id = 1L,
            points = listOf(pt(0f, 0f), pt(10f, 0f)),
            curve = com.abhiproooo.cosmos.core.CurveData(),
        )
        val result = StrokeResampler.resample(curveStroke, spacing = 2f)
        assertSame(curveStroke, result)
    }

    @Test
    fun `resample does not modify fill-only strokes`() {
        val fillStroke = Stroke(
            id = 1L,
            points = listOf(pt(0f, 0f), pt(10f, 0f)),
            fillOnly = true,
        )
        val result = StrokeResampler.resample(fillStroke, spacing = 2f)
        assertSame(fillStroke, result)
    }

    @Test
    fun `resample with zero spacing returns unchanged`() {
        val stroke = Stroke(id = 1L, points = listOf(pt(0f, 0f), pt(10f, 0f)))
        assertSame(stroke, StrokeResampler.resample(stroke, spacing = 0f))
    }

    @Test
    fun `resample single point returns unchanged`() {
        val stroke = Stroke(id = 1L, points = listOf(pt(5f, 5f)))
        assertSame(stroke, StrokeResampler.resample(stroke, spacing = 2f))
    }

    @Test
    fun `resample closed stroke keeps endpoints as same ring`() {
        val stroke = Stroke(
            id = 1L,
            points = listOf(pt(0f, 0f), pt(10f, 0f), pt(10f, 10f), pt(0f, 10f)),
            closed = true,
        )
        val result = StrokeResampler.resample(stroke, spacing = 5f)
        assertTrue(result.points.size >= 4)
        // First and last points should be the ring endpoints
        assertEquals(0f, result.points.first().position.x, 1e-4f)
        assertEquals(0f, result.points.first().position.y, 1e-4f)
    }
}
