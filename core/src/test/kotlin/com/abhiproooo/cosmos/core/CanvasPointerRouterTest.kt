package com.abhiproooo.cosmos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CanvasPointerRouterTest {

    private fun pointer(
        id: Int,
        x: Float = 0f,
        y: Float = 0f,
        tool: CanvasPointerTool = CanvasPointerTool.FINGER,
    ) = CanvasPointer(id, x, y, tool)

    private fun event(
        action: CanvasPointerAction,
        pointers: List<CanvasPointer>,
        actionPointerId: Int? = pointers.firstOrNull()?.id,
        canceled: Boolean = false,
    ) = CanvasPointerEvent(action, pointers, actionPointerId, canceled)

    @Test
    fun `locked gesture move never updates tool`() {
        val router = CanvasPointerRouter()

        val down = router.route(
            event(CanvasPointerAction.DOWN, listOf(pointer(0, 10f, 10f))),
            stylusOnlyDrawing = false,
        )
        assertEquals(CanvasToolAction.BEGIN, down.tool)

        val second = router.route(
            event(
                CanvasPointerAction.POINTER_DOWN,
                listOf(pointer(0, 10f, 10f), pointer(1, 80f, 20f)),
                actionPointerId = 1,
            ),
            stylusOnlyDrawing = false,
        )
        assertEquals(CanvasToolAction.CANCEL, second.tool)
        assertEquals(CanvasGestureAction.BEGIN, second.gesture)
        assertTrue(second.gestureLocked)

        val move = router.route(
            event(
                CanvasPointerAction.MOVE,
                listOf(pointer(0, 12f, 11f), pointer(1, 84f, 22f)),
            ),
            stylusOnlyDrawing = false,
        )

        assertEquals(CanvasToolAction.NONE, move.tool)
        assertEquals(CanvasGestureAction.UPDATE, move.gesture)
        assertTrue(move.gestureLocked)
    }

    @Test
    fun `stylus only fingers navigate and never drive tool after pen lifts`() {
        val router = CanvasPointerRouter()

        val fingerDown = router.route(
            event(CanvasPointerAction.DOWN, listOf(pointer(0, 5f, 5f))),
            stylusOnlyDrawing = true,
        )
        assertEquals(CanvasToolAction.NONE, fingerDown.tool)
        assertEquals(CanvasGestureAction.BEGIN, fingerDown.gesture)

        val penDown = router.route(
            event(
                CanvasPointerAction.POINTER_DOWN,
                listOf(
                    pointer(0, 5f, 5f),
                    pointer(1, 40f, 40f, CanvasPointerTool.STYLUS),
                ),
                actionPointerId = 1,
            ),
            stylusOnlyDrawing = true,
        )
        assertEquals(CanvasToolAction.BEGIN, penDown.tool)
        assertEquals(1, penDown.toolPointerId)

        val palmDown = router.route(
            event(
                CanvasPointerAction.POINTER_DOWN,
                listOf(
                    pointer(0, 5f, 5f),
                    pointer(1, 40f, 40f, CanvasPointerTool.STYLUS),
                    pointer(2, 90f, 90f),
                ),
                actionPointerId = 2,
            ),
            stylusOnlyDrawing = true,
        )
        assertEquals(CanvasToolAction.NONE, palmDown.tool)
        assertTrue(palmDown.ignore)

        val palmMove = router.route(
            event(
                CanvasPointerAction.MOVE,
                listOf(
                    pointer(0, 8f, 6f),
                    pointer(2, 94f, 91f),
                    pointer(1, 41f, 41f, CanvasPointerTool.STYLUS),
                ),
            ),
            stylusOnlyDrawing = true,
        )
        // The pen owns this move; palm movement is not routed as a tool.
        assertEquals(CanvasToolAction.UPDATE, palmMove.tool)
        assertEquals(1, palmMove.toolPointerId)

        val penUp = router.route(
            event(
                CanvasPointerAction.POINTER_UP,
                listOf(
                    pointer(0, 8f, 6f),
                    pointer(2, 94f, 91f),
                    pointer(1, 41f, 41f, CanvasPointerTool.STYLUS),
                ),
                actionPointerId = 1,
            ),
            stylusOnlyDrawing = true,
        )
        assertEquals(CanvasToolAction.COMMIT, penUp.tool)
        assertEquals(CanvasGestureAction.BEGIN, penUp.gesture)

        val fingerMoveAfterPen = router.route(
            event(
                CanvasPointerAction.MOVE,
                listOf(pointer(0, 20f, 12f), pointer(2, 100f, 95f)),
            ),
            stylusOnlyDrawing = true,
        )
        assertEquals(CanvasToolAction.NONE, fingerMoveAfterPen.tool)
        assertEquals(CanvasGestureAction.UPDATE, fingerMoveAfterPen.gesture)

        val fingerUp = router.route(
            event(
                CanvasPointerAction.POINTER_UP,
                listOf(pointer(0, 20f, 12f), pointer(2, 100f, 95f)),
                actionPointerId = 0,
            ),
            stylusOnlyDrawing = true,
        )
        // One palm/finger remains, so navigation continues without a tool.
        assertEquals(CanvasToolAction.NONE, fingerUp.tool)
        assertEquals(CanvasGestureAction.BEGIN, fingerUp.gesture)
    }

    @Test
    fun `pen landing after palm resets anchor to pen position`() {
        val router = CanvasPointerRouter()
        router.route(
            event(CanvasPointerAction.DOWN, listOf(pointer(0, 100f, 100f))),
            stylusOnlyDrawing = true,
        )

        val pen = router.route(
            event(
                CanvasPointerAction.POINTER_DOWN,
                listOf(
                    pointer(0, 100f, 100f),
                    pointer(7, 33f, 44f, CanvasPointerTool.STYLUS),
                ),
                actionPointerId = 7,
            ),
            stylusOnlyDrawing = true,
        )

        assertEquals(CanvasToolAction.BEGIN, pen.tool)
        assertTrue(pen.resetAnchor)
        assertEquals(33f, pen.toolX)
        assertEquals(44f, pen.toolY)
        assertEquals(7, pen.toolPointerId)
    }

    @Test
    fun `eraser-end is temporary eraser tool and ownership clears on lift`() {
        val router = CanvasPointerRouter()

        val down = router.route(
            event(
                CanvasPointerAction.DOWN,
                listOf(pointer(3, 20f, 30f, CanvasPointerTool.ERASER)),
            ),
            stylusOnlyDrawing = false,
        )
        assertEquals(CanvasToolAction.BEGIN, down.tool)
        assertTrue(down.temporaryEraser)
        assertEquals(3, down.toolPointerId)

        val move = router.route(
            event(
                CanvasPointerAction.MOVE,
                listOf(pointer(3, 24f, 36f, CanvasPointerTool.ERASER)),
            ),
            stylusOnlyDrawing = false,
        )
        assertEquals(CanvasToolAction.UPDATE, move.tool)
        assertTrue(move.temporaryEraser)

        val up = router.route(
            event(
                CanvasPointerAction.UP,
                listOf(pointer(3, 24f, 36f, CanvasPointerTool.ERASER)),
                actionPointerId = 3,
            ),
            stylusOnlyDrawing = false,
        )
        assertEquals(CanvasToolAction.COMMIT, up.tool)
        assertTrue(up.temporaryEraser)
        assertNull(router.toolPointerId)
        assertNull(router.eraserPointerId)
        assertNull(router.penLikePointerId)
    }

    @Test
    fun `cancelled pen pointer does not commit`() {
        val router = CanvasPointerRouter()
        router.route(
            event(
                CanvasPointerAction.DOWN,
                listOf(pointer(4, 10f, 10f, CanvasPointerTool.STYLUS)),
            ),
            stylusOnlyDrawing = true,
        )

        val cancelledUp = router.route(
            event(
                CanvasPointerAction.POINTER_UP,
                listOf(pointer(4, 12f, 12f, CanvasPointerTool.STYLUS)),
                actionPointerId = 4,
                canceled = true,
            ),
            stylusOnlyDrawing = true,
        )

        assertEquals(CanvasToolAction.CANCEL, cancelledUp.tool)
        assertFalse(cancelledUp.temporaryEraser)
        assertNull(router.toolPointerId)

        router.route(
            event(
                CanvasPointerAction.DOWN,
                listOf(pointer(5, 1f, 2f, CanvasPointerTool.STYLUS)),
            ),
            stylusOnlyDrawing = true,
        )
        val cancel = router.route(
            event(CanvasPointerAction.CANCEL, emptyList(), canceled = true),
            stylusOnlyDrawing = true,
        )
        assertEquals(CanvasToolAction.CANCEL, cancel.tool)
    }

    @Test
    fun `finger taps pass through router guard and tap detector in view order`() {
        for (stylusOnly in listOf(false, true)) {
            for (fingerCount in listOf(2, 3)) {
                val router = CanvasPointerRouter()
                val detector = MultiFingerTapGestureDetector()
                val t0 = 10_000L

                fun feed(event: CanvasPointerEvent, time: Long): MultiFingerTapGestureDetector.Gesture {
                    // CanvasView feeds the tap detector before routing, but its
                    // pen guard reads router state from the previous event.
                    if (router.penLikePointerId != null &&
                        event.action != CanvasPointerAction.CANCEL
                    ) {
                        return MultiFingerTapGestureDetector.Gesture.NONE
                    }
                    return when (event.action) {
                        CanvasPointerAction.DOWN, CanvasPointerAction.POINTER_DOWN -> {
                            val p = event.pointers.first { it.id == event.actionPointerId }
                            detector.onPointerDown(p.id, p.x, p.y, time)
                            MultiFingerTapGestureDetector.Gesture.NONE
                        }
                        CanvasPointerAction.MOVE -> {
                            event.pointers.forEach { detector.onPointerMove(it.id, it.x, it.y) }
                            MultiFingerTapGestureDetector.Gesture.NONE
                        }
                        CanvasPointerAction.UP, CanvasPointerAction.POINTER_UP ->
                            detector.onPointerUp(event.actionPointerId!!, time)
                        CanvasPointerAction.CANCEL -> {
                            detector.cancel()
                            MultiFingerTapGestureDetector.Gesture.NONE
                        }
                    }
                }

                val downPointers = (0 until fingerCount).map {
                    pointer(it, 10f + it * 40f, 20f)
                }

                var event = event(CanvasPointerAction.DOWN, listOf(downPointers.first()))
                assertEquals(MultiFingerTapGestureDetector.Gesture.NONE, feed(event, t0))
                router.route(event, stylusOnly)
                assertNull(router.penLikePointerId)

                for (i in 1 until fingerCount) {
                    event = event(
                        CanvasPointerAction.POINTER_DOWN,
                        downPointers.take(i + 1),
                        actionPointerId = i,
                    )
                    assertEquals(MultiFingerTapGestureDetector.Gesture.NONE, feed(event, t0 + i * 10L))
                    router.route(event, stylusOnly)
                    assertNull(router.penLikePointerId)
                }

                event = event(
                    CanvasPointerAction.MOVE,
                    downPointers.map { it.copy(x = it.x + 2f, y = it.y + 1f) },
                )
                assertEquals(MultiFingerTapGestureDetector.Gesture.NONE, feed(event, t0 + 80L))
                router.route(event, stylusOnly)

                var result = MultiFingerTapGestureDetector.Gesture.NONE
                for (i in 0 until fingerCount - 1) {
                    event = event(
                        CanvasPointerAction.POINTER_UP,
                        downPointers,
                        actionPointerId = i,
                    )
                    result = feed(event, t0 + 120L + i * 5L)
                    router.route(event, stylusOnly)
                    assertEquals(MultiFingerTapGestureDetector.Gesture.NONE, result)
                }

                event = event(
                    CanvasPointerAction.UP,
                    downPointers,
                    actionPointerId = fingerCount - 1,
                )
                result = feed(event, t0 + 160L)

                val expected = if (fingerCount == 2) {
                    MultiFingerTapGestureDetector.Gesture.UNDO
                } else {
                    MultiFingerTapGestureDetector.Gesture.REDO
                }
                assertEquals(expected, result, "stylusOnly=$stylusOnly fingers=$fingerCount")
            }
        }
    }

    @Test
    fun `palm first then pen commit keeps pen id and position when pen lifts first`() {
        val router = CanvasPointerRouter()

        val palmDown = router.route(
            event(CanvasPointerAction.DOWN, listOf(pointer(0, 120f, 140f))),
            stylusOnlyDrawing = true,
        )
        assertEquals(CanvasToolAction.NONE, palmDown.tool)

        val penDown = router.route(
            event(
                CanvasPointerAction.POINTER_DOWN,
                listOf(
                    pointer(0, 120f, 140f),
                    pointer(9, 42f, 24f, CanvasPointerTool.STYLUS),
                ),
                actionPointerId = 9,
            ),
            stylusOnlyDrawing = true,
        )
        assertEquals(CanvasToolAction.BEGIN, penDown.tool)
        assertEquals(9, penDown.toolPointerId)

        // The pen lifts before the palm/finger. The router clears its own active
        // id after building the decision, but the COMMIT decision must retain
        // the pen id/coordinates for CanvasView.endTool(...).
        val penUp = router.route(
            event(
                CanvasPointerAction.POINTER_UP,
                listOf(
                    pointer(0, 120f, 140f),
                    pointer(9, 44f, 26f, CanvasPointerTool.STYLUS),
                ),
                actionPointerId = 9,
            ),
            stylusOnlyDrawing = true,
        )

        assertEquals(CanvasToolAction.COMMIT, penUp.tool)
        assertEquals(9, penUp.toolPointerId)
        assertEquals(44f, penUp.toolX)
        assertEquals(26f, penUp.toolY)
        assertNull(router.toolPointerId)

        val palmMove = router.route(
            event(
                CanvasPointerAction.MOVE,
                listOf(pointer(0, 128f, 146f)),
            ),
            stylusOnlyDrawing = true,
        )
        assertEquals(CanvasToolAction.NONE, palmMove.tool)
        assertEquals(CanvasGestureAction.UPDATE, palmMove.gesture)
    }
}
