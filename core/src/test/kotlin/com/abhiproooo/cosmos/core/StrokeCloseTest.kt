package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StrokeCloseTest {

    private fun point(x: Float, y: Float) = StrokePoint(Vec3(x, y, 0f), 1f)

    private fun plain(vararg pts: StrokePoint, closed: Boolean = false) = Stroke(
        id = 1L,
        points = pts.toList(),
        closed = closed,
    )

    private fun curveStroke(open: Boolean = true): Stroke {
        val curve = CurveData(
            kind = CurveKind.BEZIER,
            points = listOf(
                CurvePoint(Vec2(0f, 0f), handleType = HandleType.AUTO_CLAMPED),
                CurvePoint(Vec2(20f, 0f), handleType = HandleType.AUTO_CLAMPED),
                CurvePoint(Vec2(20f, 20f), handleType = HandleType.AUTO_CLAMPED),
            ),
            cyclic = !open,
        )
        val built = CurveStroke.of(CurveEvaluator.samples(curve), StrokeSettings(width = 8f))
        return Stroke(
            id = 2L,
            points = built.points,
            settings = built.settings,
            closed = curve.isClosed,
            curve = curve,
        )
    }

    @Test
    fun closesPlainStrokeWithoutMovingFarEnds() {
        val stroke = plain(point(0f, 0f), point(10f, 0f), point(10f, 10f))
        val closed = StrokeClose.close(stroke, 5f)!!
        assertTrue(closed.closed)
        assertEquals(3, closed.points.size)
        assertEquals(10f, closed.points.last().position.x)
    }

    @Test
    fun closingPlainStrokeMergesNearEnds() {
        val stroke = plain(point(0f, 0f), point(10f, 0f), point(1f, 1f))
        val closed = StrokeClose.close(stroke, 4f)!!
        assertTrue(closed.closed)
        assertEquals(2, closed.points.size)
        assertEquals(0.5f, closed.points.first().position.x)
        assertEquals(0.5f, closed.points.first().position.y)
    }

    @Test
    fun rejectsTooShortAndAlreadyClosedPlainStrokes() {
        assertNull(StrokeClose.close(plain(point(0f, 0f), point(10f, 0f)), 5f))
        assertNull(
            StrokeClose.close(
                plain(point(0f, 0f), point(10f, 0f), point(0f, 10f), closed = true),
                5f,
            ),
        )
    }

    @Test
    fun closesCurveByMakingItCyclic() {
        val stroke = curveStroke(open = true)
        val width = stroke.settings.width
        val closed = StrokeClose.close(stroke, 2f)!!
        assertTrue(closed.closed)
        assertTrue(closed.curve!!.cyclic)
        assertEquals(3, closed.curve!!.points.size)
        assertEquals(width, closed.settings.width)
    }

    @Test
    fun closingCurveMergesNearEnds() {
        val curve = CurveData(
            kind = CurveKind.BEZIER,
            points = listOf(
                CurvePoint(Vec2(0f, 0f), handleType = HandleType.AUTO_CLAMPED),
                CurvePoint(Vec2(20f, 0f), handleType = HandleType.AUTO_CLAMPED),
                CurvePoint(Vec2(1f, 1f), handleType = HandleType.AUTO_CLAMPED),
            ),
        )
        val built = CurveStroke.of(CurveEvaluator.samples(curve), StrokeSettings(width = 8f))
        val stroke = Stroke(
            id = 2L,
            points = built.points,
            settings = built.settings,
            closed = false,
            curve = curve,
        )
        val closed = StrokeClose.close(stroke, 4f)
        assertNotNull(closed)
        assertEquals(2, closed.curve!!.points.size)
        assertTrue(closed.curve!!.cyclic)
        assertEquals(built.settings.width, closed.settings.width)
    }

    @Test
    fun rejectsAlreadyClosedCurve() {
        val stroke = curveStroke(open = false)
        assertNull(StrokeClose.close(stroke, 5f))
    }
}

class StrokeCloseCurveDataTest {

    @Test
    fun cyclicCurveCannotCloseAgain() {
        val curve = CurveData(
            points = listOf(
                CurvePoint(Vec2(0f, 0f)),
                CurvePoint(Vec2(10f, 0f)),
                CurvePoint(Vec2(10f, 10f)),
            ),
            cyclic = true,
        )
        assertNull(StrokeClose.closeCurveData(curve, 5f))
    }

    @Test
    fun nurbsCloseAddsCyclicWithoutFoldingControls() {
        val curve = CurveData(
            kind = CurveKind.NURBS,
            points = listOf(
                CurvePoint(Vec2(0f, 0f)),
                CurvePoint(Vec2(10f, 0f)),
                CurvePoint(Vec2(10f, 10f)),
                CurvePoint(Vec2(0.2f, 0.2f)),
            ),
        )
        val closed = StrokeClose.closeCurveData(curve, 5f)!!
        assertTrue(closed.cyclic)
        assertEquals(4, closed.points.size)
    }
}
