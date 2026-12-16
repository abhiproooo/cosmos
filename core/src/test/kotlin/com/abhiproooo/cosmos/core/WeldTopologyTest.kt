package com.abhiproooo.cosmos.core

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WeldTopologyTest {

    private fun curveStroke(id: Long, curve: CurveData, width: Float = 8f): Stroke {
        val built = CurveStroke.of(CurveEvaluator.samples(curve), StrokeSettings(width = width))
        return Stroke(
            id = id,
            points = built.points,
            settings = built.settings,
            closed = curve.isClosed,
            curve = curve,
        )
    }

    private fun line(
        id: Long,
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float,
        kind: CurveKind = CurveKind.BEZIER,
    ): Stroke = curveStroke(
        id,
        CurveData(
            kind = kind,
            points = listOf(
                CurvePoint(Vec2(ax, ay), handleType = HandleType.AUTO_CLAMPED),
                CurvePoint(Vec2(bx, by), handleType = HandleType.AUTO_CLAMPED),
            ),
        ),
    )

    private fun CurveData.anchors(): List<CurvePoint> = points

    private fun dist(a: Vec2, b: Vec2): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return sqrt(dx * dx + dy * dy)
    }

    @Test
    fun `crossing curves split at the exact intersection and share one weld`() {
        val horizontal = line(1L, -50f, 0f, 50f, 0f)
        val vertical = line(2L, 0f, -50f, 0f, 50f)
        val result = WeldTopology.resolve(listOf(horizontal, vertical), tolerance = 5f)
        assertTrue(result.changed)
        assertEquals(2, result.splits)
        val a = result.strokes[0].curve!!.anchors()
        val b = result.strokes[1].curve!!.anchors()
        assertEquals(3, a.size)
        assertEquals(3, b.size)
        assertEquals(0f, a[1].position.x, 0.01f)
        assertEquals(0f, a[1].position.y, 0.01f)
        assertEquals(0f, b[1].position.x, 0.01f)
        assertEquals(0f, b[1].position.y, 0.01f)
        val weld = assertNotNull(a[1].weldId)
        assertEquals(weld, b[1].weldId)
        assertNull(a[0].weldId)
        assertNull(a[2].weldId)
        assertNull(b[0].weldId)
        assertNull(b[2].weldId)
    }

    @Test
    fun `curved arc crossing a straight line keeps its shape and splits exactly`() {
        val arc = curveStroke(1L, CurvePrimitives.bezierArc(Vec2(-60f, 0f), Vec2(60f, 0f), Vec2(0f, 80f)))
        val line = line(2L, 0f, -20f, 0f, 100f)
        val beforeMaxY = CurveEvaluator.sample(arc.curve!!).maxOf { it.y }
        val result = WeldTopology.resolve(listOf(arc, line), tolerance = 5f)
        assertTrue(result.changed)
        val arcAfter = result.strokes[0].curve!!
        val lineAfter = result.strokes[1].curve!!
        assertEquals(3, arcAfter.points.size)
        assertEquals(3, lineAfter.points.size)
        // Quadratic arc (control 0,80) peaks at y = 40 on x = 0.
        val arcMid = arcAfter.points[1]
        assertEquals(0f, arcMid.position.x, 0.01f)
        assertEquals(40f, arcMid.position.y, 0.01f)
        assertNotNull(arcMid.weldId)
        assertEquals(arcMid.weldId, lineAfter.points[1].weldId)
        assertEquals(arcMid.position.x, lineAfter.points[1].position.x, 0.01f)
        assertEquals(arcMid.position.y, lineAfter.points[1].position.y, 0.01f)
        val afterMaxY = CurveEvaluator.sample(arcAfter).maxOf { it.y }
        assertEquals(beforeMaxY, afterMaxY, 0.05f)
    }

    @Test
    fun `free end snaps onto a nearby existing anchor and welds to it`() {
        val arc = line(1L, -50f, 30f, 50f, 30f)
        val stem = machinePoly(2L, 52f to 30f, 52f to 80f)
        val result = WeldTopology.resolve(listOf(arc, stem), tolerance = 5f)
        assertTrue(result.changed)
        val a = result.strokes[0].curve!!.anchors()
        val b = result.strokes[1].curve!!.anchors()
        assertEquals(2, a.size)
        assertEquals(52f, a.last().position.x, 0.01f)
        assertEquals(30f, a.last().position.y, 0.01f)
        val weld = assertNotNull(a.last().weldId)
        assertEquals(weld, b.first().weldId)
        assertEquals(0, result.splits)
    }

    private fun machinePoly(id: Long, vararg pts: Pair<Float, Float>): Stroke =
        curveStroke(
            id,
            CurveData(kind = CurveKind.POLY, points = pts.map { CurvePoint(Vec2(it.first, it.second)) }),
        )

    @Test
    fun `endpoints farther than tolerance are left alone`() {
        val arc = line(1L, -50f, 30f, 50f, 30f)
        val stem = machinePoly(2L, 60f to 30f, 60f to 80f)
        val result = WeldTopology.resolve(listOf(arc, stem), tolerance = 5f)
        assertFalse(result.changed)
        assertNull(result.strokes[0].curve!!.points.last().weldId)
        assertNull(result.strokes[1].curve!!.points.first().weldId)
    }

    @Test
    fun `nearby interior points are not auto-merged`() {
        val a = machinePoly(1L, -60f to 0f, 0f to 0f, 60f to 0f)
        val b = machinePoly(2L, -20f to 4f, 3f to 0.5f, 40f to 4f)
        val result = WeldTopology.resolve(listOf(a, b), tolerance = 4f)
        assertFalse(result.changed)
        assertTrue(result.strokes.all { s -> s.curve!!.points.all { it.weldId == null } })
    }

    @Test
    fun `manual merge by distance merges only nearby anchors of different curves`() {
        val a = machinePoly(1L, -60f to 0f, 0f to 0f, 60f to 0f)
        val b = machinePoly(2L, -20f to 4f, 3f to 0.5f, 40f to 4f)
        val result = WeldTopology.mergeByDistance(listOf(a, b), tolerance = 4f)
        assertTrue(result.changed)
        assertEquals(1, result.welds)
        val ca = result.strokes[0].curve!!.points
        val cb = result.strokes[1].curve!!.points
        val weld = assertNotNull(ca[1].weldId)
        assertEquals(weld, cb[1].weldId)
        assertEquals(1.5f, ca[1].position.x, 0.01f)
        assertEquals(0.25f, ca[1].position.y, 0.01f)
        assertEquals(1.5f, cb[1].position.x, 0.01f)
        assertEquals(0.25f, cb[1].position.y, 0.01f)
        assertNull(ca[0].weldId)
        // Same-stroke points are never merged together.
        val self = machinePoly(3L, 0f to 0f, 1f to 0f, 30f to 0f)
        val selfResult = WeldTopology.mergeByDistance(listOf(self), tolerance = 5f)
        assertFalse(selfResult.changed)
    }

    @Test
    fun `placeWeld moves every welded peer and keeps the moved anchor fixed`() {
        val a = machinePoly(1L, -60f to 0f, 0f to 0f, 60f to 0f)
        val b = machinePoly(2L, -20f to 4f, 3f to 0.5f, 40f to 4f)
        val merged = WeldTopology.mergeByDistance(listOf(a, b), tolerance = 4f)
        val weldId = assertNotNull(merged.strokes[0].curve!!.points[1].weldId)
        val moved = WeldTopology.placeWeld(
            strokes = merged.strokes,
            weldId = weldId,
            position = Vec2(10f, 5f),
            skipStrokeId = 1L,
        )
        val ca = moved[0].curve!!.points
        val cb = moved[1].curve!!.points
        // Anchor of the skipped (edited) stroke stays as given.
        assertEquals(1.5f, ca[1].position.x, 0.01f)
        assertEquals(0.25f, ca[1].position.y, 0.01f)
        // Peer followed to the requested position.
        assertEquals(10f, cb[1].position.x, 0.01f)
        assertEquals(5f, cb[1].position.y, 0.01f)
        assertTrue(moved[1].points.any { abs(it.x - 10f) < 0.01f && abs(it.y - 5f) < 0.01f })
    }

    @Test
    fun `an open curve closes when its final anchor returns to the first`() {
        val loop = machinePoly(1L, 0f to 0f, 50f to 50f, 2f to 0f)
        val result = WeldTopology.resolve(listOf(loop), tolerance = 5f)
        assertTrue(result.changed)
        val curve = assertNotNull(result.strokes[0].curve)
        assertTrue(curve.cyclic)
        assertEquals(2, curve.points.size)
        assertEquals(0f, curve.points[0].position.x, 0.01f)
        assertTrue(result.strokes[0].closed)
    }

    @Test
    fun `an endpoint touching the interior of another curve splits only that curve`() {
        val stem = machinePoly(1L, 0f to -50f, 0f to 0f)
        val bar = machinePoly(2L, -50f to 0f, 50f to 0f)
        val result = WeldTopology.resolve(listOf(stem, bar), tolerance = 5f)
        assertTrue(result.changed)
        val a = result.strokes[0].curve!!.points
        val b = result.strokes[1].curve!!.points
        assertEquals(2, a.size)
        assertEquals(3, b.size)
        val weld = assertNotNull(a.last().weldId)
        assertEquals(weld, b[1].weldId)
        assertEquals(0f, b[1].position.x, 0.01f)
        assertEquals(0f, b[1].position.y, 0.01f)
        assertEquals(1, result.splits)
    }

    @Test
    fun `an anchor reference survives splits inserted earlier on its curve`() {
        // B has an anchor at its right end; C crosses B's first segment, which
        // inserts a split before that end anchor and shifts its index.
        val b = machinePoly(1L, -50f to 0f, 0f to 0f, 50f to 0f)
        val a = machinePoly(2L, 50f to 30f, 50f to 2f)
        val c = machinePoly(3L, -25f to -20f, -25f to 20f)
        val result = WeldTopology.resolve(listOf(a, b, c), tolerance = 5f)
        assertTrue(result.changed)
        val ca = result.strokes[0].curve!!.points
        val cb = result.strokes[1].curve!!.points
        val cc = result.strokes[2].curve!!.points
        assertEquals(4, cb.size)
        val weldEnd = assertNotNull(cb.last().weldId)
        assertEquals(50f, cb.last().position.x, 0.01f)
        assertEquals(weldEnd, ca.last().weldId)
        val weldCross = assertNotNull(cb[1].weldId)
        assertEquals(weldCross, cc[1].weldId)
        assertTrue(weldEnd != weldCross)
        assertNull(ca.first().weldId)
    }

    @Test
    fun `resolving again is idempotent`() {
        val horizontal = line(1L, -50f, 0f, 50f, 0f)
        val vertical = line(2L, 0f, -50f, 0f, 50f)
        val first = WeldTopology.resolve(listOf(horizontal, vertical), tolerance = 5f)
        val second = WeldTopology.resolve(first.strokes, tolerance = 5f)
        assertFalse(second.changed)
        assertEquals(0, second.splits)
        assertEquals(first.strokes, second.strokes)
    }

    @Test
    fun `three curves crossing at one point share a single weld id`() {
        val a = line(1L, -50f, 0f, 50f, 0f)
        val b = line(2L, 0f, -50f, 0f, 50f)
        val c = machinePoly(3L, -50f to -50f, 0f to 0f, 50f to 50f)
        val result = WeldTopology.resolve(listOf(a, b, c), tolerance = 5f)
        assertTrue(result.changed)
        val ca = result.strokes[0].curve!!.points
        val cb = result.strokes[1].curve!!.points
        val cc = result.strokes[2].curve!!.points
        val wa = assertNotNull(ca.first { dist(it.position, Vec2.ZERO) < 0.01f }.weldId)
        assertEquals(wa, cb.first { dist(it.position, Vec2.ZERO) < 0.01f }.weldId)
        assertEquals(wa, cc.first { dist(it.position, Vec2.ZERO) < 0.01f }.weldId)
        assertEquals(1, result.welds)
        // Only the two Bezier lines were split; the diagonal Poly already had
        // an anchor at the crossing and is reused.
        assertEquals(3, ca.size)
        assertEquals(3, cb.size)
        assertEquals(2, cc.size)
    }

    @Test
    fun `locked curves are neither split nor used as snap targets`() {
        val horizontal = line(1L, -50f, 0f, 50f, 0f)
        val vertical = line(2L, 0f, -50f, 0f, 50f)
        val result = WeldTopology.resolve(
            listOf(horizontal, vertical),
            tolerance = 5f,
            locked = { it.id == 2L },
        )
        assertFalse(result.changed)
        assertEquals(listOf(horizontal, vertical), result.strokes)
    }
}
