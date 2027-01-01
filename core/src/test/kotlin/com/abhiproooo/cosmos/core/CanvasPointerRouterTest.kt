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
}
