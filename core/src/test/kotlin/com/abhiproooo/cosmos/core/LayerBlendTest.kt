package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals

class LayerBlendTest {

    @Test
    fun `layers default to normal blending`() {
        assertEquals(LayerBlendMode.NORMAL, Layer(id = 1L, name = "L").blendMode)
    }

    @Test
    fun `blend mode survives drawing edits`() {
        val doc = Document().updateLayer(1L) { it.copy(blendMode = LayerBlendMode.MULTIPLY) }
        val edited = doc.editDrawing(1L, 1) { it }
        assertEquals(LayerBlendMode.MULTIPLY, edited.layer(1L)!!.blendMode)
    }

    @Test
    fun `every mode has a distinct label`() {
        val labels = LayerBlendMode.values().map { it.label }
        assertEquals(labels.size, labels.toSet().size)
    }
}
