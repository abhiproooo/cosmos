package com.abhiproooo.cosmos.core

/**
 * Blender Grease Pencil-style X Mirror modifier for Cosmos objects.
 *
 * While an object's [GpObject.mirror] flag is on, the source strokes remain
 * the only real document geometry. [liveDocument] adds deterministic mirrored
 * copies for display and rendering only. Editing a source stroke therefore
 * updates its reflected side automatically because the reflection is derived
 * from the current source document.
 *
 * Applying the modifier with [apply] is the destructive Blender equivalent:
 * the reflected copies become ordinary strokes with fresh positive ids and the
 * object's mirror flag is cleared. Applying once keeps the original source
 * ids untouched.
 */
object MirrorModifier {

    /** Stable negative id for a non-destructive reflected display stroke. */
    fun liveMirrorId(sourceId: Long): Long = -sourceId

    /** True for the transient copies produced by [liveDocument]. */
    fun isLiveMirrorId(id: Long): Boolean = id < 0L

    /** Returns a document with live reflected copies for every mirrored object. */
    fun liveDocument(document: Document): Document {
        if (document.objects.none { it.mirror }) return document

        return document.copy(
            objects = document.objects.map { obj ->
                if (!obj.mirror) {
                    obj
                } else {
                    val axisX = obj.location.x
                    obj.copy(
                        layers = obj.layers.map { layer ->
                            layer.copy(
                                strokes = withLiveMirrors(layer.strokes, axisX),
                                drawings = layer.drawings.map { drawing ->
                                    drawing.copy(strokes = withLiveMirrors(drawing.strokes, axisX))
                                },
                            )
                        },
                    )
                }
            },
        )
    }

    /** Bakes reflected copies into the document and clears all mirror flags. */
    fun apply(document: Document, newId: () -> Long): Document {
        if (document.objects.none { it.mirror }) return document

        return document.copy(
            objects = document.objects.map { obj ->
                if (!obj.mirror) {
                    obj
                } else {
                    val axisX = obj.location.x
                    obj.copy(
                        mirror = false,
                        layers = obj.layers.map { layer ->
                            layer.copy(
                                strokes = withAppliedMirrors(layer.strokes, axisX, newId),
                                drawings = layer.drawings.map { drawing ->
                                    drawing.copy(
                                        strokes = withAppliedMirrors(drawing.strokes, axisX, newId),
                                    )
                                },
                            )
                        },
                    )
                }
            },
        )
    }

    private fun withLiveMirrors(strokes: List<Stroke>, axisX: Float): List<Stroke> =
        strokes + strokes.map { stroke ->
            mirrorStrokeX(stroke, axisX).copy(id = liveMirrorId(stroke.id))
        }

    private fun withAppliedMirrors(
        strokes: List<Stroke>,
        axisX: Float,
        newId: () -> Long,
    ): List<Stroke> = strokes + strokes.map { stroke ->
        duplicateStroke(mirrorStrokeX(stroke, axisX), newId())
    }
}
