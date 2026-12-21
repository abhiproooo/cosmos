package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LayerMaskTest {

    private fun doc() = Document(
        layers = listOf(
            Layer(id = 1L, name = "base"),
            Layer(id = 2L, name = "shade", maskLayerId = 1L),
            Layer(id = 3L, name = "self", maskLayerId = 3L),
            Layer(id = 4L, name = "missing", maskLayerId = 99L),
        ),
    )

    @Test
    fun `mask lookup resolves another layer and ignores self or missing`() {
        val d = doc()
        assertEquals(1L, d.maskLayerFor(d.layer(2L)!!)?.id)
        assertNull(d.maskLayerFor(d.layer(3L)!!))
        assertNull(d.maskLayerFor(d.layer(4L)!!))
        assertNull(d.maskLayerFor(d.layer(1L)!!))
    }

    @Test
    fun `mask id survives drawing edits`() {
        val edited = doc().editDrawing(2L, 1) { it }
        assertEquals(1L, edited.layer(2L)!!.maskLayerId)
    }

    @Test
    fun `layers are unmasked by default`() {
        assertNull(Layer(id = 5L, name = "plain").maskLayerId)
    }
}
