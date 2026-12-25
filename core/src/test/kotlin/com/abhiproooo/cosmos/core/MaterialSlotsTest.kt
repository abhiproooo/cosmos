package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MaterialSlotsTest {

    private fun material(id: Long, name: String) = Material(
        id = id,
        name = name,
        strokeColorArgb = 0xFF141414.toInt(),
        fillColorArgb = 0xFFC9CCD2.toInt(),
    )

    private val materials = listOf(
        material(1L, "MALine"),
        material(2L, "MASkin"),
        material(3L, "MATint"),
        material(4L, "MAShade"),
    )

    private fun stroke(id: Long, slot: Int) = Stroke(
        id = id,
        points = listOf(StrokePoint(Vec3(0f, 0f, 0f)), StrokePoint(Vec3(10f, 0f, 0f))),
        materialSlot = slot,
    )

    @Test
    fun `object slots are shared by its layers and resolve strokes through them`() {
        // Object 10's slots: slot0=MALine(1), slot1=MASkin(2), slot2=MATint(3).
        val head = Layer(id = 1L, name = "Base", strokes = listOf(stroke(1L, 1)))
        val shade = Layer(id = 2L, name = "Shade", strokes = listOf(stroke(2L, 2)))
        val document = Document(
            objects = listOf(
                GpObject(
                    id = 10L,
                    name = "Head",
                    layers = listOf(head, shade),
                    materialIds = listOf(1L, 2L, 3L),
                ),
                GpObject(
                    id = 11L,
                    name = "Loose",
                    layers = listOf(Layer(id = 3L, name = "Loose", strokes = listOf(stroke(3L, 0)))),
                ),
            ),
            materials = materials,
        )

        // Slots live on the object and are shared by every layer in it.
        assertEquals(listOf(1L, 2L, 3L), document.gpObject(10L)!!.materialIds)
        assertEquals(emptyList(), document.gpObject(11L)!!.materialIds)

        // materialFor resolves each stroke through its owning object's slots.
        assertEquals(material(1L, "MALine"), document.materialFor(head, stroke(1L, 0)))
        assertEquals(material(2L, "MASkin"), document.materialFor(shade, stroke(2L, 1)))
        // Out-of-range slot clamps to slot 0.
        assertEquals(material(1L, "MALine"), document.materialFor(head, stroke(9L, 99)))

        assertEquals(listOf(head, shade), document.objectLayersOf(head))
        assertTrue(document.objectUsesMaterial(document.gpObject(10L)!!, 2L))
        assertTrue(document.objectUsesMaterial(document.gpObject(11L)!!, 1L))
        assertFalse(document.objectUsesMaterial(document.gpObject(10L)!!, 4L))
    }

    @Test
    fun `multi-collection membership and ancestor visibility`() {
        val document = Document(
            objects = listOf(
                GpObject(
                    id = 10L,
                    name = "Head",
                    collectionIds = listOf(100L, 101L),
                    visible = true,
                    locked = false,
                    layers = listOf(Layer(id = 1L, name = "Base")),
                ),
                GpObject(
                    id = 11L,
                    name = "Nose",
                    collectionIds = listOf(101L),
                    visible = true,
                    locked = false,
                    layers = listOf(Layer(id = 3L, name = "Nose")),
                ),
                GpObject(
                    id = 12L,
                    name = "Ear",
                    collectionIds = emptyList(),
                    visible = true,
                    locked = false,
                    layers = listOf(Layer(id = 4L, name = "Ear")),
                ),
            ),
            materials = materials,
            collections = listOf(
                LayerCollection(id = 100L, name = "GRCharacter", visible = true, locked = false),
                LayerCollection(id = 101L, name = "GRGP", parentId = 100L, visible = false, locked = false),
                LayerCollection(id = 200L, name = "GRShapes", visible = true, locked = false),
            ),
        )

        val head = document.gpObject(10L)!!
        assertTrue(document.isObjectInCollection(head, 100L))
        assertTrue(document.isObjectInCollection(head, 101L))
        assertFalse(document.isObjectInCollection(head, 200L))
        assertEquals(2, document.objectCountInCollection(100L)) // Head + Nose
        assertEquals(2, document.layerCountInCollection(100L))

        // Head belongs to GRGP which is invisible, so Head is not visible.
        assertFalse(document.isObjectVisible(head))
        assertFalse(document.isLayerVisible(document.layer(1L)!!))

        // Nose also belongs to GRGP -> not visible.
        assertFalse(document.isObjectVisible(document.gpObject(11L)!!))

        // Ear is uncollected and visible.
        assertTrue(document.isObjectVisible(document.gpObject(12L)!!))
    }

    @Test
    fun `removing a material strips it from object slots and remaps stroke slots`() {
        val document = Document(
            objects = listOf(
                GpObject(
                    id = 10L,
                    name = "Loose",
                    materialIds = listOf(1L, 2L, 3L),
                    layers = listOf(
                        Layer(id = 1L, name = "A", strokes = listOf(
                            stroke(1L, 0), // MALine
                            stroke(2L, 1), // MASkin
                            stroke(3L, 2), // MATint
                        )),
                    ),
                ),
            ),
            materials = materials,
        )

        val removedTwo = document.removeMaterial(2L) // slot 1
        // Slot 1 removed: slot 2 (MATint) shifts to slot 1.
        assertEquals(listOf(1L, 3L), removedTwo.gpObject(10L)!!.materialIds)
        val layer = removedTwo.layer(1L)!!
        // stroke(1L,0) MALine stays slot 0 -> material id 1; stroke(2L,1) MASkin removed ->
        // remapped to slot 0 (MALine); stroke(3L,2) MATint shifts from slot 2 to slot 1.
        assertEquals(1L, removedTwo.materialIdFor(layer, layer.strokes[0]))
        assertEquals(listOf(0, 0, 1), layer.strokes.map { it.materialSlot })
    }

    @Test
    fun `removeMaterialSlot removes one slot and remaps strokes`() {
        val document = Document(
            objects = listOf(
                GpObject(
                    id = 10L,
                    name = "Obj",
                    materialIds = listOf(1L, 2L, 3L),
                    layers = listOf(
                        Layer(id = 1L, name = "A", strokes = listOf(
                            stroke(1L, 0), stroke(2L, 1), stroke(3L, 2),
                        )),
                    ),
                ),
            ),
            materials = materials,
        )
        val next = document.removeMaterialSlot(10L, 1) // remove MASkin (slot 1)
        assertEquals(listOf(1L, 3L), next.gpObject(10L)!!.materialIds)
        // slot 2 -> slot 1, slot 0 unchanged, slot 1 -> slot 0.
        assertEquals(listOf(0, 0, 1), next.layer(1L)!!.strokes.map { it.materialSlot })
    }

    @Test
    fun `codec round-trips object slots, multi-collection, and live transforms`() {
        val original = Document(
            objects = listOf(
                GpObject(
                    id = 10L,
                    name = "Loose",
                    collectionIds = listOf(100L),
                    materialIds = listOf(2L, 1L),
                    location = Vec2(3f, 4f),
                    rotation = 45f,
                    scale = Vec2(2f, 3f),
                    layers = listOf(
                        Layer(id = 1L, name = "Loose", strokes = listOf(stroke(1L, 1))),
                    ),
                ),
            ),
            materials = materials,
            collections = listOf(LayerCollection(id = 100L, name = "Col")),
        )
        val decoded = ProjectCodec.decode(ProjectCodec.encode(ProjectFile("Slots", 7L, original)))
        assertEquals(original, decoded.document)
    }
}
