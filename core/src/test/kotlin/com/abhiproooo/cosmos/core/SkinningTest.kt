package com.abhiproooo.cosmos.core

import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals

class SkinningTest {

    private val bone0 = intArrayOf(0, 1, 2, 3)
    private val weight1 = floatArrayOf(1f, 0f, 0f, 0f)
    private val weightHalf = floatArrayOf(0.5f, 0.5f, 0f, 0f)

    @Test
    fun `single bone applies its full transform`() {
        val palette = listOf(Mat4.rotationZ((PI / 2).toFloat()))
        val out = Skinning.skin(Vec3(1f, 0f, 0f), bone0, weight1, palette)
        assertEquals(0f, out.x, 0.001f)
        assertEquals(1f, out.y, 0.001f)
    }

    @Test
    fun `two bones blend halfway`() {
        val palette = listOf(
            Mat4.identity(),
            Mat4.translation(10f, 0f),
        )
        val out = Skinning.skin(Vec3(0f, 0f, 0f), bone0, weightHalf, palette)
        assertEquals(5f, out.x, 0.001f)
    }

    @Test
    fun `weights are normalised so unnormalised input behaves the same`() {
        val palette = listOf(Mat4.translation(10f, 0f), Mat4.identity())
        val a = Skinning.skin(Vec3(0f, 0f, 0f), bone0, floatArrayOf(0.5f, 0.5f, 0f, 0f), palette)
        val b = Skinning.skin(Vec3(0f, 0f, 0f), bone0, floatArrayOf(5f, 5f, 0f, 0f), palette)
        assertEquals(a.x, b.x, 0.001f)
    }

    @Test
    fun `zero weights leave the point untouched`() {
        val palette = listOf(Mat4.translation(100f, 0f))
        val out = Skinning.skin(Vec3(3f, 4f, 0f), bone0, floatArrayOf(0f, 0f, 0f, 0f), palette)
        assertEquals(3f, out.x, 0.001f)
        assertEquals(4f, out.y, 0.001f)
    }

    @Test
    fun `out of range bone indices are ignored`() {
        val palette = listOf(Mat4.translation(10f, 0f))
        // The 0.5 weight on the missing bone is dropped, so bone 0 takes the full
        // influence instead of the point collapsing toward the origin.
        val out = Skinning.skin(
            Vec3(0f, 0f, 0f),
            intArrayOf(0, 99, 0, 0),
            floatArrayOf(0.5f, 0.5f, 0f, 0f),
            palette,
        )
        assertEquals(10f, out.x, 0.001f)
    }

    @Test
    fun `screen ortho maps canvas corners to clip space`() {
        val m = Mat4.screenOrtho(width = 100f, height = 200f, zoom = 1f, offsetX = 0f, offsetY = 0f)
        val topLeft = m.transform(Vec3(0f, 0f, 0f))
        val bottomRight = m.transform(Vec3(100f, 200f, 0f))
        assertEquals(-1f, topLeft.x, 0.001f)
        assertEquals(1f, topLeft.y, 0.001f)
        assertEquals(1f, bottomRight.x, 0.001f)
        assertEquals(-1f, bottomRight.y, 0.001f)
    }

    @Test
    fun `zoom keeps the focal point under the cursor`() {
        val zoom = 2f
        val offsetX = 30f
        val offsetY = 40f
        val m = Mat4.screenOrtho(100f, 200f, zoom, offsetX, offsetY)
        // World point at the canvas origin must map to clip (-1, +1).
        val origin = m.transform(Vec3(offsetX, offsetY, 0f))
        assertEquals(-1f, origin.x, 0.001f)
        assertEquals(1f, origin.y, 0.001f)
    }
}
