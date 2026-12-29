package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LayerMaskTest {

    private fun doc() = Document(
        objects = listOf(
            GpObject(
                id = 1L,
                name = "Group",
                layers = listOf(
                    Layer(id = 1L, name = "base"),
                    Layer(
                        id = 2L,
                        name = "shade",
                        masks = listOf(
                            LayerMask(1L, invert = true),
                            LayerMask(1L),
                            LayerMask(5L, enabled = false),
                        ),
                    ),
                    Layer(id = 3L, name = "self", masks = listOf(LayerMask(3L))),
                    Layer(id = 4L, name = "missing", masks = listOf(LayerMask(99L))),
                    Layer(id = 5L, name = "other"),
                ),
            ),
        ),
    )

    @Test
    fun `mask list resolves layers, drops self and missing, and dedupes`() {
        val d = doc()
        assertEquals(listOf(1L, 5L), d.masksOf(d.layer(2L)!!).map { it.layerId })
        assertTrue(d.masksOf(d.layer(3L)!!).isEmpty())
        assertTrue(d.masksOf(d.layer(4L)!!).isEmpty())
        assertTrue(d.masksOf(d.layer(1L)!!).isEmpty())
    }

    @Test
    fun `mask flags are preserved`() {
        val masks = doc().masksOf(doc().layer(2L)!!)
        assertTrue(masks[0].invert)
        assertTrue(masks[0].enabled)
        assertFalse(masks[1].enabled)
    }

    @Test
    fun `mask expansion defaults to zero`() {
        val d = doc()
        val masks = d.masksOf(d.layer(2L)!!)
        assertEquals(2, masks.size)
        assertEquals(0f, masks[0].expansion)
        assertEquals(0f, masks[1].expansion)
    }

    @Test
    fun `mask expansion can be set per entry`() {
        val d = doc()
        val layer = d.layer(2L)!!
        val updated = layer.copy(masks = layer.masks.mapIndexed { i, m ->
            m.copy(expansion = if (i == 0) 4f else -3f)
        })
        val withExpansion = d.copy(objects = d.objects.map { obj ->
            if (obj.id == 1L) obj.copy(layers = obj.layers.map { l ->
                if (l.id == 2L) updated else l
            }) else obj
        })
        val masks = withExpansion.masksOf(withExpansion.layer(2L)!!)
        assertEquals(2, masks.size)
        assertEquals(4f, masks[0].expansion)
        assertEquals(-3f, masks[1].expansion)
    }

    @Test
    fun `mask expansion survives document round-trip via copy`() {
        val d = doc()
        val layer = d.layer(2L)!!
        val expanded = layer.copy(masks = layer.masks.mapIndexed { i, m ->
            m.copy(expansion = if (i == 0) 5f else 0f)
        })
        assertEquals(5f, expanded.masks.first().expansion)
        assertEquals(0f, expanded.masks[1].expansion)
    }

    @Test
    fun `mask list is capped to the stencil bits`() {
        val layers = (1L..12L).map { Layer(id = it, name = "l$it") } +
            Layer(id = 100L, name = "masked", masks = (1L..12L).map { LayerMask(it) })
        val d = Document(objects = listOf(GpObject(id = 1L, name = "Group", layers = layers)))
        assertEquals(MAX_LAYER_MASKS, d.masksOf(d.layer(100L)!!).size)
    }

    @Test
    fun `mask entries survive drawing edits`() {
        val edited = doc().editDrawing(2L, 1) { it }
        assertEquals(3, edited.layer(2L)!!.masks.size)
        assertTrue(edited.layer(2L)!!.masks.first().invert)
    }

    @Test
    fun `layers are unmasked by default`() {
        val layer = Layer(id = 5L, name = "plain")
        assertTrue(layer.masks.isEmpty())
        assertTrue(layer.useMasks)
    }

    @Test
    fun `layer use mask toggle disables its masks without dropping the list`() {
        val d = Document(
            objects = listOf(
                GpObject(
                    id = 1L,
                    name = "Group",
                    layers = listOf(
                        Layer(id = 1L, name = "base"),
                        Layer(id = 2L, name = "shade", masks = listOf(LayerMask(1L))),
                        Layer(id = 3L, name = "off", masks = listOf(LayerMask(1L)), useMasks = false),
                    ),
                ),
            ),
        )
        assertEquals(listOf(1L), d.masksOf(d.layer(2L)!!).map { it.layerId })
        assertTrue(d.masksOf(d.layer(3L)!!).isEmpty())
        assertEquals(1, d.layer(3L)!!.masks.size)
        assertFalse(d.layer(3L)!!.useMasks)
    }

    @Test
    fun `masks may reference a layer of another object`() {
        val d = Document(
            objects = listOf(
                GpObject(
                    id = 1L,
                    name = "A",
                    layers = listOf(
                        Layer(id = 1L, name = "a1"),
                        Layer(id = 2L, name = "a2", masks = listOf(LayerMask(3L))),
                    ),
                ),
                GpObject(
                    id = 2L,
                    name = "B",
                    layers = listOf(Layer(id = 3L, name = "b1")),
                ),
            ),
        )
        // Layer a2 (object A) may be clipped by b1 (object B).
        assertEquals(listOf(3L), d.masksOf(d.layer(2L)!!).map { it.layerId })
    }
}
