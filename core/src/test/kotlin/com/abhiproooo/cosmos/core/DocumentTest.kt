package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals

class DocumentTest {

    @Test
    fun `withoutStroke hides only the requested stroke`() {
        val first = Stroke(id = 1L, points = listOf(StrokePoint(Vec3(0f, 0f, 0f))))
        val second = Stroke(id = 2L, points = listOf(StrokePoint(Vec3(10f, 0f, 0f))))
        val document = Document(
            objects = listOf(
                GpObject(
                    id = 1L,
                    name = "Group 1",
                    layers = listOf(Layer(id = 1L, name = "Layer 1", strokes = listOf(first, second))),
                ),
            ),
        )

        val hidden = document.withoutStroke(1L)

        assertEquals(listOf(2L), hidden.layers[0].strokes.map { it.id })
        assertEquals(listOf(1L, 2L), document.layers[0].strokes.map { it.id })
    }
}
