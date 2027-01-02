package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MirrorModifierTest {

    private fun stroke(id: Long, x: Float): Stroke = Stroke(
        id = id,
        points = listOf(
            StrokePoint(Vec3(x, 4f, 0f)),
            StrokePoint(Vec3(x + 2f, 8f, 0f)),
        ),
    )

    private fun document(mirror: Boolean, axisX: Float = 10f): Document = Document(
        objects = listOf(
            GpObject(
                id = 1L,
                name = "Head",
                location = Vec2(axisX, 0f),
                mirror = mirror,
                layers = listOf(
                    Layer(id = 7L, name = "Line", strokes = listOf(stroke(11L, 14f))),
                ),
            ),
        ),
    )

    @Test
    fun `live document adds stable reflected display copy`() {
        val live = MirrorModifier.liveDocument(document(mirror = true))
        val layer = live.objects.single().layers.single()
        assertEquals(2, layer.strokes.size)

        val source = layer.strokes.first { it.id == 11L }
        val mirrored = layer.strokes.first { it.id == MirrorModifier.liveMirrorId(11L) }
        assertEquals(14f, source.points.first().position.x)
        assertEquals(6f, mirrored.points.first().position.x)
        assertEquals(4f, mirrored.points.first().position.y)
    }

    @Test
    fun `live reflection follows source edits`() {
        val edited = document(mirror = true).editDrawing(7L, frame = 1) { strokes ->
            strokes.map { it.copy(points = listOf(
                StrokePoint(Vec3(20f, 4f, 0f)),
                StrokePoint(Vec3(22f, 8f, 0f)),
            )) }
        }

        val live = MirrorModifier.liveDocument(edited)
        val mirrored = live.objects.single().layers.single().strokes
            .first { MirrorModifier.isLiveMirrorId(it.id) }

        assertEquals(0f, mirrored.points.first().position.x)
        assertEquals(-2f, mirrored.points.last().position.x)
    }

    @Test
    fun `apply bakes real copies and clears modifier`() {
        var nextId = 100L
        val applied = MirrorModifier.apply(document(mirror = true)) { nextId++ }
        val obj = applied.objects.single()
        assertFalse(obj.mirror)

        val layer = obj.layers.single()
        assertEquals(listOf(11L, 100L), layer.strokes.map { it.id })
        val copy = layer.strokes.single { it.id == 100L }
        assertEquals(6f, copy.points.first().position.x)
        assertTrue(copy.id > 0L)
        assertNotNull(applied.objects.single().layers.single().strokes.firstOrNull { it.id == 11L })
    }

    @Test
    fun `apply without mirror is a no-op`() {
        val source = document(mirror = false)
        var calls = 0
        val applied = MirrorModifier.apply(source) { calls++; 999L }
        assertEquals(source, applied)
        assertEquals(0, calls)
    }
}
