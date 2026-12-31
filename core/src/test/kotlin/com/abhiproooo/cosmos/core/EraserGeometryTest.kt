package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class EraserGeometryTest {

    private fun pt(x: Float, y: Float, pressure: Float = 1f) =
        StrokePoint(Vec3(x, y, 0f), pressure)

    private fun stroke(
        id: Long,
        points: List<StrokePoint>,
        closed: Boolean = false,
        fillOnly: Boolean = false,
        holes: List<List<StrokePoint>> = emptyList(),
    ): Stroke = Stroke(
        id = id,
        points = points,
        closed = closed,
        fillOnly = fillOnly,
        holes = holes,
    )

    @Test
    fun `erasing the middle of a segment splits it and interpolates pressure`() {
        val line = stroke(1L, listOf(pt(0f, 0f, 0f), pt(10f, 0f, 1f)))
        var nextId = 100L
        val result = EraserGeometry.eraseStroke(
            line,
            from = Vec2(5f, 0f),
            to = Vec2(5f, 0f),
            radius = 2f,
            newId = { nextId++ },
        )
        assertTrue(result.changed)
        assertEquals(2, result.strokes.size)
        val left = result.strokes[0]
        val right = result.strokes[1]
        assertEquals(2, left.points.size)
        assertEquals(0f, left.points.first().position.x, 1e-4f)
        assertEquals(3f, left.points.last().position.x, 1e-4f)
        assertEquals(0.3f, left.points.last().pressure, 1e-4f)
        assertEquals(7f, right.points.first().position.x, 1e-4f)
        assertEquals(0.7f, right.points.first().pressure, 1e-4f)
        assertEquals(10f, right.points.last().position.x, 1e-4f)
        assertEquals(1f, right.points.last().pressure, 1e-4f)
        assertFalse(left.closed)
        assertFalse(right.closed)
    }

    @Test
    fun `closed stroke tests the closing segment too`() {
        val square = stroke(
            1L,
            listOf(pt(0f, 0f), pt(10f, 0f), pt(10f, 10f), pt(0f, 10f)),
            closed = true,
        )
        val result = EraserGeometry.eraseStroke(
            square,
            from = Vec2(0f, 5f),
            to = Vec2(0f, 5f),
            radius = 1f,
            newId = { 100L },
        )
        assertTrue(result.changed)
        assertEquals(1, result.strokes.size)
        val opened = result.strokes.first()
        assertFalse(opened.closed)
        // The closing edge (0,10)->(0,0) is cut at y=6 and y=4.
        assertTrue(opened.points.any { abs(it.position.x) < 1e-4f && abs(it.position.y - 6f) < 1e-4f })
        assertTrue(opened.points.any { abs(it.position.x) < 1e-4f && abs(it.position.y - 4f) < 1e-4f })
        assertFalse(opened.points.any {
            abs(it.position.x) < 1e-4f && it.position.y > 4.1f && it.position.y < 5.9f
        })
    }

    @Test
    fun `fast swipe erases the swept span between events`() {
        val line = stroke(1L, listOf(pt(0f, 0f), pt(10f, 0f)))
        val result = EraserGeometry.eraseStroke(
            line,
            from = Vec2(-5f, 0f),
            to = Vec2(15f, 0f),
            radius = 1f,
            newId = { 100L },
        )
        assertTrue(result.changed)
        assertTrue(result.strokes.isEmpty())
    }

    @Test
    fun `single point dots are kept when untouched and removed when hit`() {
        val dot = stroke(7L, listOf(pt(5f, 5f)), fillOnly = true)
        val untouched = EraserGeometry.eraseStroke(
            dot,
            from = Vec2(20f, 20f),
            to = Vec2(20f, 20f),
            radius = 1f,
            newId = { 100L },
        )
        assertFalse(untouched.changed)
        assertSame(dot, untouched.strokes.single())

        val erased = EraserGeometry.eraseStroke(
            dot,
            from = Vec2(6f, 5f),
            to = Vec2(6f, 5f),
            radius = 2f,
            newId = { 100L },
        )
        assertTrue(erased.changed)
        assertTrue(erased.strokes.isEmpty())
    }

    @Test
    fun `fill-only shapes are preserved when untouched and removed atomically when hit`() {
        val hole = listOf(pt(4f, 4f), pt(6f, 4f), pt(6f, 6f), pt(4f, 6f))
        val fill = stroke(
            9L,
            listOf(pt(0f, 0f), pt(10f, 0f), pt(10f, 10f), pt(0f, 10f)),
            closed = true,
            fillOnly = true,
            holes = listOf(hole),
        )
        val untouched = EraserGeometry.eraseStroke(
            fill,
            from = Vec2(30f, 30f),
            to = Vec2(40f, 30f),
            radius = 2f,
            newId = { 100L },
        )
        assertFalse(untouched.changed)
        assertSame(fill, untouched.strokes.single())
        assertTrue(untouched.strokes.single().fillOnly)
        assertEquals(1, untouched.strokes.single().holes.size)

        // Erasing in the middle of a hole does not touch the filled region.
        val untouchedHole = EraserGeometry.eraseStroke(
            fill,
            from = Vec2(5f, 5f),
            to = Vec2(5f, 5f),
            radius = 0.5f,
            newId = { 100L },
        )
        assertFalse(untouchedHole.changed)
        assertSame(fill, untouchedHole.strokes.single())

        val erasedEdge = EraserGeometry.eraseStroke(
            fill,
            from = Vec2(0f, 0f),
            to = Vec2(0f, 0f),
            radius = 1f,
            newId = { 100L },
        )
        assertTrue(erasedEdge.changed)
        assertTrue(erasedEdge.strokes.isEmpty())

        val erasedInterior = EraserGeometry.eraseStroke(
            fill,
            from = Vec2(5f, 2f),
            to = Vec2(5f, 2f),
            radius = 0.5f,
            newId = { 100L },
        )
        assertTrue(erasedInterior.changed)
        assertTrue(erasedInterior.strokes.isEmpty())
    }
}

private fun abs(v: Float): Float = if (v < 0f) -v else v
