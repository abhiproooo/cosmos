package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals

class MultiFingerTapGestureDetectorTest {

    private fun tap(
        fingers: Int,
        durationMs: Long = 80L,
        movement: Float = 2f,
        detector: MultiFingerTapGestureDetector = MultiFingerTapGestureDetector(),
    ): MultiFingerTapGestureDetector.Gesture {
        val t0 = 1_000L
        for (id in 0 until fingers) {
            detector.onPointerDown(id, id * 50f, 100f, t0 + id * 5L)
        }
        if (movement > 0f) {
            for (id in 0 until fingers) {
                detector.onPointerMove(id, id * 50f + movement, 100f + movement)
            }
        }
        var result = MultiFingerTapGestureDetector.Gesture.NONE
        for (id in 0 until fingers) {
            result = detector.onPointerUp(id, t0 + durationMs + id * 5L)
        }
        return result
    }

    @Test
    fun `two finger quick tap undoes`() {
        assertEquals(MultiFingerTapGestureDetector.Gesture.UNDO, tap(2))
    }

    @Test
    fun `three finger quick tap redoes`() {
        assertEquals(MultiFingerTapGestureDetector.Gesture.REDO, tap(3))
    }

    @Test
    fun `one finger tap is ignored`() {
        assertEquals(MultiFingerTapGestureDetector.Gesture.NONE, tap(1))
    }

    @Test
    fun `four finger tap is ignored`() {
        assertEquals(MultiFingerTapGestureDetector.Gesture.NONE, tap(4))
    }

    @Test
    fun `slow multi finger press is ignored`() {
        assertEquals(
            MultiFingerTapGestureDetector.Gesture.NONE,
            tap(2, durationMs = 700L),
        )
        assertEquals(
            MultiFingerTapGestureDetector.Gesture.NONE,
            tap(3, durationMs = 700L),
        )
    }

    @Test
    fun `moving fingers beyond slop is ignored even if they return`() {
        val detector = MultiFingerTapGestureDetector()
        val t0 = 2_000L
        detector.onPointerDown(0, 0f, 0f, t0)
        detector.onPointerDown(1, 100f, 0f, t0 + 5)
        detector.onPointerMove(0, 40f, 0f)
        detector.onPointerMove(1, 140f, 0f)
        detector.onPointerMove(0, 0f, 0f)
        detector.onPointerMove(1, 100f, 0f)
        detector.onPointerUp(0, t0 + 100)
        assertEquals(
            MultiFingerTapGestureDetector.Gesture.NONE,
            detector.onPointerUp(1, t0 + 105),
        )
    }

    @Test
    fun `small movement within slop still counts`() {
        assertEquals(
            MultiFingerTapGestureDetector.Gesture.UNDO,
            tap(2, movement = 8f),
        )
    }

    @Test
    fun `pinch movement invalidates gesture`() {
        val detector = MultiFingerTapGestureDetector()
        val t0 = 3_000L
        detector.onPointerDown(0, 100f, 100f, t0)
        detector.onPointerDown(1, 200f, 100f, t0 + 5)
        // Fingers move toward each other by more than the tap slop.
        detector.onPointerMove(0, 130f, 100f)
        detector.onPointerMove(1, 170f, 100f)
        detector.onPointerUp(0, t0 + 120)
        assertEquals(
            MultiFingerTapGestureDetector.Gesture.NONE,
            detector.onPointerUp(1, t0 + 125),
        )
    }

    @Test
    fun `pan movement invalidates gesture`() {
        val detector = MultiFingerTapGestureDetector()
        val t0 = 4_000L
        detector.onPointerDown(0, 10f, 10f, t0)
        detector.onPointerDown(1, 90f, 10f, t0 + 5)
        detector.onPointerMove(0, 50f, 60f)
        detector.onPointerMove(1, 130f, 60f)
        detector.onPointerUp(0, t0 + 100)
        assertEquals(
            MultiFingerTapGestureDetector.Gesture.NONE,
            detector.onPointerUp(1, t0 + 105),
        )
    }

    @Test
    fun `cancelled palm pointer invalidates gesture`() {
        val detector = MultiFingerTapGestureDetector()
        val t0 = 5_000L
        detector.onPointerDown(0, 0f, 0f, t0)
        detector.onPointerDown(1, 80f, 0f, t0 + 5)
        detector.onPointerDown(2, 160f, 0f, t0 + 10)
        detector.cancel(1)
        detector.onPointerUp(0, t0 + 80)
        assertEquals(
            MultiFingerTapGestureDetector.Gesture.NONE,
            detector.onPointerUp(2, t0 + 85),
        )
    }

    @Test
    fun `detector resets after ignored gesture and accepts next tap`() {
        assertEquals(MultiFingerTapGestureDetector.Gesture.NONE, tap(4))
        assertEquals(MultiFingerTapGestureDetector.Gesture.UNDO, tap(2))
    }

    @Test
    fun `non sequential pointer ids are supported`() {
        val detector = MultiFingerTapGestureDetector()
        val t0 = 6_000L
        detector.onPointerDown(11, 0f, 0f, t0)
        detector.onPointerDown(27, 100f, 0f, t0 + 5)
        detector.onPointerUp(11, t0 + 90)
        assertEquals(
            MultiFingerTapGestureDetector.Gesture.UNDO,
            detector.onPointerUp(27, t0 + 95),
        )
    }
}
