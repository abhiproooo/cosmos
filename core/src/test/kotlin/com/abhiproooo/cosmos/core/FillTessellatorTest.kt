package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
    fun `stamp parameters control spacing dot size and square rotation`() {
        val points = listOf(
            StrokePoint(Vec3(0f, 0f, 0f)),
            StrokePoint(Vec3(100f, 0f, 0f)),
        )
        val dense = StampTessellator.tessellate(
            points,
            0xFF000000.toInt(),
            6f,
            LineType.DOTS,
            LineTypeParams(spacing = 0.5f),
        )
        val sparse = StampTessellator.tessellate(
            points,
            0xFF000000.toInt(),
            6f,
            LineType.DOTS,
            LineTypeParams(spacing = 5f),
        )
        assertTrue(dense.indexCount > sparse.indexCount)

        val small = StampTessellator.tessellate(
            points,
            0xFF000000.toInt(),
            6f,
            LineType.DOTS,
            LineTypeParams(dotSize = 0.5f, spacing = 5f),
        )
        val large = StampTessellator.tessellate(
            points,
            0xFF000000.toInt(),
            6f,
            LineType.DOTS,
            LineTypeParams(dotSize = 2f, spacing = 5f),
        )
        assertTrue(widthOf(large) > widthOf(small))

        val square = StampTessellator.tessellate(
            points,
            0xFF000000.toInt(),
            6f,
            LineType.SQUARES,
            LineTypeParams(squareRotationDeg = 0f, spacing = 5f),
        )
        val rotated = StampTessellator.tessellate(
            points,
            0xFF000000.toInt(),
            6f,
            LineType.SQUARES,
            LineTypeParams(squareRotationDeg = 45f, spacing = 5f),
        )
        assertFalse(square.vertices.contentEquals(rotated.vertices))
    }

    @Test
    fun `line type parameter helpers clamp to supported ranges`() {
        val params = LineTypeParams()
            .withDotSize(100f)
            .withSpacing(0f)
            .withSquareRotationDeg(-200f)
        assertEquals(4f, params.dotSize)
        assertEquals(0.5f, params.spacing)
        assertEquals(-90f, params.squareRotationDeg)
    }

    private fun widthOf(mesh: RibbonTessellator.MeshData): Float {
        var min = Float.MAX_VALUE
        var max = -Float.MAX_VALUE
        var i = 0
        while (i < mesh.vertices.size) {
            val x = mesh.vertices[i]
            if (x < min) min = x
            if (x > max) max = x
            i += RibbonTessellator.FLOATS_PER_VERTEX
        }
        return max - min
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
