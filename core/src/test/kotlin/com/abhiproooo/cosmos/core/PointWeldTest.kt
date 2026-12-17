package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PointWeldTest {

    private fun point(x: Float, y: Float, weldId: Long? = null) =
        StrokePoint(Vec3(x, y, 0f), 1f, weldId)

    private fun stroke(id: Long, vararg pts: StrokePoint, curve: CurveData? = null) =
        Stroke(id = id, points = pts.toList(), curve = curve)

    @Test
    fun findsNearestPlainPointWithinTolerance() {
        val drag = stroke(1, point(0f, 0f), point(10f, 0f))
        val near = stroke(2, point(4f, 0f), point(50f, 0f))
        val far = stroke(3, point(30f, 0f), point(60f, 0f))
        val curve = stroke(
            4,
            point(1f, 0f),
            point(2f, 0f),
            curve = CurveData(
                kind = CurveKind.BEZIER,
                points = listOf(
                    CurvePoint(Vec2(0f, 0f), handleType = HandleType.AUTO_CLAMPED),
                    CurvePoint(Vec2(3f, 0f), handleType = HandleType.AUTO_CLAMPED),
                ),
            ),
        )
        val target = PointWeld.findTarget(listOf(drag, near, far, curve), 1, 0, 8f)
        assertNotNull(target)
        assertEquals(2L, target.strokeId)
        assertEquals(0, target.pointIndex)
        assertEquals(4f, target.distance)
        // Self and out-of-range points are ignored.
        assertNull(PointWeld.findTarget(listOf(drag, near), 1, 0, 3f))
    }

    @Test
    fun lockedStrokeIsIgnoredAsTarget() {
        val drag = stroke(1, point(0f, 0f), point(10f, 0f))
        val target = stroke(2, point(2f, 0f), point(20f, 0f))
        val locked = setOf(2L)
        assertNull(
            PointWeld.findTarget(listOf(drag, target), 1, 0, 8f) { it.id in locked },
        )
    }

    @Test
    fun weldingAcrossStrokesSharesWeldIdAndKeepsStrokesSeparate() {
        val a = stroke(1, point(0f, 0f), point(10f, 0f))
        val b = stroke(2, point(14f, 3f), point(30f, 0f))
        val target = PointWeld.findTarget(listOf(a, b), 1, 1, 8f)!!
        val result = PointWeld.weld(
            listOf(a, b), 1, 1, target.strokeId, target.pointIndex, 99L,
        )!!
        assertFalse(result.merged)
        assertEquals(2, result.strokes.size)
        val p1 = result.strokes[0].points[1]
        val p2 = result.strokes[1].points[0]
        assertEquals(14f, p1.position.x)
        assertEquals(3f, p1.position.y)
        assertEquals(p2.position, p1.position)
        assertNotNull(p1.weldId)
        assertEquals(p1.weldId, p2.weldId)
    }

    @Test
    fun draggingAWeldedPointMovesItsPeer() {
        val a = stroke(1, point(0f, 0f), point(10f, 0f, weldId = 7L))
        val b = stroke(2, point(10f, 0f, weldId = 7L), point(20f, 5f))
        val moved = PointWeld.translate(listOf(a, b), 1, setOf(1), 3f, -2f)
        assertEquals(13f, moved[0].points[1].position.x)
        assertEquals(-2f, moved[0].points[1].position.y)
        assertEquals(13f, moved[1].points[0].position.x)
        assertEquals(-2f, moved[1].points[0].position.y)
        // Unwelded points stay put.
        assertEquals(0f, moved[0].points[0].position.x)
        assertEquals(20f, moved[1].points[1].position.x)
    }

    @Test
    fun weldingWithinOneStrokeMergesTheDraggedPoint() {
        val box = stroke(
            1,
            point(0f, 0f),
            point(10f, 0f),
            point(10f, 10f),
            point(0f, 10f),
        )
        // Drag point 1 onto point 2.
        val result = PointWeld.weld(listOf(box), 1, 1, 1, 2, 5L)!!
        assertTrue(result.merged)
        assertEquals(1, result.strokes.size)
        assertEquals(3, result.strokes[0].points.size)
        assertEquals(1, result.targetPointIndex)
        assertEquals(10f, result.strokes[0].points[1].position.x)
        assertEquals(10f, result.strokes[0].points[1].position.y)
    }

    @Test
    fun mergingTheLastTwoPointsRemovesTheStroke() {
        val line = stroke(1, point(0f, 0f), point(10f, 0f))
        val result = PointWeld.weld(listOf(line), 1, 1, 1, 0, 5L)!!
        assertTrue(result.merged)
        assertTrue(result.removedStroke)
        assertTrue(result.strokes.isEmpty())
    }

    @Test
    fun weldingUnionsExistingGroups() {
        // Two existing two-point weld groups meet through one dragged point.
        val a = stroke(1, point(0f, 0f, weldId = 3L), point(20f, 0f))
        val drag = stroke(2, point(5f, 5f, weldId = 3L), point(30f, 0f))
        val c = stroke(3, point(5f, 4f, weldId = 9L), point(20f, 5f, weldId = 9L))
        val result = PointWeld.weld(listOf(a, drag, c), 2, 0, 3, 0, 50L)!!
        val ids = result.strokes.flatMap { it.points }.mapNotNull { it.weldId }.distinct()
        assertEquals(listOf(3L), ids)
        // Every member of both old groups moved to the target position.
        assertEquals(5f, result.strokes[0].points[0].position.x)
        assertEquals(4f, result.strokes[0].points[0].position.y)
        assertEquals(5f, result.strokes[1].points[0].position.x)
        assertEquals(4f, result.strokes[1].points[0].position.y)
        assertEquals(5f, result.strokes[2].points[1].position.x)
        assertEquals(4f, result.strokes[2].points[1].position.y)
    }

    @Test
    fun weldingIsRefusedForCurveStrokes() {
        val curve = stroke(
            1,
            point(0f, 0f),
            point(5f, 0f),
            curve = CurveData(
                kind = CurveKind.BEZIER,
                points = listOf(
                    CurvePoint(Vec2(0f, 0f), handleType = HandleType.AUTO_CLAMPED),
                    CurvePoint(Vec2(10f, 0f), handleType = HandleType.AUTO_CLAMPED),
                ),
            ),
        )
        val plain = stroke(2, point(2f, 0f), point(30f, 0f))
        assertNull(PointWeld.findTarget(listOf(curve, plain), 1, 0, 8f))
        assertNull(PointWeld.weld(listOf(curve, plain), 1, 0, 2, 0, 5L))
    }
}

