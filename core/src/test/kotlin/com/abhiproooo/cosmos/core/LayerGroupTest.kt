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
                    layers = listOf(Layer(id = 1L, name = "a")),
                ),
            ),
        )
        val edited = doc.editDrawing(1L, 1) { it }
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
                    collectionIds = listOf(8L),
                    layers = listOf(Layer(id = 1L, name = "Head")),
                ),
                GpObject(
                    id = 8L,
                    name = "Loose",
                    collectionIds = listOf(9L),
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
            doc.collectionChainsOf(doc.gpObjectOf(doc.layer(1L)!!)!!).firstOrNull()?.map { it.name },
        )
        assertEquals(listOf(9L, 8L), doc.collectionChain(8L).map { it.id })
        assertEquals(2, doc.objectCountInCollection(9L))
        assertEquals(1, doc.objectCountInCollection(8L))
        assertEquals(2, doc.layerCountInCollection(9L))
        assertEquals(1, doc.layerCountInCollection(8L))
        assertTrue(doc.collectionChainsOf(doc.gpObjectOf(doc.layer(3L)!!)!!).isEmpty())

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
    fun `an object can belong to multiple collections`() {
        val doc = Document(
            objects = listOf(
                GpObject(
                    id = 7L,
                    name = "Head",
                    collectionIds = listOf(8L, 9L),
                    layers = listOf(Layer(id = 1L, name = "Head")),
                ),
            ),
            collections = listOf(
                LayerCollection(id = 8L, name = "sketch", parentId = 9L),
                LayerCollection(id = 9L, name = "Grease Pencil"),
            ),
        )
        assertTrue(doc.isObjectInCollection(doc.gpObject(7L)!!, 8L))
        assertTrue(doc.isObjectInCollection(doc.gpObject(7L)!!, 9L))
        assertFalse(doc.isObjectInCollection(doc.gpObject(7L)!!, 99L))
        // Both ancestor chains count for visibility/locking.
        assertEquals(2, doc.collectionChainsOf(doc.gpObject(7L)!!).size)
    }

    @Test
    fun `missing collection parents stay safe`() {
        val doc = Document(
            objects = listOf(
                GpObject(
                    id = 5L,
                    name = "Group 5",
                    collectionIds = listOf(4L),
                    layers = listOf(Layer(id = 1L, name = "Loose")),
                ),
            ),
            collections = listOf(LayerCollection(id = 4L, name = "Orphan", parentId = 99L)),
        )
        assertEquals(listOf(4L), doc.collectionChainsOf(doc.gpObjectOf(doc.layer(1L)!!)!!).firstOrNull()?.map { it.id })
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
    fun `live object transform maps local points to world`() {
        val doc = Document(
            objects = listOf(
                GpObject(
                    id = 7L,
                    name = "Head",
                    location = Vec2(5f, -3f),
                    rotation = 0f,
                    scale = Vec2(1f, 1f),
                    layers = listOf(
                        Layer(id = 1L, name = "a", strokes = listOf(line(1L, 10f, 0f, 20f, 0f))),
                    ),
                ),
            ),
        )
        val obj = doc.gpObject(7L)!!
        // Translation applies on top of local points.
        assertEquals(Vec2(15f, -3f), doc.localToWorld(obj, Vec2(10f, 0f)))
        // Scale about the object origin then translate.
        val scaled = doc.copy(objects = doc.objects.map {
            if (it.id == 7L) it.copy(scale = Vec2(2f, 3f)) else it
        })
        val scaledObj = scaled.gpObject(7L)!!
        assertEquals(Vec2(25f, -3f), scaled.localToWorld(scaledObj, Vec2(10f, 0f)))
        // Rotation about the object origin then translate.
        val rotated = doc.copy(objects = doc.objects.map {
            if (it.id == 7L) it.copy(rotation = 90f) else it
        })
        val rotatedObj = rotated.gpObject(7L)!!
        // transformPoint(10,0) with 90deg -> (0,10), then translate by location (5,-3) -> (5,7).
        assertEquals(Vec2(5f, 7f), rotated.localToWorld(rotatedObj, Vec2(10f, 0f)))
        // Local bounds are unaffected by the live transform.
        assertEquals(10f, doc.objectBounds(7L)!!.minX)
        assertEquals(20f, doc.objectBounds(7L)!!.maxX)
    }

    @Test
    fun `default document has one object owning one layer`() {
        val doc = Document()
        assertEquals(1, doc.objects.size)
        assertEquals("Group 1", doc.objects.single().name)
        assertEquals(1L, doc.objects.single().id)
        assertEquals("Layer 1", doc.objects.single().layers.single().name)
        assertEquals(doc.objects.single().layers, doc.layers)
        // Default object starts with no slots; materials must be added explicitly.
        assertEquals(emptyList(), doc.objects.single().materialIds)
    }
}

/** Small helper for testing addObject insertion order without the UI state. */
private object ProjectDoc {
    fun addObject(doc: Document): Document =
        doc.addObject(GpObject(id = 9L, name = "Group 9", layers = listOf(Layer(id = 9L, name = "Layer 9"))))
}
