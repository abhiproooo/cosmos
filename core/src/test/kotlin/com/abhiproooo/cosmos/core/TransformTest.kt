package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals

class TransformTest {

    @Test
    fun `rotate ninety degrees around origin`() {
        val p = transformPoint(Vec2(10f, 0f), Vec2(0f, 0f), 1f, 1f, 90f)
        assertEquals(0f, p.x, 0.001f)
        assertEquals(10f, p.y, 0.001f)
    }

    @Test
    fun `scale around a corner anchor`() {
        val p = transformPoint(Vec2(20f, 10f), Vec2(10f, 10f), 2f, 3f, 0f)
        assertEquals(30f, p.x, 0.001f)
        assertEquals(10f, p.y, 0.001f)
    }

    @Test
    fun `stroke transform moves points holes and curve`() {
        val curve = CurveData(
            points = listOf(
                CurvePoint(Vec2(0f, 0f)),
                CurvePoint(Vec2(10f, 0f)),
            ),
        )
        val stroke = Stroke(
            id = 1L,
            points = listOf(
                StrokePoint(Vec3(0f, 0f, 1f), 1f),
                StrokePoint(Vec3(10f, 0f, 1f), 1f),
            ),
            holes = listOf(listOf(StrokePoint(Vec3(5f, 0f, 1f), 1f))),
            curve = curve,
        )
        val moved = stroke.transformed(Vec2(0f, 0f), 1f, 1f, 90f)

        assertEquals(0f, moved.points[1].position.x, 0.001f)
        assertEquals(10f, moved.points[1].position.y, 0.001f)
        assertEquals(1f, moved.points[1].position.z)
        assertEquals(0f, moved.holes[0][0].position.x, 0.001f)
        assertEquals(5f, moved.holes[0][0].position.y, 0.001f)
        assertEquals(10f, moved.curve!!.points[1].position.y, 0.001f)
        assertEquals(10f, moved.curve!!.points[1].right.y, 0.001f)
    }
}
