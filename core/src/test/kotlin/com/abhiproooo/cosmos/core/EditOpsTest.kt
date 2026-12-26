package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EditOpsTest {

    private fun pt(x: Float, y: Float) = StrokePoint(Vec3(x, y, 0f))

    private fun stroke(vararg pts: StrokePoint) = Stroke(
        id = 1L,
        points = pts.toList(),
        materialSlot = 0,
    )

    @Test
    fun `duplicateStroke copies geometry with a new id and clears weld ids`() {
        val original = stroke(pt(0f, 0f), pt(10f, 0f), pt(10f, 10f))
        val copy = duplicateStroke(original, 99L)
        assertEquals(99L, copy.id)
        assertEquals(original.points.map { it.position }, copy.points.map { it.position })
        assertEquals(original.holes, copy.holes)
        assertEquals(original.materialSlot, copy.materialSlot)
        assertEquals(original.closed, copy.closed)
        assertTrue(copy.points.all { it.weldId == null })
    }

    @Test
    fun `flipStroke negates x or y`() {
        val s = stroke(pt(1f, 2f), pt(3f, 4f))
        val flippedX = flipStroke(s, horizontal = true)
        assertEquals(listOf(-1f, -3f), flippedX.points.map { it.x })
        assertEquals(listOf(2f, 4f), flippedX.points.map { it.y })
        val flippedY = flipStroke(s, horizontal = false)
        assertEquals(listOf(1f, 3f), flippedY.points.map { it.x })
        assertEquals(listOf(-2f, -4f), flippedY.points.map { it.y })
    }

    @Test
    fun `mirrorStrokeX reflects across the vertical line`() {
        val s = stroke(pt(2f, 1f), pt(6f, 3f))
        val mirrored = mirrorStrokeX(s, axisX = 4f)
        assertEquals(listOf(6f, 2f), mirrored.points.map { it.x })
        assertEquals(listOf(1f, 3f), mirrored.points.map { it.y })
    }

    @Test
    fun `proportionalWeight is a smoothstep falloff`() {
        assertEquals(0f, proportionalWeight(50f, 10f))
        assertEquals(1f, proportionalWeight(0f, 10f))
        // t = 1 - 5/10 = 0.5 -> 0.5*0.5*(3-1) = 0.5
        assertEquals(0.5f, proportionalWeight(5f, 10f))
        // at the radius the weight is already 0
        assertEquals(0f, proportionalWeight(10f, 10f))
    }

    @Test
    fun `translateWeighted moves picked points by their weights`() {
        val s = stroke(pt(0f, 0f), pt(5f, 0f), pt(10f, 0f), pt(15f, 0f))
        val strokes = listOf(s)
        val weights = mapOf(0 to 1f, 2 to 0.5f)
        val moved = PointWeld.translateWeighted(strokes, 1L, setOf(0, 2), weights, 10f, 0f)
        assertEquals(1L, moved.single().id)
        val xs = moved.single().points.map { it.x }
        assertEquals(listOf(10f, 5f, 15f, 15f), xs)
    }

    @Test
    fun `translateWeighted moves welded peers with their pick`() {
        val p0 = pt(0f, 0f)
        val p1 = pt(10f, 0f).copy(weldId = 7L)
        val a = Stroke(id = 1L, points = listOf(p0, p1), materialSlot = 0)
        val q0 = pt(10f, 0f).copy(weldId = 7L)
        val q1 = pt(20f, 0f)
        val b = Stroke(id = 2L, points = listOf(q0, q1), materialSlot = 0)
        val moved = PointWeld.translateWeighted(listOf(a, b), 1L, setOf(1), mapOf(1 to 1f), 4f, 0f)
        assertEquals(listOf(0f, 14f), moved[0].points.map { it.x })
        // b's point welded to a's point 1 moved by the same delta.
        assertEquals(listOf(14f, 20f), moved[1].points.map { it.x })
    }
}
