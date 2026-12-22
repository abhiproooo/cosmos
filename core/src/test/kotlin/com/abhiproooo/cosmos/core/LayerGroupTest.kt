package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LayerGroupTest {

    @Test
    fun `document finds groups by id`() {
        val doc = Document(
            layers = listOf(
                Layer(id = 1L, name = "a", groupId = 7L),
                Layer(id = 2L, name = "b"),
            ),
            layerGroups = listOf(LayerGroup(id = 7L, name = "Head")),
        )
        assertEquals("Head", doc.layerGroup(7L)?.name)
        assertNull(doc.layerGroup(8L))
        assertEquals(7L, doc.layer(1L)?.groupId)
        assertNull(doc.layer(2L)?.groupId)
    }

    @Test
    fun `group assignment and collapse survive drawing edits`() {
        val doc = Document(
            layers = listOf(Layer(id = 1L, name = "a", groupId = 7L)),
            layerGroups = listOf(LayerGroup(id = 7L, name = "Head", collapsed = true)),
        )
        val edited = doc.editDrawing(1L, 1) { it }
        assertEquals(7L, edited.layer(1L)?.groupId)
        assertTrue(edited.layerGroup(7L)!!.collapsed)
    }

    @Test
    fun `groups are optional and default empty`() {
        assertTrue(Document().layerGroups.isEmpty())
        assertNull(Document().activeLayer?.groupId)
    }
}
