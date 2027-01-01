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

    @Test
    fun `resample smooth stroke follows expanded curve and stays smooth`() {
        val stroke = Stroke(
            id = 1L,
            points = listOf(pt(0f, 0f), pt(10f, 10f), pt(20f, 0f)),
            smooth = true,
        )
        val expanded = stroke.expandedPoints()
        val result = StrokeResampler.resample(stroke, spacing = 2f)
        assertTrue(result.smooth)
        assertTrue(result.points.size > 5)
        // Every resampled control point must lie on the smooth expanded path.
        for (p in result.points) {
            val best = distanceToPolyline(p.xy(), expanded)
            assertTrue(best < 0.05f, "point ${p.xy()} left the smooth curve by $best")
        }
    }

    @Test
    fun `resampled smooth controls reproduce the rendered curve`() {
        val stroke = Stroke(
            id = 1L,
            points = listOf(
                pt(0f, 0f),
                pt(28f, 36f),
                pt(72f, 12f),
                pt(118f, 54f),
                pt(170f, 18f),
                pt(210f, 42f),
            ),
            smooth = true,
        )
        val originalRender = stroke.expandedPoints()
        val result = StrokeResampler.resample(stroke, spacing = 24f)

        assertTrue(result.smooth)
        assertTrue(result.points.size in 8..14, "unexpected control count: ${result.points.size}")
        val resultRender = result.expandedPoints()

        var maxError = 0f
        for (p in resultRender) {
            maxError = maxOf(maxError, distanceToPolyline(p.xy(), originalRender))
        }
        for (p in originalRender) {
            maxError = maxOf(maxError, distanceToPolyline(p.xy(), resultRender))
        }
        // At zoom 1 this is under one screen pixel, so the spline looks unchanged.
        assertTrue(maxError < 1f, "smooth curve changed by $maxError world units")
    }

    @Test
    fun `resampled smooth stroke keeps sharp corner exact and broken`() {
        val stroke = Stroke(
            id = 1L,
            points = listOf(
                pt(0f, 0f),
                pt(40f, 0f, corner = true),
                pt(40f, 40f),
            ),
            smooth = true,
        )
        val result = StrokeResampler.resample(stroke, spacing = 24f)

        assertTrue(result.smooth)
        val corner = result.points.first { it.corner }
        assertEquals(40f, corner.position.x, 1e-4f)
        assertEquals(0f, corner.position.y, 1e-4f)
        assertEquals(0f, result.points.first().position.x, 1e-4f)
        assertEquals(40f, result.points.last().position.y, 1e-4f)

        val originalRender = stroke.expandedPoints()
        val resultRender = result.expandedPoints()
        var maxError = 0f
        for (p in resultRender) maxError = maxOf(maxError, distanceToPolyline(p.xy(), originalRender))
        assertTrue(maxError < 0.05f, "sharp corner shape changed by $maxError")
    }

    @Test
    fun `screen spacing converts through camera zoom`() {
        assertEquals(24f, StrokeResampler.worldSpacingForScreenPixels(24f, 1f), 1e-5f)
        assertEquals(12f, StrokeResampler.worldSpacingForScreenPixels(24f, 2f), 1e-5f)
        assertEquals(48f, StrokeResampler.worldSpacingForScreenPixels(24f, 0.5f), 1e-5f)
    }

    @Test
    fun `freehand simplification then screen resample preserves curve and sharp tips`() {
        val raw = denseFreehandWithSharpDetail()
        val simplified = StrokeSimplifier.simplify(Stroke(id = 1L, points = raw), tolerance = 2.5f)
        assertTrue(simplified.smooth)
        assertTrue(simplified.points.any { it.corner })

        val spacing = StrokeResampler.worldSpacingForScreenPixels(
            StrokeResampler.FREEHAND_SCREEN_SPACING_PX,
            zoom = 1f,
        )
        val result = StrokeResampler.resample(simplified, spacing)

        assertTrue(result.smooth)
        assertEquals(simplified.closed, result.closed)
        assertEquals(
            simplified.points.count { it.corner },
            result.points.count { it.corner },
        )
        for (corner in simplified.points.filter { it.corner }) {
            assertTrue(
                result.points.any {
                    it.corner &&
                        abs(it.position.x - corner.position.x) < 1e-4f &&
                        abs(it.position.y - corner.position.y) < 1e-4f
                },
                "sharp corner ${corner.xy()} was not preserved",
            )
        }

        val before = simplified.expandedPoints()
        val after = result.expandedPoints()
        var maxError = 0f
        for (p in after) maxError = maxOf(maxError, distanceToPolyline(p.xy(), before))
        for (p in before) maxError = maxOf(maxError, distanceToPolyline(p.xy(), after))
        assertTrue(maxError < 1.25f, "freehand shape changed by $maxError px")
        // The old brush-width spacing produced a dense polyline; screen-space
        // control spacing should leave a manageable editable set.
        assertTrue(result.points.size < before.size / 2)
    }

    private fun denseFreehandWithSharpDetail(): List<StrokePoint> {
        val points = ArrayList<StrokePoint>()
        fun line(x0: Float, y0: Float, x1: Float, y1: Float) {
            val length = kotlin.math.hypot(x1 - x0, y1 - y0)
            val steps = kotlin.math.ceil(length / 2f).toInt().coerceAtLeast(1)
            for (i in 0..steps) {
                val t = i.toFloat() / steps
                points.add(pt(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t))
            }
        }
        for (i in 0..60) {
            val x = i * 2f
            points.add(pt(x, 55f + 18f * kotlin.math.sin(x / 22f)))
        }
        line(120f, 55f, 145f, 18f)
        line(145f, 18f, 165f, 72f)
        line(165f, 72f, 190f, 45f)
        for (i in 1..55) {
            val x = 190f + i * 2f
            points.add(pt(x, 45f + 20f * kotlin.math.sin((x - 190f) / 20f)))
        }
        return points
    }

    @Test
    fun `resample closed stroke includes closing segment`() {
        val stroke = Stroke(
            id = 1L,
            points = listOf(pt(0f, 0f), pt(10f, 0f), pt(10f, 10f), pt(0f, 10f)),
            closed = true,
        )
        val spacing = 2.5f
        val result = StrokeResampler.resample(stroke, spacing = spacing)
        assertTrue(result.closed)
        assertEquals(16, result.points.size)
        // The closing edge (0,10) -> (0,0) must contain resampled points.
        assertTrue(result.points.any { p -> abs(p.position.x) < 1e-4f && p.position.y in 0.1f..9.9f })
        // Spacing is even around the ring, including the wrap from last to first.
        for (i in result.points.indices) {
            val a = result.points[i].xy()
            val b = result.points[(i + 1) % result.points.size].xy()
            assertEquals(spacing, distance(a, b), 1e-3f)
        }
    }

    @Test
    fun `resample closed stroke strips duplicate closing point`() {
        val stroke = Stroke(
            id = 1L,
            points = listOf(pt(0f, 0f), pt(10f, 0f), pt(10f, 10f), pt(0f, 10f), pt(0f, 0f)),
            closed = true,
        )
        val result = StrokeResampler.resample(stroke, spacing = 5f)
        assertEquals(8, result.points.size)
        assertTrue(distance(result.points.first().xy(), result.points.last().xy()) > 1e-3f)
    }

    private fun distanceToPolyline(p: Vec2, polyline: List<StrokePoint>): Float {
        if (polyline.isEmpty()) return Float.MAX_VALUE
        if (polyline.size == 1) return distance(p, polyline[0].xy())
        var best = Float.MAX_VALUE
        for (i in 0 until polyline.size - 1) {
            best = minOf(best, distanceToSegment(p, polyline[i].xy(), polyline[i + 1].xy()))
        }
        return best
    }

    private fun distance(a: Vec2, b: Vec2): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    private fun distanceToSegment(p: Vec2, a: Vec2, b: Vec2): Float {
        val abx = b.x - a.x
        val aby = b.y - a.y
        val len2 = abx * abx + aby * aby
        if (len2 < 1e-9f) return distance(p, a)
        val t = (((p.x - a.x) * abx + (p.y - a.y) * aby) / len2).coerceIn(0f, 1f)
        return distance(p, Vec2(a.x + abx * t, a.y + aby * t))
    }
}
