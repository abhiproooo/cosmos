package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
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
    fun `collections nest and gate visibility and locking`() {
        val doc = Document(
            layers = listOf(
                Layer(id = 1L, name = "Head", groupId = 7L),
                Layer(id = 2L, name = "Loose", collectionId = 9L),
                Layer(id = 3L, name = "Root"),
            ),
            layerGroups = listOf(LayerGroup(id = 7L, name = "Head base", collectionId = 8L)),
            collections = listOf(
                LayerCollection(id = 8L, name = "sketch", parentId = 9L),
                LayerCollection(id = 9L, name = "Grease Pencil"),
            ),
        )
        assertEquals(
            listOf("Grease Pencil", "sketch"),
            doc.collectionChainOf(doc.layer(1L)!!).map { it.name },
        )
        assertEquals(listOf(9L, 8L), doc.collectionChain(8L).map { it.id })
        assertEquals(2, doc.layerCountInCollection(9L))
        assertEquals(1, doc.layerCountInCollection(8L))
        assertTrue(doc.collectionChainOf(doc.layer(3L)!!).isEmpty())

        val hiddenParent = doc.copy(
            collections = doc.collections.map {
                if (it.id == 9L) it.copy(visible = false) else it
            },
        )
        assertFalse(hiddenParent.isLayerVisible(hiddenParent.layer(1L)!!))
        assertFalse(hiddenParent.isLayerVisible(hiddenParent.layer(2L)!!))
        assertTrue(hiddenParent.isLayerVisible(hiddenParent.layer(3L)!!))

        val lockedChild = doc.copy(
            collections = doc.collections.map {
                if (it.id == 8L) it.copy(locked = true) else it
            },
        )
        assertTrue(lockedChild.isLayerLocked(lockedChild.layer(1L)!!))
        assertFalse(lockedChild.isLayerLocked(lockedChild.layer(2L)!!))
    }

    @Test
    fun `missing collection parents stay safe`() {
        val doc = Document(
            layers = listOf(Layer(id = 1L, name = "Loose", collectionId = 4L)),
            collections = listOf(LayerCollection(id = 4L, name = "Orphan", parentId = 99L)),
        )
        assertEquals(listOf(4L), doc.collectionChainOf(doc.layer(1L)!!).map { it.id })
        assertEquals(1, doc.layerCountInCollection(4L))
        assertEquals(0, doc.layerCountInCollection(99L))
    }

    private fun line(id: Long, x1: Float, y1: Float, x2: Float, y2: Float): Stroke =
        Stroke(
            id = id,
            points = listOf(
                StrokePoint(Vec3(x1, y1, 0f)),
                StrokePoint(Vec3(x2, y2, 0f)),
            ),
        )

    @Test
    fun `group visibility and lock combine with layer flags`() {
        val doc = Document(
            layers = listOf(
                Layer(id = 1L, name = "a", groupId = 7L),
                Layer(id = 2L, name = "b", groupId = 7L, visible = false),
            ),
            layerGroups = listOf(LayerGroup(id = 7L, name = "Head", visible = false, locked = true)),
        )
        assertFalse(doc.isLayerVisible(doc.layer(1L)!!))
        assertFalse(doc.isLayerVisible(doc.layer(2L)!!))
        assertTrue(doc.isLayerLocked(doc.layer(1L)!!))
        assertTrue(doc.isLayerLocked(doc.layer(2L)!!))

        val visibleGroup = doc.copy(layerGroups = listOf(doc.layerGroup(7L)!!.copy(visible = true, locked = false)))
        assertTrue(visibleGroup.isLayerVisible(visibleGroup.layer(1L)!!))
        assertFalse(visibleGroup.isLayerVisible(visibleGroup.layer(2L)!!))
        assertFalse(visibleGroup.isLayerLocked(visibleGroup.layer(1L)!!))

        val ungrouped = Layer(id = 3L, name = "c", visible = false, locked = true)
        val plain = Document(layers = listOf(ungrouped))
        assertFalse(plain.isLayerVisible(ungrouped))
        assertTrue(plain.isLayerLocked(ungrouped))
    }

    @Test
    fun `group bounds span every layer and drawing key`() {
        val keyed = Layer(
            id = 2L,
            name = "keyed",
            groupId = 7L,
            drawings = listOf(
                DrawingKey(1, listOf(line(2L, 10f, 10f, 20f, 20f))),
                DrawingKey(5, listOf(line(3L, -4f, 30f, 0f, 0f))),
            ),
        )
        val doc = Document(
            layers = listOf(
                Layer(id = 1L, name = "static", groupId = 7L, strokes = listOf(line(1L, 0f, 0f, 10f, 5f))),
                keyed,
                Layer(id = 3L, name = "other", strokes = listOf(line(4L, -100f, -100f, -90f, -90f))),
            ),
            layerGroups = listOf(LayerGroup(id = 7L, name = "Head")),
        )
        val bounds = doc.groupBounds(7L)
        assertNotNull(bounds)
        assertEquals(-4f, bounds.minX)
        assertEquals(0f, bounds.minY)
        assertEquals(20f, bounds.maxX)
        assertEquals(30f, bounds.maxY)
        assertNull(doc.groupBounds(99L))
    }

    @Test
    fun `transformGroup moves every layer and key together`() {
        val doc = Document(
            layers = listOf(
                Layer(
                    id = 1L, name = "a", groupId = 7L,
                    strokes = listOf(line(1L, 0f, 0f, 10f, 0f)),
                    locked = true,
                ),
                Layer(
                    id = 2L, name = "b", groupId = 7L,
                    drawings = listOf(DrawingKey(1, listOf(line(2L, 0f, 10f, 10f, 10f)))),
                ),
                Layer(id = 3L, name = "other", strokes = listOf(line(3L, 1f, 1f, 2f, 2f))),
            ),
            layerGroups = listOf(LayerGroup(id = 7L, name = "Head")),
        )
        val moved = doc.transformGroup(7L, Vec2.ZERO, 1f, 1f, 0f, dx = 5f, dy = -3f)
        val a = moved.layer(1L)!!.strokes.first()
        assertEquals(5f, a.points[0].position.x)
        assertEquals(-3f, a.points[0].position.y)
        assertEquals(15f, a.points[1].position.x)
        assertEquals(-3f, a.points[1].position.y)
        val b = moved.layer(2L)!!.drawings.first().strokes.first()
        assertEquals(5f, b.points[0].position.x)
        assertEquals(7f, b.points[0].position.y)
        // A different group/layer stays put.
        val other = moved.layer(3L)!!.strokes.first()
        assertEquals(1f, other.points[0].position.x)
        assertEquals(1f, other.points[0].position.y)
        // Hidden/locked group flags do not change during a transform.
        assertEquals(moved.layer(1L)!!.locked, true)
    }

    @Test
    fun `transformGroup scales rotates and flips around the origin`() {
        val doc = Document(
            layers = listOf(
                Layer(
                    id = 1L, name = "a", groupId = 7L,
                    strokes = listOf(line(1L, 10f, 0f, 20f, 0f)),
                ),
            ),
            layerGroups = listOf(LayerGroup(id = 7L, name = "Head")),
        )
        val scaled = doc.transformGroup(7L, Vec2.ZERO, 2f, 3f, 0f)
        val sp = scaled.layer(1L)!!.strokes.first().points
        assertEquals(20f, sp[0].position.x)
        assertEquals(0f, sp[0].position.y)
        assertEquals(40f, sp[1].position.x)

        val rotated = doc.transformGroup(7L, Vec2.ZERO, 1f, 1f, 90f)
        val rp = rotated.layer(1L)!!.strokes.first().points
        assertEquals(0f, rp[0].position.x, 0.001f)
        assertEquals(10f, rp[0].position.y, 0.001f)

        val flipped = doc.transformGroup(7L, Vec2.ZERO, -1f, 1f, 0f)
        val fp = flipped.layer(1L)!!.strokes.first().points
        assertEquals(-10f, fp[0].position.x)
        assertEquals(-20f, fp[1].position.x)

        val same = doc.transformGroup(7L, Vec2.ZERO, 1f, 1f, 0f)
        assertTrue(same === doc)
    }

    @Test
    fun `groups are optional and default empty`() {
        assertTrue(Document().layerGroups.isEmpty())
        assertNull(Document().activeLayer?.groupId)
    }
}
