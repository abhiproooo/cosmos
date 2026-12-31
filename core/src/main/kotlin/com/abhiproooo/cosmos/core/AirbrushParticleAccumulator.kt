package com.abhiproooo.cosmos.core

import kotlin.math.floor

/**
 * Carries fractional airbrush particles from one input event to the next.
 *
 * Airbrush flow is particles per second. A frame or motion event usually spans
 * less than one particle interval, so converting `flow * seconds` to an integer
 * on every event would drop the remainder and leave a low-flow spray empty.
 * Keeping the remainder on the accumulator makes the emitted count match the
 * flow over time; [reset] clears it when a new spray stroke begins.
 */
class AirbrushParticleAccumulator {
    /** Unspent fractional particles, always in `[0, 1)`. */
    var remainder: Float = 0f
        private set

    fun reset() {
        remainder = 0f
    }

    /**
     * Adds `flowPerSecond * elapsedSeconds` particles and returns the whole
     * particles due now, keeping the fraction for the next call.
     */
    fun emit(flowPerSecond: Float, elapsedSeconds: Float): Int {
        val flow = flowPerSecond.coerceAtLeast(0f)
        val seconds = elapsedSeconds.coerceAtLeast(0f)
        if (flow <= 0f || seconds <= 0f) return 0
        val total = remainder + flow * seconds
        if (!total.isFinite()) return 0
        // The tiny bias absorbs float error at exact particle boundaries
        // (for example 30 particles/s over 1/30 s).
        val count = floor(total + 1e-6f).toInt().coerceAtLeast(0)
        remainder = (total - count).coerceIn(0f, 1f)
        return count
    }
}