class PointWeldMergeSelectedTest {

    private fun point(x: Float, y: Float, weldId: Long? = null) =
        StrokePoint(Vec3(x, y, 0f), 1f, weldId)

    private fun stroke(id: Long, vararg pts: StrokePoint) =
        Stroke(id = id, points = pts.toList())

    @Test
    fun mergesPickedPointsIntoTheTarget() {
        val box = stroke(
            1,
            point(0f, 0f),
            point(10f, 0f),
            point(10f, 10f),
            point(0f, 10f),
        )
        val result = PointWeld.mergeSelected(listOf(box), 1, setOf(0, 2), 0, 50L)!!
        assertTrue(result.merged)
        assertEquals(3, result.strokes[0].points.size)
        assertEquals(0, result.targetPointIndex)
        assertEquals(0f, result.strokes[0].points[0].position.x)
        assertEquals(0f, result.strokes[0].points[0].position.y)
    }

    @Test
    fun targetIndexFollowsEarlierRemovals() {
        val line = stroke(
            1,
            point(0f, 0f),
            point(10f, 0f),
            point(20f, 0f),
            point(30f, 0f),
        )
        val result = PointWeld.mergeSelected(listOf(line), 1, setOf(0, 1, 2), 2, 50L)!!
        assertEquals(2, result.strokes[0].points.size)
        assertEquals(0, result.targetPointIndex)
        assertEquals(20f, result.strokes[0].points[0].position.x)
    }

    @Test
    fun mergeMovesExistingWeldPeersOntoTheTarget() {
        val a = stroke(1, point(0f, 0f, 7L), point(10f, 0f, 7L), point(20f, 0f))
        val b = stroke(2, point(5f, 5f, 7L), point(40f, 0f))
        val result = PointWeld.mergeSelected(listOf(a, b), 1, setOf(0, 1), 0, 50L)!!
        assertEquals(7L, result.weldId)
        assertEquals(0f, result.strokes[0].points[0].position.x)
        assertEquals(5f, result.strokes[1].points[0].position.x)
        assertEquals(5f, result.strokes[1].points[0].position.y)
        assertEquals(7L, result.strokes[1].points[0].weldId)
    }

    @Test
    fun mergeRejectsCurvesAndInvalidTargets() {
        val plain = stroke(1, point(0f, 0f), point(10f, 0f), point(20f, 0f))
        assertNull(PointWeld.mergeSelected(listOf(plain), 1, setOf(0), 0, 50L))
        assertNull(PointWeld.mergeSelected(listOf(plain), 1, setOf(0, 1), 2, 50L))
        assertNull(PointWeld.mergeSelected(listOf(plain), 9, setOf(0, 1), 0, 50L))
    }
}
