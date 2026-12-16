package com.abhiproooo.cosmos.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CurveEvaluatorTest {

    private fun point(x: Float, y: Float) = CurvePoint(Vec2(x, y))

    @Test
    fun `auto handles keep a two point bezier straight`() {
        val curve = CurveData(points = listOf(point(0f, 0f), point(30f, 0f)))
        val sampled = CurveEvaluator.sample(curve)
        assertTrue(sampled.size > 2)
        val middle = sampled[sampled.size / 2]
        assertEquals(15f, middle.x, 0.01f)
        assertEquals(0f, middle.y, 0.01f)
    }

    @Test
    fun `auto handles of a middle point are collinear`() {
        val curve = CurveData(
            points = listOf(point(0f, 0f), point(20f, 10f), point(40f, 0f)),
        )
        val resolved = CurveEvaluator.resolved(curve).points[1]
        val toLeft = resolved.left - resolved.position
        val toRight = resolved.right - resolved.position
        // Opposite directions with a positive dot between one and the
        // negated other.
        assertEquals(0f, (toLeft + toRight).length(), 0.01f)
        assertTrue(toLeft.dot(toRight) < 0f)
    }

    @Test
    fun `vector handles aim at the neighbours`() {
        val curve = CurveData(
            points = listOf(point(0f, 0f), point(10f, 10f), point(10f, 0f)),
        )
        // Middle point uses vector handles.
        val vector = curve.copy(
            points = curve.points.mapIndexed { i, p ->
                if (i == 1) p.copy(handleType = HandleType.VECTOR) else p
            },
        )
        val resolved = CurveEvaluator.resolved(vector).points[1]
        val leftDir = (resolved.left - resolved.position).normalized()
        val rightDir = (resolved.right - resolved.position).normalized()
        val toPrev = (vector.points[0].position - resolved.position).normalized()
        val toNext = (vector.points[2].position - resolved.position).normalized()
        assertEquals(toPrev.x, leftDir.x, 0.001f)
        assertEquals(toPrev.y, leftDir.y, 0.001f)
        assertEquals(toNext.x, rightDir.x, 0.001f)
        assertEquals(toNext.y, rightDir.y, 0.001f)
    }

    @Test
    fun `bezier split keeps the curve shape`() {
        val a = CurvePoint(Vec2(0f, 0f), left = Vec2(-5f, 0f), right = Vec2(5f, 10f))
        val b = CurvePoint(Vec2(20f, 0f), left = Vec2(15f, -10f), right = Vec2(25f, 0f))
        val split = CurveEvaluator.splitBezier(a, b, 0.5f)
        val whole = CurveEvaluator.bezier(a.position, a.right, b.left, b.position, 0.5f)
        assertEquals(whole.x, split.position.x, 0.001f)
        assertEquals(whole.y, split.position.y, 0.001f)

        // The left half re-evaluated must match the original at t = 0.25.
        val leftHalf = CurveEvaluator.bezier(
            a.position, split.previousRight, split.left, split.position, 0.5f,
        )
        val original = CurveEvaluator.bezier(a.position, a.right, b.left, b.position, 0.25f)
        assertEquals(original.x, leftHalf.x, 0.001f)
        assertEquals(original.y, leftHalf.y, 0.001f)
    }

    @Test
    fun `poly curve is its control polygon`() {
        val curve = CurveData(
            kind = CurveKind.POLY,
            points = listOf(point(0f, 0f), point(10f, 0f), point(10f, 10f)),
        )
        val sampled = CurveEvaluator.sample(curve)
        assertEquals(3, sampled.size)
        assertEquals(Vec2(10f, 10f), sampled.last())
    }

    @Test
    fun `cyclic poly closes the loop`() {
        val curve = CurveData(
            kind = CurveKind.POLY,
            points = listOf(point(0f, 0f), point(10f, 0f), point(10f, 10f)),
            cyclic = true,
        )
        val sampled = CurveEvaluator.sample(curve)
        assertEquals(4, sampled.size)
        assertEquals(sampled.first(), sampled.last())
    }

    @Test
    fun `open nurbs starts and ends on its control points`() {
        val curve = CurveData(
            kind = CurveKind.NURBS,
            order = 4,
            points = listOf(point(0f, 0f), point(10f, 20f), point(20f, -5f), point(30f, 0f)),
        )
        val sampled = CurveEvaluator.sample(curve)
        assertEquals(0f, sampled.first().x, 0.01f)
        assertEquals(0f, sampled.first().y, 0.01f)
        assertEquals(30f, sampled.last().x, 0.01f)
        assertEquals(0f, sampled.last().y, 0.01f)
    }

    @Test
    fun `cyclic nurbs closes on itself`() {
        val curve = CurveData(
            kind = CurveKind.NURBS,
            order = 3,
            cyclic = true,
            points = listOf(point(0f, 0f), point(20f, 0f), point(20f, 20f), point(0f, 20f)),
        )
        val sampled = CurveEvaluator.sample(curve)
        val gap = (sampled.first() - sampled.last()).length()
        assertTrue(gap < 0.01f, "loop gap was $gap")
    }

    @Test
    fun `resolution changes the sample count`() {
        val base = CurveData(points = listOf(point(0f, 0f), point(10f, 0f)))
        assertEquals(12, base.resolution)
        val coarse = CurveEvaluator.sample(base.copy(resolution = 4))
        val fine = CurveEvaluator.sample(base.copy(resolution = 16))
        assertEquals(5, coarse.size)
        assertEquals(17, fine.size)
    }

    @Test
    fun `auto handles use a third of each neighbouring segment`() {
        val curve = CurveData(
            points = listOf(point(0f, 0f), point(30f, 0f), point(30f, 90f)),
        )
        val resolved = CurveEvaluator.resolved(curve).points[1]
        // Direction is prev -> next; lengths are a third of each side.
        val toPrev = (resolved.left - resolved.position).length()
        val toNext = (resolved.right - resolved.position).length()
        assertEquals(10f, toPrev, 0.01f)
        assertEquals(30f, toNext, 0.01f)
        val unit = (resolved.right - resolved.left).normalized()
        assertEquals(-unit.x, (resolved.left - resolved.position).normalized().x, 0.001f)
        assertEquals(-unit.y, (resolved.left - resolved.position).normalized().y, 0.001f)
    }

    @Test
    fun `bezier circle is four points on a circle`() {
        val curve = CurvePrimitives.bezierCircle(Vec2(50f, -20f), 100f)
        assertEquals(4, curve.points.size)
        assertTrue(curve.cyclic)
        assertEquals(CurveKind.BEZIER, curve.kind)
        curve.points.forEach { p ->
            assertTrue(p.handleType == HandleType.ALIGNED, "handle type ${p.handleType}")
            val r = (p.position - Vec2(50f, -20f)).length()
            assertEquals(100f, r, 0.01f)
            // Handles point along the tangent and are the arc constant long.
            assertEquals(100f * CurvePrimitives.ARC_HANDLE, (p.right - p.position).length(), 0.01f)
            assertEquals(100f * CurvePrimitives.ARC_HANDLE, (p.left - p.position).length(), 0.01f)
            // Left and right are opposite.
            val sum = (p.left - p.position) + (p.right - p.position)
            assertEquals(0f, sum.length(), 0.01f)
        }
    }

    @Test
    fun `every sample of the bezier circle is on the circle`() {
        val center = Vec2(10f, 30f)
        val radius = 80f
        val curve = CurvePrimitives.bezierCircle(center, radius).copy(resolution = 64)
        val samples = CurveEvaluator.sample(curve)
        var worst = 0f
        samples.forEach { sample ->
            val error = abs((sample - center).length() - radius)
            if (error > worst) worst = error
        }
        // The four arc approximation is accurate to about 0.03 % of the radius.
        assertTrue(worst < radius * 0.001f, "worst radial error was $worst")
    }

    @Test
    fun `bezier ellipse follows both radii`() {
        val center = Vec2(10f, -5f)
        val rx = 80f
        val ry = 40f
        val curve = CurvePrimitives.bezierEllipse(center, rx, ry).copy(resolution = 64)
        assertEquals(4, curve.points.size)
        assertTrue(curve.cyclic)
        CurveEvaluator.sample(curve).forEach { sample ->
            val x = (sample.x - center.x) / rx
            val y = (sample.y - center.y) / ry
            assertEquals(1f, x * x + y * y, 0.002f)
        }
    }

    @Test
    fun `bezier arc is the exact quadratic it was built from`() {
        val a = Vec2(0f, 0f)
        val b = Vec2(100f, 0f)
        val control = Vec2(50f, 80f)
        val curve = CurvePrimitives.bezierArc(a, b, control).copy(resolution = 32)
        val samples = CurveEvaluator.sample(curve)
        assertEquals(33, samples.size)
        samples.forEachIndexed { i, sample ->
            val t = i.toFloat() / 32f
            val u = 1f - t
            val x = u * u * a.x + 2f * u * t * control.x + t * t * b.x
            val y = u * u * a.y + 2f * u * t * control.y + t * t * b.y
            assertEquals(x, sample.x, 0.01f)
            assertEquals(y, sample.y, 0.01f)
        }
    }

    @Test
    fun `bezier path is five open auto points`() {
        val curve = CurvePrimitives.bezierPath(Vec2.ZERO, 100f)
        assertEquals(5, curve.points.size)
        assertTrue(!curve.cyclic)
        assertTrue(curve.points.all { it.handleType == HandleType.AUTO })
        assertTrue(curve.points.first().position.x < curve.points.last().position.x)
    }

    @Test
    fun `nurbs circle is eight cyclic controls that stay inside the circle`() {
        val curve = CurvePrimitives.nurbsCircle(Vec2.ZERO, 100f)
        assertEquals(8, curve.points.size)
        assertTrue(curve.cyclic)
        assertEquals(CurveKind.NURBS, curve.kind)
        assertEquals(4, curve.order)
        val samples = CurveEvaluator.sample(curve)
        val furthest = samples.maxOf { it.length() }
        assertTrue(furthest <= 100.01f, "nurbs left its control polygon at $furthest")
        assertTrue(furthest > 85f, "nurbs collapsed to $furthest")
    }

    @Test
    fun `radius is carried through sampling`() {
        val poly = CurveData(
            kind = CurveKind.POLY,
            points = listOf(
                CurvePoint(Vec2(0f, 0f), radius = 0.5f),
                CurvePoint(Vec2(10f, 0f), radius = 2f),
            ),
        )
        val samples = CurveEvaluator.samples(poly)
        assertEquals(0.5f, samples.first().radius, 0.001f)
        assertEquals(2f, samples.last().radius, 0.001f)

        val bezier = CurveData(
            points = listOf(
                CurvePoint(Vec2(0f, 0f), radius = 1f),
                CurvePoint(Vec2(10f, 0f), radius = 3f),
            ),
        )
        val blended = CurveEvaluator.samples(bezier)
        val middle = blended[blended.size / 2].radius
        assertEquals(2f, middle, 0.05f)
    }

    @Test
    fun `curve stroke maps radius onto width`() {
        val samples = listOf(
            CurveSample(Vec2(0f, 0f), 1f),
            CurveSample(Vec2(10f, 0f), 2f),
        )
        val result = CurveStroke.of(samples, StrokeSettings(width = 10f))
        // Pressure = radius / 8, width = 8 x brush width. Half width at the
        // vertex is then baseWidth / 2 x radius.
        assertEquals(80f, result.settings.width, 0.001f)
        assertEquals(0.125f, result.points[0].pressure, 0.001f)
        assertEquals(0.25f, result.points[1].pressure, 0.001f)
        assertEquals(0f, result.settings.minPressureScale, 0.001f)
    }

    @Test
    fun `point radius does not rescale the other points`() {
        val alone = CurveStroke.of(
            listOf(CurveSample(Vec2.ZERO, 1f)),
            StrokeSettings(width = 10f),
        )
        val withThickNeighbour = CurveStroke.of(
            listOf(CurveSample(Vec2.ZERO, 1f), CurveSample(Vec2(10f, 0f), 4f)),
            StrokeSettings(width = 10f),
        )
        assertEquals(alone.settings, withThickNeighbour.settings)
        assertEquals(alone.points[0].pressure, withThickNeighbour.points[0].pressure, 0.0001f)
    }

    @Test
    fun `auto clamped flattens an extremum instead of overshooting`() {
        fun build(type: HandleType) = CurveData(
            points = listOf(
                CurvePoint(Vec2(0f, 0f), handleType = type),
                CurvePoint(Vec2(10f, 10f), handleType = type),
                CurvePoint(Vec2(20f, 5f), handleType = type),
            ),
        )
        val clampedPoint = CurveEvaluator.resolved(build(HandleType.AUTO_CLAMPED)).points[1]
        assertEquals(10f, clampedPoint.left.y, 0.001f)
        assertEquals(10f, clampedPoint.right.y, 0.001f)

        val clampedMax = CurveEvaluator.sample(build(HandleType.AUTO_CLAMPED)).maxOf { it.y }
        val autoMax = CurveEvaluator.sample(build(HandleType.AUTO)).maxOf { it.y }
        assertTrue(clampedMax <= 10.0001f, "clamped overshot to $clampedMax")
        assertTrue(autoMax > clampedMax + 0.05f, "auto $autoMax was expected to overshoot $clampedMax")
    }

    @Test
    fun `new points default to auto clamped`() {
        assertEquals(HandleType.AUTO_CLAMPED, point(0f, 0f).handleType)
        // The handle menu order matches Blender's: Free, Vector, Aligned,
        // Auto, Auto Clamped.
        assertEquals(
            listOf("Free", "Vector", "Aligned", "Auto", "Auto Clamped"),
            HandleType.values().map { it.label },
        )
    }

    @Test
    fun `committed circle keeps its four anchors separate from the sample cache`() {
        val curve = CurvePrimitives.bezierCircle(Vec2.ZERO, 50f)
        val built = CurveStroke.of(CurveEvaluator.samples(curve), StrokeSettings(width = 8f))
        val stroke = Stroke(
            id = 9L,
            points = built.points,
            settings = built.settings,
            closed = true,
            curve = curve,
        )
        assertEquals(4, stroke.curve?.points?.size)
        assertTrue(stroke.points.size > 4)
        assertTrue(stroke.isCurve)
    }

    @Test
    fun `translated curve keeps its sampled cache in sync`() {
        val curve = CurvePrimitives.bezierCircle(Vec2.ZERO, 50f)
        val built = CurveStroke.of(CurveEvaluator.samples(curve), StrokeSettings(width = 10f))
        val stroke = Stroke(id = 7L, points = built.points, settings = built.settings, curve = curve)
        val moved = stroke.translated(7f, -3f)
        val expected = CurveStroke.of(
            CurveEvaluator.samples(curve.translated(7f, -3f)),
            StrokeSettings(width = 10f),
        )
        assertEquals(expected.points.size, moved.points.size)
        for (i in expected.points.indices) {
            assertEquals(expected.points[i].position.x, moved.points[i].position.x, 0.001f)
            assertEquals(expected.points[i].position.y, moved.points[i].position.y, 0.001f)
            assertEquals(expected.points[i].pressure, moved.points[i].pressure, 0.001f)
        }
        assertEquals(curve.translated(7f, -3f), moved.curve)
    }

    @Test
    fun `topology edits drop the curve instead of leaving it stale`() {
        val curve = CurvePrimitives.bezierCircle(Vec2.ZERO, 40f)
        val built = CurveStroke.of(CurveEvaluator.samples(curve), StrokeSettings(width = 8f))
        val stroke = Stroke(id = 3L, points = built.points, settings = built.settings, curve = curve)
        assertTrue(stroke.isCurve)
        val trimmed = stroke.withPoints(stroke.points.take(10))
        assertEquals(null, trimmed.curve)
        assertTrue(!trimmed.isCurve)
    }
}
