package com.abhiproooo.cosmos.core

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
        val coarse = CurveEvaluator.sample(base.copy(resolution = 4))
        val fine = CurveEvaluator.sample(base.copy(resolution = 16))
        assertEquals(5, coarse.size)
        assertEquals(17, fine.size)
    }
}
