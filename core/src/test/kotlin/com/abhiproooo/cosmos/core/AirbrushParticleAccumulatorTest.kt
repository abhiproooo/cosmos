package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AirbrushParticleAccumulatorTest {

    @Test
    fun `fractional particles carry across events`() {
        val acc = AirbrushParticleAccumulator()
        // 30 particles/s over 1/60 s = 0.5 particle per event.
        assertEquals(0, acc.emit(30f, 1f / 60f))
        assertEquals(0.5f, acc.remainder, 1e-4f)
        assertEquals(1, acc.emit(30f, 1f / 60f))
        assertEquals(0f, acc.remainder, 1e-4f)
        assertEquals(0, acc.emit(30f, 1f / 60f))
        assertEquals(1, acc.emit(30f, 1f / 60f))
    }

    @Test
    fun `emitted count matches flow over time`() {
        val acc = AirbrushParticleAccumulator()
        var total = 0
        repeat(60) { total += acc.emit(20f, 1f / 60f) }
        assertEquals(20, total)
    }

    @Test
    fun `reset clears the carried remainder for a new stroke`() {
        val acc = AirbrushParticleAccumulator()
        assertEquals(0, acc.emit(10f, 0.05f))
        assertTrue(acc.remainder > 0f)
        acc.reset()
        assertEquals(0f, acc.remainder)
        // Fresh stroke must not inherit the old half particle.
        assertEquals(0, acc.emit(10f, 0.05f))
    }

    @Test
    fun `non-positive input emits nothing`() {
        val acc = AirbrushParticleAccumulator()
        assertEquals(0, acc.emit(0f, 1f))
        assertEquals(0, acc.emit(30f, 0f))
        assertEquals(0, acc.emit(-5f, 1f))
        assertEquals(0, acc.emit(30f, -1f))
        assertEquals(0f, acc.remainder)
    }
}
