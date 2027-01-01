package com.abhiproooo.cosmos.core

import kotlin.math.hypot

/**
 * Detects quick, nearly stationary two- and three-finger taps.
 *
 * The detector is intentionally independent of Android's `MotionEvent` so the
 * timing, movement and pointer-count rules can be unit tested. The app feeds
 * one call per pointer down/move/up. A gesture is accepted only when:
 *
 * - exactly two or three pointers participated,
 * - every pointer was lifted before the timeout measured from the first down,
 * - no pointer moved more than [maxMovementPx] from its starting position, and
 * - no pointer was cancelled (for example by palm rejection).
 *
 * Pinches and pans move the pointers enough to invalidate the gesture; a fourth
 * finger also invalidates it. The detector resets after every accepted gesture,
 * timeout/invalidation is observed at lift time, or explicit [cancel].
 */
class MultiFingerTapGestureDetector(
    private val maxDurationMs: Long = DEFAULT_MAX_DURATION_MS,
    private val maxMovementPx: Float = DEFAULT_MAX_MOVEMENT_PX,
) {
    enum class Gesture { NONE, UNDO, REDO }

    private class PointerStart(val x: Float, val y: Float)

    private val starts = HashMap<Int, PointerStart>()
    private val lifted = HashSet<Int>()
    private var startTimeMs = 0L
    private var maxPointerCount = 0
    private var maxMovement = 0f
    private var invalid = false
    private var active = false

    /** Starts tracking a newly pressed pointer. */
    fun onPointerDown(id: Int, x: Float, y: Float, timeMs: Long) {
        if (!active || starts.isEmpty()) {
            reset()
            active = true
            startTimeMs = timeMs
        }
        starts[id] = PointerStart(x, y)
        maxPointerCount = maxOf(maxPointerCount, starts.size)
    }

    /** Updates the movement of one pointer. */
    fun onPointerMove(id: Int, x: Float, y: Float) {
        val start = starts[id] ?: return
        val distance = hypot(x - start.x, y - start.y)
        if (distance > maxMovement) maxMovement = distance
        if (distance > maxMovementPx) invalid = true
    }

    /**
     * Records a pointer lift and returns [Gesture.UNDO] or [Gesture.REDO] when
     * this was the final lift of a valid multi-finger tap.
     */
    fun onPointerUp(id: Int, timeMs: Long): Gesture {
        if (!active || !starts.containsKey(id)) return Gesture.NONE
        lifted.add(id)

        if (lifted.size < starts.size) return Gesture.NONE

        val duration = timeMs - startTimeMs
        val gesture = when {
            invalid -> Gesture.NONE
            maxPointerCount == 2 -> Gesture.UNDO
            maxPointerCount == 3 -> Gesture.REDO
            else -> Gesture.NONE
        }.takeIf {
            it != Gesture.NONE &&
                duration in 0..maxDurationMs &&
                maxMovement <= maxMovementPx
        } ?: Gesture.NONE

        reset()
        return gesture
    }

    /** Cancels the whole gesture or one rejected pointer. */
    fun cancel(pointerId: Int? = null) {
        if (pointerId == null) {
            reset()
            return
        }
        if (starts.containsKey(pointerId)) {
            invalid = true
            lifted.add(pointerId)
            // A cancelled palm pointer should not leave the detector waiting
            // for a normal UP that Android may never deliver.
            if (lifted.size >= starts.size) reset()
        }
    }

    /** Clears all tracked pointer state. */
    fun reset() {
        starts.clear()
        lifted.clear()
        startTimeMs = 0L
        maxPointerCount = 0
        maxMovement = 0f
        invalid = false
        active = false
    }

    private companion object {
        const val DEFAULT_MAX_DURATION_MS = 450L
        const val DEFAULT_MAX_MOVEMENT_PX = 28f
    }
}
