package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ProjectCodecTest {

    @Test
    fun roundTripsTheWholeDocument() {
        val material = Material(
            id = 13L,
            name = "MASkin \"warm\"\n",
            strokeColorArgb = 0xFF223344.toInt(),
            fillColorArgb = 0xFFEEDDCC.toInt(),
            strokeEnabled = true,
            fillEnabled = true,
            lineType = LineType.SQUARES,
            visible = false,
            locked = true,
        )
        val curve = CurveData(
            kind = CurveKind.BEZIER,
            points = listOf(
                CurvePoint(
                    position = Vec2(10.25f, -20.5f),
                    left = Vec2(1f, 2f),
                    right = Vec2(3f, 4f),
                    handleType = HandleType.ALIGNED,
                    weight = 1.5f,
                    radius = 0.75f,
                    tilt = 0.3f,
                    weldId = 99L,
                ),
                CurvePoint(position = Vec2(100f, 50f)),
            ),
            cyclic = true,
            resolution = 24,
            order = 3,
            fill = CurveFill.BOTH,
        )
        val freehand = Stroke(
            id = 7L,
            points = listOf(
                StrokePoint(Vec3(0.1f, -0.2f, 0.5f), pressure = 0.4f, weldId = 5L, corner = true),
                StrokePoint(Vec3(20.5f, 30.25f, 0f), pressure = 1f),
            ),
            settings = StrokeSettings(
                width = 3.5f,
                colorArgb = 0xFF010203.toInt(),
                minPressureScale = 0.4f,
                opacity = 0.8f,
                roughness = 0.25f,
                bleed = 0.1f,
                capRound = false,
            ),
            materialId = 13L,
            closed = true,
            fillOnly = false,
            outlineOnly = true,
            mode = StrokeMode.FILL,
            holes = listOf(
                listOf(
                    StrokePoint(Vec3(1f, 1f, 0f), weldId = 44L),
                    StrokePoint(Vec3(2f, 2f, 0f)),
                    StrokePoint(Vec3(1f, 2f, 0f), corner = true),
                ),
            ),
            curve = curve,
            smooth = true,
        )
        val smoothStroke = Stroke(
            id = 8L,
            points = listOf(
                StrokePoint(Vec3(4f, 5f, 0f)),
                StrokePoint(Vec3(6f, 7f, 0f), corner = true),
            ),
            materialId = 1L,
            smooth = true,
        )
        val document = Document(
            objects = listOf(
                GpObject(
                    id = 30L,
                    name = "Reference",
                    collectionId = 10L,
                    layers = listOf(
                        Layer(
                            id = 3L,
                            name = "Reference",
                            image = ImageRef("/tmp/ref.png", x = -100f, y = -50f, width = 400f, height = 300f),
                        ),
                    ),
                ),
                GpObject(
                    id = 20L,
                    name = "Head base",
                    collapsed = true,
                    visible = false,
                    locked = true,
                    collectionId = 11L,
                    materialIds = listOf(1L, 13L),
                    layers = listOf(
                        Layer(
                            id = 1L,
                            name = "Base colour",
                            strokes = listOf(freehand, smoothStroke),
                            visible = true,
                            opacity = 0.9f,
                            lineOpacity = 0.8f,
                            fillOpacity = 0.7f,
                            blendMode = LayerBlendMode.MULTIPLY,
                            masks = listOf(LayerMask(layerId = 3L, invert = true, enabled = false)),
                            locked = true,
                            opacityKeys = listOf(OpacityKey(1, 0.25f), OpacityKey(10, 1f)),
                        ),
                        Layer(
                            id = 2L,
                            name = "Shade",
                            drawings = listOf(
                                DrawingKey(1, listOf(smoothStroke.copy(id = 11L))),
                                DrawingKey(6, emptyList(), breakdown = true),
                            ),
                        ),
                    ),
                ),
            ),
            materials = DefaultMaterials + material,
            collections = listOf(
                LayerCollection(id = 10L, name = "GRGP", collapsed = true),
                LayerCollection(
                    id = 11L,
                    name = "GRCharacter",
                    parentId = 10L,
                    visible = false,
                    locked = true,
                ),
            ),
        )
        val original = ProjectFile("Head turn \"draft\"", 1234567890123L, document)

        val text = ProjectCodec.encode(original)
        assertTrue(text.startsWith("{\"format\":\"cosmos-project\""))
        val decoded = ProjectCodec.decode(text)

        assertEquals(original, decoded)
    }

    @Test
    fun legacyVersionOneGroupsAndLooseLayersMigrateToObjects() {
        val decoded = ProjectCodec.decode(
            """
            {
              "format": "cosmos-project",
              "version": 1,
              "name": "Old sketch",
              "document": {
                "layers": [
                  {
                    "id": 1, "name": "Base", "groupId": 20,
                    "collectionId": 10, "materialIds": [4]
                  },
                  {
                    "id": 2, "name": "Shade", "groupId": 20,
                    "drawings": [{"frame": 1, "strokes": []}]
                  },
                  {
                    "id": 3, "name": "Loose", "collectionId": 10,
                    "materialIds": [3, 77], "visible": false, "locked": true,
                    "opacity": 0.4, "masks": [{"layerId": 1, "invert": true}]
                  }
                ],
                "layerGroups": [
                  {
                    "id": 20, "name": "Head", "collapsed": true,
                    "visible": false, "locked": true,
                    "collectionId": 11, "materialIds": [2, 99, 1]
                  },
                  {"id": 21, "name": "Empty", "materialIds": [4]}
                ],
                "collections": [
                  {"id": 10, "name": "GRGP"},
                  {"id": 11, "name": "GRCharacter", "parentId": 10}
                ]
              }
            }
            """.trimIndent(),
        )
        val doc = decoded.document
        assertEquals("Old sketch", decoded.name)
        assertEquals(listOf(20L, 22L, 21L), doc.objects.map { it.id })

        val head = doc.gpObject(20L)!!
        assertEquals("Head", head.name)
        assertTrue(head.collapsed)
        assertFalse(head.visible)
        assertTrue(head.locked)
        assertEquals(11L, head.collectionId)
        assertEquals(listOf(2L, 1L), head.materialIds)
        assertEquals(listOf("Base", "Shade"), head.layers.map { it.name })
        assertTrue(head.layers[0].masks.isEmpty())

        val loose = doc.gpObject(22L)!!
        assertEquals("Loose", loose.name)
        assertFalse(loose.visible)
        assertTrue(loose.locked)
        assertEquals(10L, loose.collectionId)
        assertEquals(listOf(3L), loose.materialIds)
        val looseLayer = loose.layers.single()
        // Layer flags live on the object now; the layer itself resets to defaults.
        assertTrue(looseLayer.visible)
        assertFalse(looseLayer.locked)
        assertEquals(0.4f, looseLayer.opacity)
        assertEquals(1, looseLayer.masks.size)
        assertEquals(true, looseLayer.masks.single().invert)

        val empty = doc.gpObject(21L)!!
        assertEquals("Empty", empty.name)
        assertTrue(empty.layers.isEmpty())
        assertEquals(listOf(4L), empty.materialIds)

        // Migrated documents round-trip through the new object-first format.
        val again = ProjectCodec.decode(ProjectCodec.encode(ProjectFile("Old sketch", 1L, doc)))
        assertEquals(doc, again.document)
    }

    @Test
    fun minimalFileUsesDefaults() {
        val decoded = ProjectCodec.decode(
            "{\"format\":\"cosmos-project\",\"version\":1,\"document\":{}}",
        )
        assertEquals("Untitled", decoded.name)
        assertEquals(0L, decoded.savedAt)
        assertEquals(Document(), decoded.document)
    }

    @Test
    fun missingOptionalFieldsAndUnknownEnumsAreTolerated() {
        val decoded = ProjectCodec.decode(
            """
            {
              "format": "cosmos-project",
              "version": 1,
              "document": {
                "futureKey": true,
                "layers": [
                  {"id": 5, "name": "Only name", "blendMode": "FUTURE_MODE"}
                ],
                "materials": [
                  {"id": 9, "name": "Only material", "lineType": "FUTURE_LINE"}
                ]
              }
            }
            """.trimIndent(),
        )
        val layer = decoded.document.layers.single()
        assertEquals(5L, layer.id)
        assertEquals("Only name", layer.name)
        assertEquals(LayerBlendMode.NORMAL, layer.blendMode)
        val material = decoded.document.materials.single()
        assertEquals(LineType.LINE, material.lineType)
        assertEquals("Only material", material.name)
        assertEquals(emptyList(), decoded.document.collections)
    }

    @Test
    fun embeddedCurveAndSettingsSurvive() {
        val original = Document(
            objects = listOf(
                GpObject(
                    id = 1L,
                    name = "Group 1",
                    layers = listOf(
                        Layer(
                            id = 1L,
                            name = "Curve",
                            strokes = listOf(
                                Stroke(
                                    id = 1L,
                                    points = listOf(
                                        StrokePoint(Vec3(-0.5f, 0.25f, 0f)),
                                        StrokePoint(Vec3(12.75f, -8.5f, 0f)),
                                    ),
                                    closed = true,
                                    curve = CurveData(
                                        kind = CurveKind.POLY,
                                        points = listOf(
                                            CurvePoint(Vec2(-0.5f, 0.25f)),
                                            CurvePoint(Vec2(12.75f, -8.5f)),
                                        ),
                                        cyclic = true,
                                    ),
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val decoded = ProjectCodec.decode(
            ProjectCodec.encode(ProjectFile("Curves", 42L, original)),
        )
        assertEquals(original, decoded.document)
    }

    @Test
    fun rejectsWrongFormatAndBrokenJson() {
        assertFailsWith<IllegalArgumentException> {
            ProjectCodec.decode("{\"format\":\"something-else\",\"version\":1}")
        }
        assertFailsWith<IllegalArgumentException> {
            ProjectCodec.decode("{\"format\":\"cosmos-project\",\"document\":")
        }
        assertFailsWith<IllegalArgumentException> {
            ProjectCodec.decode("{\"format\":\"cosmos-project\",\"version\":99,\"document\":{}}")
        }
    }

    @Test
    fun encodeDoesNotAliasDocumentState() {
        val a = ProjectFile("A", 1L, Document())
        val b = ProjectCodec.decode(ProjectCodec.encode(a))
        assertNotEquals("B", b.name)
        assertEquals("A", b.name)
    }
}
