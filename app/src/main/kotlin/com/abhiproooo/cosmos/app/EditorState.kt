package com.abhiproooo.cosmos.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.abhiproooo.cosmos.core.Document

/**
 * Holds the document plus undo history.
 *
 * [revision] is bumped on every change so Compose can observe the otherwise
 * immutable document without diffing it.
 */
class EditorState {

    var document by mutableStateOf(Document())
        private set

    var revision by mutableIntStateOf(0)
        private set

    /** Stroke width in world units (px at zoom 1). */
    var strokeWidth by mutableFloatStateOf(6f)

    private val undoStack = ArrayDeque<Document>()
    private val redoStack = ArrayDeque<Document>()
    private var nextStrokeId = 1L

    fun newStrokeId(): Long = nextStrokeId++

    fun mutate(block: (Document) -> Document) {
        undoStack.addLast(document)
        while (undoStack.size > MAX_UNDO) undoStack.removeFirst()
        redoStack.clear()
        document = block(document)
        revision++
    }

    fun undo() {
        val previous = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(document)
        document = previous
        revision++
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(document)
        document = next
        revision++
    }

    fun clearLayer() {
        mutate { it.clearLayer() }
    }

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    private companion object {
        const val MAX_UNDO = 64
    }
}
