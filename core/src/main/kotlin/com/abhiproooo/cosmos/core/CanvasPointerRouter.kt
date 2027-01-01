package com.abhiproooo.cosmos.core

/** Pointer tool class, independent of Android's MotionEvent constants. */
enum class CanvasPointerTool {
    FINGER,
    STYLUS,
    ERASER,
    MOUSE,
    UNKNOWN,
}

/** Touch action after Android action masking. */
enum class CanvasPointerAction {
    DOWN,
    POINTER_DOWN,
    MOVE,
    POINTER_UP,
    UP,
    CANCEL,
}

data class CanvasPointer(
    val id: Int,
    val x: Float,
    val y: Float,
    val tool: CanvasPointerTool,
)

data class CanvasPointerEvent(
    val action: CanvasPointerAction,
    val pointers: List<CanvasPointer>,
    val actionPointerId: Int? = null,
    val canceled: Boolean = false,
)

enum class CanvasToolAction {
    NONE,
    BEGIN,
    UPDATE,
    COMMIT,
    CANCEL,
}

enum class CanvasGestureAction {
    NONE,
    BEGIN,
    UPDATE,
    END,
    CANCEL,
}

/**
 * Pure ownership state for canvas pointers.
 *
 * The view executes the returned [CanvasPointerDecision] (starting a stroke,
 * panning, cancelling an interaction); this class never touches Android or the
 * document. Keeping the state machine here makes palm rejection, Stylus Only
 * navigation, temporary eraser-end input and gesture locking unit-testable.
 */
class CanvasPointerRouter {

    var stylusOnly: Boolean = false

    var toolPointerId: Int? = null
        private set

    /** Stylus or eraser-end pointer currently driving a tool. */
    var penLikePointerId: Int? = null
        private set

    var eraserPointerId: Int? = null
        private set

    var gestureLocked: Boolean = false
        private set

    var gesturing: Boolean = false
        private set

    private val activePointers = LinkedHashMap<Int, CanvasPointer>()
    private val fingerIds = LinkedHashSet<Int>()

    fun reset() {
        activePointers.clear()
        fingerIds.clear()
        clearToolIds()
        gestureLocked = false
        gesturing = false
    }

    fun route(
        event: CanvasPointerEvent,
        stylusOnlyDrawing: Boolean = stylusOnly,
    ): CanvasPointerDecision {
        stylusOnly = stylusOnlyDrawing
        val decision = MutableDecision()

        when (event.action) {
            CanvasPointerAction.DOWN -> handleDown(event, decision)
            CanvasPointerAction.POINTER_DOWN -> handlePointerDown(event, decision)
            CanvasPointerAction.MOVE -> handleMove(event, decision)
            CanvasPointerAction.POINTER_UP -> handleUp(event, decision, final = false)
            CanvasPointerAction.UP -> handleUp(event, decision, final = true)
            CanvasPointerAction.CANCEL -> handleCancel(decision)
        }

        return decision.build(gestureLocked, gesturing)
    }

    private fun handleDown(event: CanvasPointerEvent, decision: MutableDecision) {
        val pointer = event.actionPointer() ?: return
        remember(pointer)

        when (pointer.tool) {
            CanvasPointerTool.ERASER -> beginTool(decision, pointer, temporaryEraser = true)
            CanvasPointerTool.STYLUS -> beginTool(decision, pointer, temporaryEraser = false)
            else -> {
                fingerIds.add(pointer.id)
                if (stylusOnly) {
                    beginGesture(decision, locked = false)
                } else {
                    // In the default mode a finger directly drives the active tool.
                    beginTool(decision, pointer, temporaryEraser = false)
                }
            }
        }
    }

