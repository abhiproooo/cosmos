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
    fun `group slots are shared by its layers and used materials append`() {
        val head = Layer(id = 1L, name = "Base", groupId = 10L, strokes = listOf(stroke(1L, 2L)))
        val shade = Layer(id = 2L, name = "Shade", groupId = 10L, strokes = listOf(stroke(2L, 3L)))
        val loose = Layer(id = 3L, name = "Loose", strokes = listOf(stroke(3L, 1L)))
        val document = Document(
            layers = listOf(head, shade, loose),
            materials = materials,
            layerGroups = listOf(
                LayerGroup(id = 10L, name = "Head", materialIds = listOf(4L, 2L, 99L, 2L)),
            ),
        )

        assertEquals(listOf(4L, 2L, 3L), document.effectiveMaterialSlots(head))
        assertEquals(listOf(4L, 2L, 3L), document.effectiveMaterialSlots(shade))
        assertEquals(listOf(1L), document.effectiveMaterialSlots(loose))

        assertEquals(listOf(head, shade), document.objectLayersOf(head))
        assertTrue(document.objectUsesMaterial(head, 2L))
        assertTrue(document.objectUsesMaterial(shade, 3L))
        assertFalse(document.objectUsesMaterial(head, 4L))
        assertTrue(document.objectUsesMaterial(loose, 1L))
        assertFalse(document.objectUsesMaterial(loose, 2L))
    }

    @Test
    fun `collection scope rolls materials up by object including child collections`() {
        val document = Document(
            layers = listOf(
                Layer(id = 1L, name = "Base", groupId = 10L, collectionId = 99L, strokes = listOf(stroke(1L, 1L))),
                Layer(id = 2L, name = "Top", groupId = 10L, strokes = listOf(stroke(2L, 2L))),
                Layer(id = 3L, name = "Nose", collectionId = 101L, materialIds = listOf(2L, 4L)),
                Layer(id = 4L, name = "Ear", collectionId = 200L, materialIds = listOf(1L)),
                Layer(id = 5L, name = "Loose", materialIds = listOf(3L)),
            ),
            materials = materials,
            layerGroups = listOf(
                LayerGroup(id = 10L, name = "Head", collectionId = 100L, materialIds = listOf(3L, 1L)),
            ),
            collections = listOf(
                LayerCollection(id = 100L, name = "GRCharacter"),
                LayerCollection(id = 101L, name = "GRGP", parentId = 100L),
                LayerCollection(id = 200L, name = "GRShapes"),
            ),
        )

        val root = document.materialScope(100L)
        assertEquals(listOf("Head", "Nose"), root.map { it.name })
        assertTrue(root[0].isGroup)
        assertEquals(10L, root[0].id)
        assertEquals("GRCharacter", root[0].collectionName)
        // Explicit group slots [3, 1] followed by the other used material 2.
        assertEquals(listOf(3L, 1L, 2L), root[0].materialIds)
        assertEquals(listOf(2L, 4L), root[1].materialIds)
        assertEquals("Nose", root[1].name)
        assertFalse(root[1].isGroup)
        assertEquals("GRGP", root[1].collectionName)

        // Child collection scope contains only its own object.
        assertEquals(listOf("Nose"), document.materialScope(101L).map { it.name })
        assertEquals(listOf("Ear"), document.materialScope(200L).map { it.name })

        // Null scope is the objects outside every collection.
        val outside = document.materialScope(null)
        assertEquals(listOf("Loose"), outside.map { it.name })
        assertEquals(5L, outside[0].id)
        assertEquals(null, outside[0].collectionName)
    }

    @Test
    fun `interleaved group layers appear once and keep all used materials`() {
        val document = Document(
            layers = listOf(
                Layer(id = 1L, name = "A", groupId = 10L, strokes = listOf(stroke(1L, 1L))),
                Layer(id = 2L, name = "Loose", strokes = listOf(stroke(2L, 4L))),
                Layer(id = 3L, name = "B", groupId = 10L, strokes = listOf(stroke(3L, 2L))),
            ),
            materials = materials,
            layerGroups = listOf(LayerGroup(id = 10L, name = "Group", materialIds = listOf(3L))),
        )

        val objects = document.materialScope(null)
        assertEquals(listOf("Group", "Loose"), objects.map { it.name })
        assertEquals(listOf(3L, 1L, 2L), objects[0].materialIds)
        assertEquals(listOf(4L), objects[1].materialIds)
    }

    @Test
    fun `removing a material strips it from object slots but keeps order`() {
        val document = Document(
            layers = listOf(
                Layer(id = 1L, name = "Loose", materialIds = listOf(1L, 2L, 3L, 2L)),
                Layer(id = 2L, name = "Grouped", groupId = 10L),
            ),
            materials = materials,
            layerGroups = listOf(
                LayerGroup(id = 10L, name = "Head", materialIds = listOf(3L, 4L, 1L, 4L)),
            ),
        )

        val removedTwo = document.removeMaterial(2L)
        assertEquals(listOf(1L, 3L, 4L), removedTwo.materials.map { it.id })
        assertEquals(listOf(1L, 3L), removedTwo.layers[0].materialIds)
        assertEquals(listOf(3L, 4L, 1L, 4L), removedTwo.layerGroups[0].materialIds)

        val removedFour = removedTwo.removeMaterial(4L)
        assertEquals(listOf(3L, 1L), removedFour.layerGroups[0].materialIds)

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
            layers = listOf(
                Layer(id = 1L, name = "Loose", materialIds = listOf(2L, 1L)),
                Layer(id = 2L, name = "Grouped", groupId = 10L),
            ),
            materials = materials,
            layerGroups = listOf(
                LayerGroup(id = 10L, name = "Head", materialIds = listOf(4L, 3L, 2L)),
            ),
        )
        val decoded = ProjectCodec.decode(ProjectCodec.encode(ProjectFile("Slots", 7L, original)))
        assertEquals(original, decoded.document)

        val stale = Document(
            layers = listOf(Layer(id = 1L, name = "Loose", materialIds = listOf(2L, 99L, 2L, 1L))),
            materials = materials,
            layerGroups = listOf(
                LayerGroup(id = 10L, name = "Head", materialIds = listOf(77L, 3L, 3L)),
            ),
        )
        val cleaned = ProjectCodec.decode(ProjectCodec.encode(ProjectFile("Clean", 8L, stale)))
        assertEquals(listOf(2L, 1L), cleaned.document.layers.single().materialIds)
        assertEquals(listOf(3L), cleaned.document.layerGroups.single().materialIds)
    }
}
