package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RibbonTessellatorTest {

    private fun stroke(vararg points: Pair<Float, Float>): Stroke =
        Stroke(
            id = 1L,
            points = points.map { StrokePoint(Vec3(it.first, it.second, 0f), 1f) },
            settings = StrokeSettings(width = 10f),
        )

    @Test
    fun `line of three points produces a strip`() {
        val mesh = RibbonTessellator.tessellate(stroke(0f to 0f, 10f to 0f, 20f to 0f))
        assertEquals(6, mesh.vertices.size / RibbonTessellator.FLOATS_PER_VERTEX)
        assertEquals((3 - 1) * 6, mesh.indexCount)
    }

    @Test
    fun `ribbon width follows the stroke width`() {
        val mesh = RibbonTessellator.tessellate(stroke(0f to 0f, 100f to 0f))
        // A horizontal stroke's vertices span +/- half width vertically.
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var i = 0
        while (i < mesh.vertices.size) {
            minY = minOf(minY, mesh.vertices[i + 1])
            maxY = maxOf(maxY, mesh.vertices[i + 1])
            i += RibbonTessellator.FLOATS_PER_VERTEX
        }
        assertEquals(-5f, minY, 0.01f)
        assertEquals(5f, maxY, 0.01f)
    }

    @Test
    fun `zero pressure narrows the stroke but keeps it visible`() {
        val stroke = Stroke(
            id = 2L,
            points = listOf(
                StrokePoint(Vec3(0f, 0f, 0f), 0f),
                StrokePoint(Vec3(100f, 0f, 0f), 0f),
            ),
            settings = StrokeSettings(width = 10f, minPressureScale = 0.2f),
        )
        val mesh = RibbonTessellator.tessellate(stroke)
        var maxY = -Float.MAX_VALUE
        var i = 0
        while (i < mesh.vertices.size) {
            maxY = maxOf(maxY, mesh.vertices[i + 1])
            i += RibbonTessellator.FLOATS_PER_VERTEX
        }
        assertEquals(1f, maxY, 0.01f)
    }

    @Test
    fun `single point becomes a visible dot`() {
        val mesh = RibbonTessellator.tessellate(stroke(5f to 5f))
        assertEquals(4, mesh.vertices.size / RibbonTessellator.FLOATS_PER_VERTEX)
        assertEquals(6, mesh.indexCount)
    }

    @Test
    fun `every vertex carries a valid skin slot`() {
        val mesh = RibbonTessellator.tessellate(stroke(0f to 0f, 10f to 10f))
        var i = 0
        while (i < mesh.vertices.size) {
            val bone0 = mesh.vertices[i + 9]
            val weight0 = mesh.vertices[i + 13]
            assertEquals(0f, bone0)
            assertTrue(weight0 > 0f, "vertex $i must be influenced by bone 0")
            i += RibbonTessellator.FLOATS_PER_VERTEX
        }
    }
}