    private fun handlePointerDown(event: CanvasPointerEvent, decision: MutableDecision) {
        val pointer = event.actionPointer() ?: return
        remember(pointer)

        when (pointer.tool) {
            CanvasPointerTool.ERASER -> {
                // Eraser-end is a temporary tool for this contact. Cancel any
                // in-progress touch tool/gesture before taking over.
                decision.replaceExistingTool = toolPointerId != null
                if (toolPointerId != null) cancelTool(decision)
                if (gesturing || gestureLocked) {
                    decision.gesture = CanvasGestureAction.CANCEL
                    gesturing = false
                    gestureLocked = false
                }
                fingerIds.remove(pointer.id)
                beginTool(decision, pointer, temporaryEraser = true)
            }

            CanvasPointerTool.STYLUS -> {
                if (toolPointerId != null) {
                    // A second pen is not supported; do not let it redirect the
                    // active stroke.
                    decision.ignore = true
                    return
                }
                if (fingerIds.isNotEmpty()) {
                    // Pen landed after a palm/finger had already started navigation.
                    decision.gesture = CanvasGestureAction.CANCEL
                    gesturing = false
                    gestureLocked = false
                }
                beginTool(decision, pointer, temporaryEraser = false)
            }

            else -> {
                fingerIds.add(pointer.id)
                if (stylusOnly) {
                    if (toolPointerId != null) {
                        // Palm/finger around an active pen: tracked for later
                        // navigation, but never allowed to drive a tool now.
                        decision.ignore = true
                    } else {
                        beginGesture(decision, locked = fingerIds.size >= 2)
                    }
                } else {
                    // Ordinary multi-touch interrupts the first-finger tool and
                    // owns the gesture until the final pointer lifts.
                    if (toolPointerId != null) cancelTool(decision)
                    beginGesture(decision, locked = true)
                }
            }
        }
    }

    private fun handleMove(event: CanvasPointerEvent, decision: MutableDecision) {
        // A locked multi-touch gesture must never fall through to updateTool,
        // even if a stale tool id remains.
        if (gestureLocked) {
            decision.gesture = CanvasGestureAction.UPDATE
            return
        }

        val activeToolId = toolPointerId
        if (activeToolId != null && event.pointers.any { it.id == activeToolId }) {
            val pointer = event.pointers.first { it.id == activeToolId }
            decision.tool = CanvasToolAction.UPDATE
            decision.toolPointerId = activeToolId
            decision.toolX = pointer.x
            decision.toolY = pointer.y
            decision.temporaryEraser = eraserPointerId == activeToolId
            return
        }

        if (gesturing) {
            decision.gesture = CanvasGestureAction.UPDATE
            return
        }

        if (stylusOnly && fingerIds.isNotEmpty()) {
            gesturing = true
            decision.gesture = CanvasGestureAction.UPDATE
            return
        }

        decision.ignore = true
    }

    private fun handleUp(
        event: CanvasPointerEvent,
        decision: MutableDecision,
        final: Boolean,
    ) {
        val pointer = event.actionPointer()
        val id = pointer?.id ?: event.actionPointerId
        if (id != null) {
            activePointers.remove(id)
            fingerIds.remove(id)
        }

        val wasTool = id != null && id == toolPointerId
        if (wasTool) {
            decision.tool = if (event.canceled) CanvasToolAction.CANCEL else CanvasToolAction.COMMIT
            decision.toolPointerId = id
            decision.temporaryEraser = eraserPointerId == id
            pointer?.let {
                decision.toolX = it.x
                decision.toolY = it.y
            }
            clearToolIds()

            if (fingerIds.isNotEmpty() && stylusOnly) {
                // The pen lifted while fingers/palm remain down. Those fingers
                // own navigation now; they must not become tool pointers.
                gesturing = true
                gestureLocked = fingerIds.size >= 2
                decision.gesture = CanvasGestureAction.BEGIN
            } else if (fingerIds.isEmpty()) {
                gesturing = false
                gestureLocked = false
            } else if (gesturing) {
                decision.gesture = CanvasGestureAction.BEGIN
            }
            return
        }

        if (toolPointerId != null) {
            // A finger/palm lifted while the pen/eraser contact remains active.
            // Do not end or redirect the tool.
            decision.ignore = true
            return
        }

        if (fingerIds.isEmpty()) {
            if (gesturing || gestureLocked) decision.gesture = CanvasGestureAction.END
            gesturing = false
            gestureLocked = false
        } else {
            // Remaining fingers continue the gesture. Recentre on the remaining
            // pointers in the view layer.
            gesturing = true
            if (fingerIds.size >= 2) gestureLocked = true
            decision.gesture = CanvasGestureAction.BEGIN
        }

        if (final) {
            // ACTION_UP is the last pointer; ensure no stale ownership survives.
            clearToolIds()
            fingerIds.clear()
            gesturing = false
            gestureLocked = false
        }
    }

