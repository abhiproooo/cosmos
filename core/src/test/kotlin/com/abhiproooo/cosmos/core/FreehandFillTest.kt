package com.abhiproooo.cosmos.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Freehand Fill loop: dragged dotted boundary fills the region inside it. */
class FreehandFillTest {

    private fun roundedSquare(size: Float = 80f): List<Vec2> = listOf(
        Vec2(0f, 0f),
        Vec2(size, 0f),
        Vec2(size, size),
        Vec2(0f, size),
        Vec2(0f, 0f),
    )

    @Test
    fun `closed freehand path is detected as loop`() {
        assertTrue(FreehandFill.isClosedLoop(roundedSquare()))
    }

    @Test
    fun `open drag path and straight sweep are not loops`() {
        val straight = listOf(
            Vec2(0f, 0f), Vec2(20f, 0f), Vec2(40f, 0f), Vec2(60f, 0f),
        )
        assertFalse(FreehandFill.isClosedLoop(straight))
        val openArc = listOf(
            Vec2(0f, 0f), Vec2(40f, 20f), Vec2(80f, 60f), Vec2(100f, 100f),
        )
        assertFalse(FreehandFill.isClosedLoop(openArc))
        assertFalse(FreehandFill.isClosedLoop(listOf(Vec2.ZERO, Vec2(10f, 10f))))
    }

    @Test
    fun `interior seeds land inside closed polygon`() {
        val loop = roundedSquare()
        val seeds = FreehandFill.interiorSeeds(loop)
        assertTrue(seeds.isNotEmpty())
        for (seed in seeds) {
            assertTrue(FreehandFill.pointInPolygon(seed, loop))
        }
    }

    @Test
    fun `thin eyebag loop still receives interior seeds`() {
        val loop = (0..24).map { i ->
            val t = i / 24f * 2f * PI.toFloat()
            Vec2(80f + 80f * cos(t), 20f + 10f * sin(t))
        }
        assertTrue(FreehandFill.isClosedLoop(loop))
        val seeds = FreehandFill.interiorSeeds(loop)
        assertTrue(seeds.isNotEmpty(), "thin loop must be seedable")
    }

    @Test
    fun `temporary loop boundary fills enclosed area with no existing strokes`() {
        val loop = roundedSquare()
        val boundary = FreehandFill.toBoundaryStroke(loop)
        val seeds = FreehandFill.interiorSeeds(loop)
        val regions = RegionFill.findRegions(
            listOf(boundary),
            seeds,
            RegionFillOptions(precision = 128),
        )
        assertEquals(1, regions.size)
        val region = regions[0]
        assertFalse(region.touchesBorder)
        val area = abs(Polygons.signedArea(region.outer))
        assertEquals(6400f, area, 6400f * 0.12f)
    }
}
