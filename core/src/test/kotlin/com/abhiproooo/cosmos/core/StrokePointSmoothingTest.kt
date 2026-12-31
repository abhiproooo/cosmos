package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class StrokePointSmoothingTest {

    @Test
    fun `smoothPoints moves interior points toward neighbour average`() {
        val points = listOf(
            StrokePoint(Vec3(0f, 0f, 0f), 1f),
            StrokePoint(Vec3(10f, 10f, 0f), 1f),
            StrokePoint(Vec3(20f, 0f, 0f), 1f),
        )
        val result = StrokePointSmoothing.smoothPoints(points, strength = 1f)
        assertEquals(3, result.size)
        // Endpoints fixed
        assertEquals(0f, result.first().position.x, 1e-4f)
        assertEquals(20f, result.last().position.x, 1e-4f)
        // Middle point moves to average of neighbours: (0+20)/2 = 10, (0+0)/2 = 0
        assertEquals(10f, result[1].position.x, 1e-4f)
        assertEquals(0f, result[1].position.y, 1e-4f)
    }

    @Test
    fun `smoothPoints with strength 0 returns unchanged`() {
        val points = listOf(
            StrokePoint(Vec3(0f, 0f, 0f), 1f),
            StrokePoint(Vec3(10f, 10f, 0f), 1f),
            StrokePoint(Vec3(20f, 0f, 0f), 1f),
        )
        assertSame(points, StrokePointSmoothing.smoothPoints(points, strength = 0f))
    }

    @Test
    fun `smoothPoints with fewer than 3 points returns unchanged`() {
        val points = listOf(
            StrokePoint(Vec3(0f, 0f, 0f), 1f),
            StrokePoint(Vec3(10f, 0f, 0f), 1f),
        )
        assertSame(points, StrokePointSmoothing.smoothPoints(points, strength = 1f))
    }

    @Test
    fun `smoothWithBrush affects points near centre more`() {
        val points = listOf(
            StrokePoint(Vec3(0f, 0f, 0f), 1f),
            StrokePoint(Vec3(5f, 10f, 0f), 1f),
            StrokePoint(Vec3(10f, 0f, 0f), 1f),
        )
        // Brush at centre point with small radius - only middle point affected
        val result = StrokePointSmoothing.smoothWithBrush(
            points,
            center = Vec2(5f, 10f),
            radius = 1f,
            strength = 0.5f,
        )
        // Endpoints fixed
        assertEquals(0f, result.first().position.x, 1e-4f)
        assertEquals(10f, result.last().position.x, 1e-4f)
        // Middle point moves partially toward average of neighbours (5f, 0f)
        assertTrue(result[1].position.y < 10f)
        assertTrue(result[1].position.y > 0f)
    }

    @Test
    fun `smoothWithBrush does not affect points outside radius`() {
        val points = listOf(
            StrokePoint(Vec3(0f, 0f, 0f), 1f),
            StrokePoint(Vec3(100f, 10f, 0f), 1f),
            StrokePoint(Vec3(200f, 0f, 0f), 1f),
        )
        val result = StrokePointSmoothing.smoothWithBrush(
            points,
            center = Vec2(5f, 10f),
            radius = 1f,
            strength = 1f,
        )
        // Middle point at x=100 is far from brush center at x=5, should be unchanged
        assertEquals(100f, result[1].position.x, 1e-4f)
        assertEquals(10f, result[1].position.y, 1e-4f)
    }
}