    private fun handleCancel(decision: MutableDecision) {
        if (toolPointerId != null) {
            decision.tool = CanvasToolAction.CANCEL
            decision.toolPointerId = toolPointerId
            decision.temporaryEraser = eraserPointerId != null
        }
        if (gesturing || gestureLocked) decision.gesture = CanvasGestureAction.CANCEL
        reset()
    }

    private fun beginTool(
        decision: MutableDecision,
        pointer: CanvasPointer,
        temporaryEraser: Boolean,
    ) {
        toolPointerId = pointer.id
        // A finger drives the active tool in default mode, but it is not a pen
        // pointer; otherwise the tap detector would ignore the second finger.
        penLikePointerId = if (
            pointer.tool == CanvasPointerTool.STYLUS ||
            pointer.tool == CanvasPointerTool.ERASER
        ) {
            pointer.id
        } else {
            null
        }
        eraserPointerId = if (temporaryEraser) pointer.id else null
        gesturing = false
        gestureLocked = false

        decision.tool = CanvasToolAction.BEGIN
        decision.toolPointerId = pointer.id
        decision.toolX = pointer.x
        decision.toolY = pointer.y
        decision.temporaryEraser = temporaryEraser
        decision.resetAnchor = true
    }

    private fun beginGesture(decision: MutableDecision, locked: Boolean) {
        gesturing = true
        gestureLocked = locked
        decision.gesture = CanvasGestureAction.BEGIN
    }

    private fun cancelTool(decision: MutableDecision) {
        decision.tool = CanvasToolAction.CANCEL
        decision.toolPointerId = toolPointerId
        decision.temporaryEraser = eraserPointerId != null
        clearToolIds()
    }

    private fun clearToolIds() {
        toolPointerId = null
        penLikePointerId = null
        eraserPointerId = null
    }

    private fun remember(pointer: CanvasPointer) {
        activePointers[pointer.id] = pointer
    }

    private fun CanvasPointerEvent.actionPointer(): CanvasPointer? {
        val targetId = actionPointerId
        return pointers.firstOrNull { it.id == targetId } ?: pointers.firstOrNull()
    }

    private class MutableDecision {
        var tool: CanvasToolAction = CanvasToolAction.NONE
        var toolPointerId: Int? = null
        var toolX: Float = 0f
        var toolY: Float = 0f
        var temporaryEraser: Boolean = false
        var gesture: CanvasGestureAction = CanvasGestureAction.NONE
        var resetAnchor: Boolean = false
        var ignore: Boolean = false
        var replaceExistingTool: Boolean = false

        fun build(
            gestureLocked: Boolean,
            gesturing: Boolean,
        ): CanvasPointerDecision = CanvasPointerDecision(
            tool = tool,
            toolPointerId = toolPointerId,
            toolX = toolX,
            toolY = toolY,
            temporaryEraser = temporaryEraser,
            gesture = gesture,
            gestureLocked = gestureLocked,
            gesturing = gesturing,
            resetAnchor = resetAnchor,
            ignore = ignore,
            replaceExistingTool = replaceExistingTool,
        )
    }
}

data class CanvasPointerDecision(
    val tool: CanvasToolAction = CanvasToolAction.NONE,
    val toolPointerId: Int? = null,
    val toolX: Float = 0f,
    val toolY: Float = 0f,
    val temporaryEraser: Boolean = false,
    val gesture: CanvasGestureAction = CanvasGestureAction.NONE,
    val gestureLocked: Boolean = false,
    val gesturing: Boolean = false,
    val resetAnchor: Boolean = false,
    val ignore: Boolean = false,
    val replaceExistingTool: Boolean = false,
)
