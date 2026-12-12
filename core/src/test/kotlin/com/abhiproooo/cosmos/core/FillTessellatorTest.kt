package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FillTessellatorTest {

    private fun loop(): List<StrokePoint> = listOf(
        StrokePoint(Vec3(0f, 0f, 0f)),
        StrokePoint(Vec3(10f, 0f, 0f)),
        StrokePoint(Vec3(10f, 10f, 0f)),
        StrokePoint(Vec3(0f, 10f, 0f)),
    )

    @Test
    fun `square loop becomes one fan`() {
        val mesh = FillTessellator.tessellate(loop(), 0xFF112233.toInt())
        assertEquals(4, mesh.vertices.size / RibbonTessellator.FLOATS_PER_VERTEX)
        assertEquals(2 * 3, mesh.indexCount)
    }

    @Test
    fun `duplicate closing point is dropped`() {
        val mesh = FillTessellator.tessellate(loop() + loop().first(), 0xFF112233.toInt())
        assertEquals(4, mesh.vertices.size / RibbonTessellator.FLOATS_PER_VERTEX)
        assertEquals(2 * 3, mesh.indexCount)
    }

    @Test
    fun `degenerate loop produces no geometry`() {
        val mesh = FillTessellator.tessellate(loop().take(2), 0xFF112233.toInt())
        assertEquals(0, mesh.indexCount)
    }

    @Test
    fun `fill vertices carry a valid skin slot`() {
        val mesh = FillTessellator.tessellate(loop(), 0xFF112233.toInt())
        var i = 0
        while (i < mesh.vertices.size) {
            assertEquals(1f, mesh.vertices[i + 13])
            i += RibbonTessellator.FLOATS_PER_VERTEX
        }
    }

    @Test
    fun `stamp line type emits geometry along the path`() {
        val points = listOf(
            StrokePoint(Vec3(0f, 0f, 0f)),
            StrokePoint(Vec3(100f, 0f, 0f)),
        )
        val dots = StampTessellator.tessellate(points, 0xFF000000.toInt(), 6f, LineType.DOTS)
        val squares = StampTessellator.tessellate(points, 0xFF000000.toInt(), 6f, LineType.SQUARES)
        assertTrue(dots.indexCount > 0)
        assertTrue(squares.indexCount > 0)
        assertTrue(dots.indexCount > squares.indexCount)
    }

    @Test
    fun `layer opacity interpolates between keys`() {
        val layer = Layer(
            id = 1L,
            name = "Layer",
            opacityKeys = listOf(OpacityKey(1, 0f), OpacityKey(11, 1f)),
        )
        assertEquals(0f, layer.opacityAt(1), 0.001f)
        assertEquals(0.5f, layer.opacityAt(6), 0.001f)
        assertEquals(1f, layer.opacityAt(250), 0.001f)
    }
}
