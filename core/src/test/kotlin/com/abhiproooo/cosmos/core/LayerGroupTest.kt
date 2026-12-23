package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LayerGroupTest {

    @Test
    fun `document finds objects and owns layers under them`() {
        val doc = Document(
            objects = listOf(
                GpObject(
                    id = 7L,
                    name = "Head",
                    layers = listOf(
                        Layer(id = 1L, name = "a"),
                        Layer(id = 2L, name = "b"),
                    ),
                ),
            ),
        )
        assertEquals("Head", doc.gpObject(7L)?.name)
        assertNull(doc.gpObject(8L))
        assertEquals(7L, doc.gpObjectOf(doc.layer(1L)!!)?.id)
        assertEquals(listOf(1L, 2L), doc.gpObject(7L)!!.layers.map { it.id })
        assertEquals(listOf(1L, 2L), doc.layers.map { it.id })
    }

    @Test
    fun `object and layer flags survive drawing edits`() {
        val doc = Document(
            objects = listOf(
                GpObject(
                    id = 7L,
                    name = "Head",
                    collapsed = true,
                    layers = listOf(Layer(id = 1L, name = "a")),
                ),
            ),
        )
        val edited = doc.editDrawing(1L, 1) { it }
        assertTrue(edited.gpObject(7L)!!.collapsed)
        assertEquals(7L, edited.gpObjectOf(edited.layer(1L)!!)?.id)
    }

    @Test
    fun `layers stay inside their own object when layers are added moved and removed`() {
        val doc = Document(
            objects = listOf(
                GpObject(id = 1L, name = "Group 1", layers = listOf(Layer(id = 1L, name = "Layer 1"))),
                GpObject(id = 2L, name = "Group 2", layers = listOf(Layer(id = 2L, name = "Layer 2"))),
            ),
        )
        val added = doc.addLayer("New", 3L, objectId = 1L)
        assertEquals(listOf(1L, 3L), added.gpObject(1L)!!.layers.map { it.id })
        assertEquals(listOf(2L), added.gpObject(2L)!!.layers.map { it.id })

        val moved = added.moveLayer(3L, -1)
        assertEquals(listOf(3L, 1L), moved.gpObject(1L)!!.layers.map { it.id })

        val removed = moved.removeLayer(3L)
        assertEquals(listOf(1L), removed.gpObject(1L)!!.layers.map { it.id })
        // An object keeps its final layer.
        assertEquals(removed, removed.removeLayer(1L))

        val addedObj = ProjectDoc.addObject(removed)
        assertEquals(listOf(1L, 2L, 9L), addedObj.objects.map { it.id })
        val movedObj = addedObj.moveObject(9L, -2)
        assertEquals(listOf(9L, 1L, 2L), movedObj.objects.map { it.id })
        val removedObj = movedObj.removeObject(9L)
        assertEquals(listOf(1L, 2L), removedObj.objects.map { it.id })
    }

    @Test
    fun `collections nest and gate visibility and locking`() {
        val doc = Document(
            objects = listOf(
                GpObject(
                    id = 7L,
                    name = "Head base",
                    collectionId = 8L,
                    layers = listOf(Layer(id = 1L, name = "Head")),
                ),
                GpObject(
                    id = 8L,
                    name = "Loose",
                    collectionId = 9L,
                    layers = listOf(Layer(id = 2L, name = "Loose")),
                ),
                GpObject(
                    id = 9L,
                    name = "Root",
                    layers = listOf(Layer(id = 3L, name = "Root")),
                ),
            ),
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
        assertEquals(2, doc.objectCountInCollection(9L))
        assertEquals(1, doc.objectCountInCollection(8L))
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
        assertTrue(lockedChild.isObjectLocked(lockedChild.gpObject(7L)!!))
        assertFalse(lockedChild.isObjectLocked(lockedChild.gpObject(8L)!!))
    }

    @Test
    fun `missing collection parents stay safe`() {
        val doc = Document(
            objects = listOf(
                GpObject(
                    id = 5L,
                    name = "Group 5",
                    collectionId = 4L,
                    layers = listOf(Layer(id = 1L, name = "Loose")),
                ),
            ),
            collections = listOf(LayerCollection(id = 4L, name = "Orphan", parentId = 99L)),
        )
        assertEquals(listOf(4L), doc.collectionChainOf(doc.layer(1L)!!).map { it.id })
        assertEquals(1, doc.objectCountInCollection(4L))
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
    fun `object visibility and lock combine with layer flags`() {
        val doc = Document(
            objects = listOf(
                GpObject(
                    id = 7L,
                    name = "Head",
                    visible = false,
                    locked = true,
                    layers = listOf(
                        Layer(id = 1L, name = "a"),
                        Layer(id = 2L, name = "b", visible = false),
                    ),
                ),
            ),
        )
        assertFalse(doc.isLayerVisible(doc.layer(1L)!!))
        assertFalse(doc.isLayerVisible(doc.layer(2L)!!))
        assertTrue(doc.isLayerLocked(doc.layer(1L)!!))
        assertTrue(doc.isLayerLocked(doc.layer(2L)!!))
        assertFalse(doc.isObjectVisible(doc.gpObject(7L)!!))
        assertTrue(doc.isObjectLocked(doc.gpObject(7L)!!))

        val visibleObj = doc.copy(
            objects = listOf(doc.gpObject(7L)!!.copy(visible = true, locked = false)),
        )
        assertTrue(visibleObj.isLayerVisible(visibleObj.layer(1L)!!))
        assertFalse(visibleObj.isLayerVisible(visibleObj.layer(2L)!!))
        assertFalse(visibleObj.isLayerLocked(visibleObj.layer(1L)!!))

        val hiddenLayer = Layer(id = 3L, name = "c", visible = false, locked = true)
        val plain = Document(objects = listOf(GpObject(id = 4L, name = "Group 4", layers = listOf(hiddenLayer))))
        assertFalse(plain.isLayerVisible(hiddenLayer))
        assertTrue(plain.isLayerLocked(hiddenLayer))
    }

    @Test
    fun `object bounds span every layer and drawing key`() {
        val keyed = Layer(
            id = 2L,
            name = "keyed",
            drawings = listOf(
                DrawingKey(1, listOf(line(2L, 10f, 10f, 20f, 20f))),
                DrawingKey(5, listOf(line(3L, -4f, 30f, 0f, 0f))),
            ),
        )
        val doc = Document(
            objects = listOf(
                GpObject(
                    id = 7L,
                    name = "Head",
                    layers = listOf(
                        Layer(id = 1L, name = "static", strokes = listOf(line(1L, 0f, 0f, 10f, 5f))),
                        keyed,
                    ),
                ),
                GpObject(
                    id = 8L,
                    name = "Other",
                    layers = listOf(
                        Layer(id = 3L, name = "other", strokes = listOf(line(4L, -100f, -100f, -90f, -90f))),
                    ),
                ),
            ),
        )
        val bounds = doc.objectBounds(7L)
        assertNotNull(bounds)
        assertEquals(-4f, bounds.minX)
        assertEquals(0f, bounds.minY)
        assertEquals(20f, bounds.maxX)
        assertEquals(30f, bounds.maxY)
        assertNull(doc.objectBounds(99L))
    }

    @Test
    fun `transformObject moves every layer and key together`() {
        val doc = Document(
            objects = listOf(
                GpObject(
                    id = 7L,
                    name = "Head",
                    layers = listOf(
                        Layer(
                            id = 1L, name = "a",
                            strokes = listOf(line(1L, 0f, 0f, 10f, 0f)),
                            locked = true,
                        ),
                        Layer(
                            id = 2L, name = "b",
                            drawings = listOf(DrawingKey(1, listOf(line(2L, 0f, 10f, 10f, 10f)))),
                        ),
                    ),
                ),
                GpObject(
                    id = 8L,
                    name = "Other",
                    layers = listOf(
                        Layer(id = 3L, name = "other", strokes = listOf(line(3L, 1f, 1f, 2f, 2f))),
                    ),
                ),
            ),
        )
        val moved = doc.transformObject(7L, Vec2.ZERO, 1f, 1f, 0f, dx = 5f, dy = -3f)
        val a = moved.layer(1L)!!.strokes.first()
        assertEquals(5f, a.points[0].position.x)
        assertEquals(-3f, a.points[0].position.y)
        assertEquals(15f, a.points[1].position.x)
        assertEquals(-3f, a.points[1].position.y)
        val b = moved.layer(2L)!!.drawings.first().strokes.first()
        assertEquals(5f, b.points[0].position.x)
        assertEquals(7f, b.points[0].position.y)
        // A different object stays put.
        val other = moved.layer(3L)!!.strokes.first()
        assertEquals(1f, other.points[0].position.x)
        assertEquals(1f, other.points[0].position.y)
        // Layer flags do not change during a transform.
        assertTrue(moved.layer(1L)!!.locked)
    }

    @Test
    fun `transformObject scales rotates and flips around the origin`() {
        val doc = Document(
            objects = listOf(
                GpObject(
                    id = 7L,
                    name = "Head",
                    layers = listOf(
                        Layer(
                            id = 1L, name = "a",
                            strokes = listOf(line(1L, 10f, 0f, 20f, 0f)),
                        ),
                    ),
                ),
            ),
        )
        val scaled = doc.transformObject(7L, Vec2.ZERO, 2f, 3f, 0f)
        val sp = scaled.layer(1L)!!.strokes.first().points
        assertEquals(20f, sp[0].position.x)
        assertEquals(0f, sp[0].position.y)
        assertEquals(40f, sp[1].position.x)

        val rotated = doc.transformObject(7L, Vec2.ZERO, 1f, 1f, 90f)
        val rp = rotated.layer(1L)!!.strokes.first().points
        assertEquals(0f, rp[0].position.x, 0.001f)
        assertEquals(10f, rp[0].position.y, 0.001f)

        val flipped = doc.transformObject(7L, Vec2.ZERO, -1f, 1f, 0f)
        val fp = flipped.layer(1L)!!.strokes.first().points
        assertEquals(-10f, fp[0].position.x)
        assertEquals(-20f, fp[1].position.x)

        val same = doc.transformObject(7L, Vec2.ZERO, 1f, 1f, 0f)
        assertTrue(same === doc)
    }

    @Test
    fun `default document has one object owning one layer`() {
        val doc = Document()
        assertEquals(1, doc.objects.size)
        assertEquals("Group 1", doc.objects.single().name)
        assertEquals(1L, doc.objects.single().id)
        assertEquals("Layer 1", doc.objects.single().layers.single().name)
        assertEquals(doc.objects.single().layers, doc.layers)
    }
}

/** Small helper for testing addObject insertion order without the UI state. */
private object ProjectDoc {
    fun addObject(doc: Document): Document =
        doc.addObject(GpObject(id = 9L, name = "Group 9", layers = listOf(Layer(id = 9L, name = "Layer 9"))))
}
