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

    private fun stroke(id: Long, materialId: Long) = Stroke(
        id = id,
        points = listOf(StrokePoint(Vec3(0f, 0f, 0f)), StrokePoint(Vec3(10f, 0f, 0f))),
        materialId = materialId,
    )

    @Test
    fun `object slots are shared by its layers and used materials append`() {
        val head = Layer(id = 1L, name = "Base", strokes = listOf(stroke(1L, 2L)))
        val shade = Layer(id = 2L, name = "Shade", strokes = listOf(stroke(2L, 3L)))
        val loose = Layer(id = 3L, name = "Loose", strokes = listOf(stroke(3L, 1L)))
        val document = Document(
            objects = listOf(
                GpObject(
                    id = 10L,
                    name = "Head",
                    layers = listOf(head, shade),
                    materialIds = listOf(4L, 2L, 99L, 2L),
                ),
                GpObject(
                    id = 11L,
                    name = "Loose",
                    layers = listOf(loose),
                ),
            ),
            materials = materials,
        )

        assertEquals(listOf(4L, 2L, 3L), document.effectiveMaterialSlots(head))
        assertEquals(listOf(4L, 2L, 3L), document.effectiveMaterialSlots(shade))
        assertEquals(listOf(4L, 2L, 3L), document.effectiveMaterialSlots(document.gpObject(10L)!!))
        assertEquals(listOf(4L, 2L, 3L), document.effectiveMaterialSlots(10L))
        assertEquals(listOf(1L), document.effectiveMaterialSlots(loose))

        assertEquals(listOf(head, shade), document.objectLayersOf(head))
        assertTrue(document.objectUsesMaterial(head, 2L))
        assertTrue(document.objectUsesMaterial(shade, 3L))
        assertFalse(document.objectUsesMaterial(head, 4L))
        assertTrue(document.objectUsesMaterial(loose, 1L))
        assertFalse(document.objectUsesMaterial(loose, 2L))
        assertTrue(document.objectUsesMaterial(document.gpObject(10L)!!, 3L))
    }

    @Test
    fun `collection scope rolls materials up by object including child collections`() {
        val document = Document(
            objects = listOf(
                GpObject(
                    id = 10L,
                    name = "Head",
                    collectionId = 100L,
                    materialIds = listOf(3L, 1L),
                    layers = listOf(
                        Layer(id = 1L, name = "Base", strokes = listOf(stroke(1L, 1L))),
                        Layer(id = 2L, name = "Top", strokes = listOf(stroke(2L, 2L))),
                    ),
                ),
                GpObject(
                    id = 11L,
                    name = "Nose",
                    collectionId = 101L,
                    materialIds = listOf(2L, 4L),
                    layers = listOf(Layer(id = 3L, name = "Nose")),
                ),
                GpObject(
                    id = 12L,
                    name = "Ear",
                    collectionId = 200L,
                    materialIds = listOf(1L),
                    layers = listOf(Layer(id = 4L, name = "Ear")),
                ),
                GpObject(
                    id = 13L,
                    name = "Loose",
                    materialIds = listOf(3L),
                    layers = listOf(Layer(id = 5L, name = "Loose")),
                ),
            ),
            materials = materials,
            collections = listOf(
                LayerCollection(id = 100L, name = "GRCharacter"),
                LayerCollection(id = 101L, name = "GRGP", parentId = 100L),
                LayerCollection(id = 200L, name = "GRShapes"),
            ),
        )

        val root = document.materialScope(100L)
        assertEquals(listOf("Head", "Nose"), root.map { it.name })
        assertEquals(10L, root[0].id)
        assertEquals("GRCharacter", root[0].collectionName)
        // Explicit object slots [3, 1] followed by the other used material 2.
        assertEquals(listOf(3L, 1L, 2L), root[0].materialIds)
        assertEquals(listOf(2L, 4L), root[1].materialIds)
        assertEquals("Nose", root[1].name)
        assertEquals("GRGP", root[1].collectionName)

        // Child collection scope contains only its own object.
        assertEquals(listOf("Nose"), document.materialScope(101L).map { it.name })
        assertEquals(listOf("Ear"), document.materialScope(200L).map { it.name })

        // Null scope is the objects outside every collection.
        val outside = document.materialScope(null)
        assertEquals(listOf("Loose"), outside.map { it.name })
        assertEquals(13L, outside[0].id)
        assertEquals(null, outside[0].collectionName)
    }

    @Test
    fun `objects keep all used materials in object order`() {
        val document = Document(
            objects = listOf(
                GpObject(
                    id = 10L,
                    name = "Group",
                    materialIds = listOf(3L),
                    layers = listOf(
                        Layer(id = 1L, name = "A", strokes = listOf(stroke(1L, 1L))),
                        Layer(id = 3L, name = "B", strokes = listOf(stroke(3L, 2L))),
                    ),
                ),
                GpObject(
                    id = 11L,
                    name = "Loose",
                    layers = listOf(Layer(id = 2L, name = "Loose", strokes = listOf(stroke(2L, 4L)))),
                ),
            ),
            materials = materials,
        )

        val objects = document.materialScope(null)
        assertEquals(listOf("Group", "Loose"), objects.map { it.name })
        assertEquals(listOf(3L, 1L, 2L), objects[0].materialIds)
        assertEquals(listOf(4L), objects[1].materialIds)
    }

    @Test
    fun `removing a material strips it from object slots but keeps order`() {
        val document = Document(
            objects = listOf(
                GpObject(
                    id = 10L,
                    name = "Loose",
                    materialIds = listOf(1L, 2L, 3L, 2L),
                    layers = listOf(Layer(id = 1L, name = "Loose")),
                ),
                GpObject(
                    id = 11L,
                    name = "Head",
                    materialIds = listOf(3L, 4L, 1L, 4L),
                    layers = listOf(Layer(id = 2L, name = "Head")),
                ),
            ),
            materials = materials,
        )

        val removedTwo = document.removeMaterial(2L)
        assertEquals(listOf(1L, 3L, 4L), removedTwo.materials.map { it.id })
        assertEquals(listOf(1L, 3L), removedTwo.gpObject(10L)!!.materialIds)
        assertEquals(listOf(3L, 4L, 1L, 4L), removedTwo.gpObject(11L)!!.materialIds)

        val removedFour = removedTwo.removeMaterial(4L)
        assertEquals(listOf(3L, 1L), removedFour.gpObject(11L)!!.materialIds)

        val oneLeft = removedFour
            .removeMaterial(1L)
            .removeMaterial(3L)
        assertEquals(listOf(3L), oneLeft.materials.map { it.id })
        // The last material is never removed.
        assertEquals(oneLeft, oneLeft.removeMaterial(3L))
    }

    @Test
    fun `codec round-trips object slots and drops stale or duplicate ids on load`() {
        val original = Document(
            objects = listOf(
                GpObject(
                    id = 10L,
                    name = "Loose",
                    materialIds = listOf(2L, 1L),
                    layers = listOf(Layer(id = 1L, name = "Loose")),
                ),
                GpObject(
                    id = 11L,
                    name = "Head",
                    materialIds = listOf(4L, 3L, 2L),
                    layers = listOf(Layer(id = 2L, name = "Head")),
                ),
            ),
            materials = materials,
        )
        val decoded = ProjectCodec.decode(ProjectCodec.encode(ProjectFile("Slots", 7L, original)))
        assertEquals(original, decoded.document)

        val stale = Document(
            objects = listOf(
                GpObject(
                    id = 10L,
                    name = "Loose",
                    materialIds = listOf(2L, 99L, 2L, 1L),
                    layers = listOf(Layer(id = 1L, name = "Loose")),
                ),
                GpObject(
                    id = 11L,
                    name = "Head",
                    materialIds = listOf(77L, 3L, 3L),
                    layers = listOf(Layer(id = 2L, name = "Head")),
                ),
            ),
            materials = materials,
        )
        val cleaned = ProjectCodec.decode(ProjectCodec.encode(ProjectFile("Clean", 8L, stale)))
        assertEquals(listOf(2L, 1L), cleaned.document.gpObject(10L)!!.materialIds)
        assertEquals(listOf(3L), cleaned.document.gpObject(11L)!!.materialIds)
    }
}
