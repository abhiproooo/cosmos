package com.abhiproooo.cosmos.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class StrokeSimplifierTest {

    private fun pt(x: Float, y: Float, corner: Boolean = false) =
        StrokePoint(Vec3(x, y, 0f), 1f, corner = corner)

    private fun stroke(
        points: List<StrokePoint>,
        closed: Boolean = false,
        width: Float = 6f,
    ) = Stroke(
        id = 1L,
        points = points,
        settings = StrokeSettings(width = width),
        closed = closed,
    )

    private fun dist(a: Vec2, b: Vec2): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return sqrt(dx * dx + dy * dy)
    }

    private fun distanceToPolyline(p: Vec2, poly: List<Vec2>, closed: Boolean): Float {
        if (poly.isEmpty()) return Float.MAX_VALUE
        if (poly.size == 1) return dist(p, poly[0])
        var best = Float.MAX_VALUE
        val count = if (closed) poly.size else poly.size - 1
        for (i in 0 until count) {
            val a = poly[i]
            val b = poly[(i + 1) % poly.size]
            val abx = b.x - a.x
            val aby = b.y - a.y
            val len2 = abx * abx + aby * aby
            val t = if (len2 < 1e-9f) 0f else {
                (((p.x - a.x) * abx + (p.y - a.y) * aby) / len2).coerceIn(0f, 1f)
            }
            val q = Vec2(a.x + abx * t, a.y + aby * t)
            val d = dist(p, q)
            if (d < best) best = d
        }
        return best
    }

    private fun maxRawDistance(stroke: Stroke, raw: List<Vec2>): Float {
        val expanded = stroke.expandedPoints().map { it.xy() }
        var worst = 0f
        for (p in raw) {
            val d = distanceToPolyline(p, expanded, stroke.closed)
            if (d > worst) worst = d
        }
        return worst
    }

    @Test
    fun `straight line keeps three to five points`() {
        val raw = List(60) { i ->
            val t = i / 59f
            pt(200f * t, sin(i * 1.7f) * 0.3f)
        }
        val simplified = StrokeSimplifier.simplify(stroke(raw), 3.5f)

        assertTrue(simplified.smooth)
        assertFalse(simplified.closed)
        assertTrue(simplified.points.size in 3..5, "got ${simplified.points.size}")
        assertTrue(dist(simplified.points.first().xy(), raw.first().xy()) < 0.01f)
        assertTrue(dist(simplified.points.last().xy(), raw.last().xy()) < 0.01f)
        val expanded = simplified.expandedPoints()
        assertTrue(expanded.size > simplified.points.size)
        for (p in expanded) assertTrue(abs(p.position.y) < 0.1f)
    }

    @Test
    fun `curve keeps an interior anchor and stays within tolerance`() {
        val rawXY = List(60) { i ->
            val t = i / 59f
            Vec2(200f * t, -20f * sin(PI.toFloat() * t))
        }
        val raw = rawXY.map { pt(it.x, it.y) }
        val simplified = StrokeSimplifier.simplify(stroke(raw), 3.5f)

        assertTrue(simplified.smooth)
        assertTrue(simplified.points.size >= 3)
        val anchors = simplified.points.map { it.xy() }
        assertTrue(
            anchors.any { it.x in 60f..140f && it.y < -10f },
            "expected an interior curve anchor, got $anchors",
        )
        val expanded = simplified.expandedPoints().map { it.xy() }
        assertTrue(
            expanded.any { it.x in 75f..125f && it.y < -16f },
            "expanded curve lost its apex",
        )
        assertTrue(maxRawDistance(simplified, rawXY) <= 5.5f)
    }

    @Test
    fun `sharp tip is exactly one corner anchor`() {
        val raw = List(61) { i ->
            val u = i / 60f
            if (u <= 0.5f) pt(100f * u, 100f * u)
            else pt(100f * u, 100f * (1f - u))
        }
        val simplified = StrokeSimplifier.simplify(stroke(raw), 3.5f)

        assertTrue(simplified.smooth)
        val corners = simplified.points.withIndex().filter { it.value.corner }
        assertEquals(1, corners.size, "expected one sharp corner, got $corners")
        val tip = corners.single().value.position
        assertTrue(dist(Vec2(tip.x, tip.y), Vec2(50f, 50f)) < 4f)
        assertTrue(simplified.points.size in 3..5)
        // The smooth expansion must pass through the tip without rounding it.
        val expanded = simplified.expandedPoints()
        assertTrue(expanded.any { it.corner })
        assertTrue(
            expanded.any {
                dist(Vec2(it.position.x, it.position.y), Vec2(50f, 50f)) < 0.01f
            }
        )
    }

    @Test
    fun `sparse three point v still marks its tip as a corner`() {
        val raw = listOf(pt(0f, 0f), pt(50f, 50f), pt(100f, 0f))
        val simplified = StrokeSimplifier.simplify(stroke(raw), 2f)

        assertTrue(simplified.smooth)
        assertEquals(3, simplified.points.size)
        assertEquals(1, simplified.points.count { it.corner })
        assertTrue(simplified.points[1].corner)
    }

    @Test
    fun `dot stays a single unsmoothed point`() {
        val raw = listOf(pt(12f, 34f))
        val simplified = StrokeSimplifier.simplify(stroke(raw), 3.5f)

        assertFalse(simplified.smooth)
        assertEquals(1, simplified.points.size)
        assertEquals(12f, simplified.points.single().position.x)
        assertEquals(34f, simplified.points.single().position.y)
    }

    @Test
    fun `closed circle simplifies as a smooth ring`() {
        val rawXY = List(80) { i ->
            val a = (2f * PI.toFloat() * i) / 80f
            Vec2(100f * cos(a), 100f * sin(a))
        }
        val raw = rawXY.map { pt(it.x, it.y) }
        val simplified = StrokeSimplifier.simplify(stroke(raw, closed = true), 3.5f)

        assertTrue(simplified.smooth)
        assertTrue(simplified.closed)
        assertTrue(simplified.points.size >= 5, "got ${simplified.points.size}")
        assertTrue(simplified.points.size <= 20, "got ${simplified.points.size}")
        assertEquals(simplified.points.size * StrokeSmoothing.SUBDIVISIONS, simplified.expandedPoints().size)
        assertTrue(maxRawDistance(simplified, rawXY) <= 5f)
        val samples = simplified.expandedAnchored()
        val covered = samples.map { it.anchorSegment }.toSet()
        assertEquals(simplified.points.indices.toSet(), covered)
    }

    @Test
    fun `closed square keeps four corner anchors`() {
        val raw = ArrayList<StrokePoint>()
        val side = 100f
        for (i in 0 until 30) raw.add(pt(i * side / 30f, 0f))
        for (i in 0 until 30) raw.add(pt(side, i * side / 30f))
        for (i in 0 until 30) raw.add(pt(side - i * side / 30f, side))
        for (i in 0 until 30) raw.add(pt(0f, side - i * side / 30f))
        val simplified = StrokeSimplifier.simplify(stroke(raw, closed = true), 3.5f)

        assertTrue(simplified.smooth)
        assertTrue(simplified.closed)
        assertEquals(4, simplified.points.count { it.corner })
        assertEquals(4, simplified.points.size)
        val samples = simplified.expandedAnchored()
        assertEquals(simplified.points.indices.toSet(), samples.map { it.anchorSegment }.toSet())
        val ring = simplified.expandedPoints().map { it.xy() }
        for (p in raw) {
            assertTrue(distanceToPolyline(p.xy(), ring, closed = true) < 0.05f)
        }
    }

    @Test
    fun `curve backed and fill only strokes are untouched`() {
        val curve = CurveData(
            kind = CurveKind.BEZIER,
            points = listOf(
                CurvePoint(Vec2(0f, 0f), handleType = HandleType.AUTO),
                CurvePoint(Vec2(50f, 20f), handleType = HandleType.AUTO),
            ),
        )
        val curveStroke = Stroke(
            id = 3L,
            points = List(30) { pt(it * 2f, sin(it * 0.2f)) },
            curve = curve,
        )
        val fill = Stroke(
            id = 4L,
            points = List(30) { i -> pt(cos(i * 0.4f) * 50f, sin(i * 0.4f) * 50f) },
            closed = true,
            fillOnly = true,
        )
        assertSame(curveStroke, StrokeSimplifier.simplify(curveStroke, 3.5f))
        assertSame(fill, StrokeSimplifier.simplify(fill, 3.5f))
    }

    @Test
    fun `plain closed stroke anchored samples include the seam segment`() {
        val closed = stroke(listOf(pt(0f, 0f), pt(10f, 0f), pt(0f, 10f)), closed = true)
        val samples = closed.expandedAnchored()
        assertEquals(3, samples.size)
        assertEquals(listOf(0, 1, 2), samples.map { it.anchorSegment })
        assertEquals(samples.last().point, closed.points.last())
    }
}
