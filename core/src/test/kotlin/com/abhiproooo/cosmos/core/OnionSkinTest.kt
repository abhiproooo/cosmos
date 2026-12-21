package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OnionSkinTest {

    private fun layer(vararg frames: Int): Layer = Layer(
        id = 1L,
        name = "L",
        drawings = frames.map { DrawingKey(it, emptyList()) },
    )

    @Test
    fun `shown key gets previous and next ghosts`() {
        val skins = layer(1, 5, 9).onionSkins(5, before = 1, after = 1)
        assertEquals(listOf(-1, 1), skins.map { it.offset })
        assertEquals(listOf(1, 9), skins.map { it.key.frame })
    }

    @Test
    fun `held key still ghosts its neighbours`() {
        // Frame 7 shows key 5, so the next key is still 9.
        val skins = layer(1, 5, 9).onionSkins(7, before = 1, after = 1)
        assertEquals(listOf(1, 9), skins.map { it.key.frame })
        assertEquals(listOf(-1, 1), skins.map { it.offset })
    }

    @Test
    fun `furthest ghosts come first and are clamped to existing keys`() {
        val skins = layer(1, 5, 9).onionSkins(9, before = 4, after = 4)
        assertEquals(listOf(1, 5), skins.map { it.key.frame })
        assertEquals(listOf(-2, -1), skins.map { it.offset })
    }

    @Test
    fun `zero counts and keyless layers have no ghosts`() {
        assertTrue(layer(1, 5).onionSkins(1, before = 0, after = 0).isEmpty())
        assertTrue(Layer(id = 2L, name = "empty").onionSkins(1, before = 1, after = 1).isEmpty())
    }

    @Test
    fun `shown key is never ghosted`() {
        val skins = layer(1, 5, 9).onionSkins(5, before = 8, after = 8)
        assertTrue(skins.none { it.key.frame == 5 })
        assertEquals(2, skins.size)
    }
}
