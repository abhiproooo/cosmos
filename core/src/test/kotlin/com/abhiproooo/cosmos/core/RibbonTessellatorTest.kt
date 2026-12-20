package com.abhiproooo.cosmos.core

import kotlin.math.abs
import kotlin.math.sqrt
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
    fun `closed rectangle gets mitered corners with one vertex pair per anchor`() {
        val stroke = Stroke(
            id = 4L,
            points = listOf(
                0f to 0f, 100f to 0f, 100f to 100f, 0f to 100f, 0f to 0f,
            ).map { StrokePoint(Vec3(it.first, it.second, 0f), 1f) },
            settings = StrokeSettings(width = 20f),
            closed = true,
        )
        val mesh = RibbonTessellator.tessellate(stroke)
        // The repeated closing point is dropped: four anchors, two vertices each.
        assertEquals(8, mesh.vertices.size / RibbonTessellator.FLOATS_PER_VERTEX)
        assertEquals(4 * 6, mesh.indexCount)

        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var i = 0
        while (i < mesh.vertices.size) {
            minX = minOf(minX, mesh.vertices[i])
            maxX = maxOf(maxX, mesh.vertices[i])
            minY = minOf(minY, mesh.vertices[i + 1])
            maxY = maxOf(maxY, mesh.vertices[i + 1])
            i += RibbonTessellator.FLOATS_PER_VERTEX
        }
        // A 20-wide rectangle spans 10 outside every edge at the 90-degree miter.
        assertEquals(-10f, minX, 0.01f)
        assertEquals(110f, maxX, 0.01f)
        assertEquals(-10f, minY, 0.01f)
        assertEquals(110f, maxY, 0.01f)
    }

    @Test
    fun `open polyline corners are mitered`() {
        val mesh = RibbonTessellator.tessellate(
            Stroke(
                id = 5L,
                points = listOf(
                    0f to 0f, 100f to 0f, 100f to 100f,
                ).map { StrokePoint(Vec3(it.first, it.second, 0f), 1f) },
                settings = StrokeSettings(width = 20f),
            )
        )
        var foundOuter = false
        var foundInner = false
        var i = 0
        while (i < mesh.vertices.size) {
            val x = mesh.vertices[i]
            val y = mesh.vertices[i + 1]
            if (abs(x - 90f) < 0.01f && abs(y - 10f) < 0.01f) foundOuter = true
            if (abs(x - 110f) < 0.01f && abs(y + 10f) < 0.01f) foundInner = true
            i += RibbonTessellator.FLOATS_PER_VERTEX
        }
        assertTrue(foundOuter, "expected the outside miter vertex at (90, 10)")
        assertTrue(foundInner, "expected the inside miter vertex at (110, -10)")
    }

    @Test
    fun `minimum world width keeps a hairline visible`() {
        val hairline = Stroke(
            id = 8L,
            points = listOf(
                StrokePoint(Vec3(0f, 0f, 0f), 1f),
                StrokePoint(Vec3(100f, 0f, 0f), 1f),
            ),
            settings = StrokeSettings(width = 2f),
        )
        val mesh = RibbonTessellator.tessellate(
            hairline,
            minWorldWidth = 6f,
        )
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var i = 0
        while (i < mesh.vertices.size) {
            minY = minOf(minY, mesh.vertices[i + 1])
            maxY = maxOf(maxY, mesh.vertices[i + 1])
            i += RibbonTessellator.FLOATS_PER_VERTEX
        }
        assertEquals(-3f, minY, 0.01f)
        assertEquals(3f, maxY, 0.01f)
    }

    @Test
    fun `closed stroke without a repeated point wraps the seam`() {
        val mesh = RibbonTessellator.tessellate(
            Stroke(
                id = 6L,
                points = listOf(
                    0f to 0f, 100f to 0f, 100f to 100f, 0f to 100f,
                ).map { StrokePoint(Vec3(it.first, it.second, 0f), 1f) },
                settings = StrokeSettings(width = 20f),
                closed = true,
            )
        )
        assertEquals(8, mesh.vertices.size / RibbonTessellator.FLOATS_PER_VERTEX)
        assertEquals(4 * 6, mesh.indexCount)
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

    @Test
    fun `roughness varies width along the stroke but stays bounded and deterministic`() {
        val ink = Stroke(
            id = 42L,
            points = List(14) { i -> StrokePoint(Vec3(i * 10f, 0f, 0f), 1f) },
            settings = StrokeSettings(width = 10f, roughness = 1f),
        )
        val first = RibbonTessellator.tessellate(ink)
        val second = RibbonTessellator.tessellate(ink)
        assertTrue(first.vertices.contentEquals(second.vertices), "same stroke must tessellate identically")

        val halfWidths = ArrayList<Float>()
        var i = 0
        while (i < first.vertices.size) {
            val top = first.vertices[i + 1]
            val bottom = first.vertices[i + RibbonTessellator.FLOATS_PER_VERTEX + 1]
            halfWidths.add(abs(top - bottom) * 0.5f)
            i += 2 * RibbonTessellator.FLOATS_PER_VERTEX
        }
        assertTrue(
            halfWidths.max() - halfWidths.min() > 0.5f,
            "roughness should visibly change the width: $halfWidths",
        )
        for (hw in halfWidths) {
            assertTrue(hw >= 5f * 0.58f - 0.01f, "width factor below the documented bound: $hw")
            assertTrue(hw <= 5f * 1.42f + 0.01f, "width factor above the documented bound: $hw")
        }
    }

    @Test
    fun `bleed expands ribbon geometry by the shared bleed spread`() {
        val normal = RibbonTessellator.tessellate(stroke(0f to 0f, 100f to 0f))
        val bleeding = RibbonTessellator.tessellate(
            Stroke(
                id = 7L,
                points = listOf(
                    StrokePoint(Vec3(0f, 0f, 0f), 1f),
                    StrokePoint(Vec3(100f, 0f, 0f), 1f),
                ),
                settings = StrokeSettings(width = 10f, bleed = 1f),
            )
        )
        assertEquals(1f, RibbonTessellator.bleedScale(0f), 0.0001f)
        assertEquals(1f + RibbonTessellator.BLEED_SPREAD, RibbonTessellator.bleedScale(1f), 0.0001f)

        var normalMaxY = -Float.MAX_VALUE
        var bleedingMaxY = -Float.MAX_VALUE
        for (mesh in listOf(normal, bleeding)) {
            var i = 0
            while (i < mesh.vertices.size) {
                if (mesh === normal) normalMaxY = maxOf(normalMaxY, mesh.vertices[i + 1])
                else bleedingMaxY = maxOf(bleedingMaxY, mesh.vertices[i + 1])
                i += RibbonTessellator.FLOATS_PER_VERTEX
            }
        }
        assertEquals(5f, normalMaxY, 0.01f)
        assertEquals(5f * RibbonTessellator.bleedScale(1f), bleedingMaxY, 0.01f)
    }

    @Test
    fun `bleeding single point is a round ink drop fan`() {
        val dot = Stroke(
            id = 9L,
            points = listOf(StrokePoint(Vec3(5f, 7f, 0f), 1f)),
            settings = StrokeSettings(width = 10f, bleed = 1f),
        )
        val mesh = RibbonTessellator.tessellate(dot)
        assertEquals(17, mesh.vertices.size / RibbonTessellator.FLOATS_PER_VERTEX)
        assertEquals(16 * 3, mesh.indexCount)
        assertEquals(0f, mesh.vertices[8])
        val radius = 5f * RibbonTessellator.bleedScale(1f)
        for (k in 1..16) {
            val o = k * RibbonTessellator.FLOATS_PER_VERTEX
            assertEquals(1f, mesh.vertices[o + 8])
            val dx = mesh.vertices[o] - 5f
            val dy = mesh.vertices[o + 1] - 7f
            assertEquals(radius, sqrt(dx * dx + dy * dy), 0.01f)
        }
    }
}
