package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LayerMaskTest {

    private fun doc() = Document(
        layers = listOf(
            Layer(id = 1L, name = "base"),
            Layer(id = 2L, name = "shade", maskLayerIds = listOf(1L, 1L, 5L)),
            Layer(id = 3L, name = "self", maskLayerIds = listOf(3L)),
            Layer(id = 4L, name = "missing", maskLayerIds = listOf(99L)),
            Layer(id = 5L, name = "other"),
        ),
    )

    @Test
    fun `mask list resolves layers, drops self and missing, and dedupes`() {
        val d = doc()
        assertEquals(listOf(1L, 5L), d.maskLayersFor(d.layer(2L)!!).map { it.id })
        assertTrue(d.maskLayersFor(d.layer(3L)!!).isEmpty())
        assertTrue(d.maskLayersFor(d.layer(4L)!!).isEmpty())
        assertTrue(d.maskLayersFor(d.layer(1L)!!).isEmpty())
    }

    @Test
    fun `mask list is capped to the stencil bits`() {
        val layers = (1L..12L).map { Layer(id = it, name = "l$it") } +
            Layer(id = 100L, name = "masked", maskLayerIds = (1L..12L).toList())
        val d = Document(layers = layers)
        assertEquals(MAX_LAYER_MASKS, d.maskLayersFor(d.layer(100L)!!).size)
    }

    @Test
    fun `mask ids survive drawing edits`() {
        val edited = doc().editDrawing(2L, 1) { it }
        assertEquals(listOf(1L, 1L, 5L), edited.layer(2L)!!.maskLayerIds)
    }

    @Test
    fun `layers are unmasked by default`() {
        assertTrue(Layer(id = 5L, name = "plain").maskLayerIds.isEmpty())
    }
}
