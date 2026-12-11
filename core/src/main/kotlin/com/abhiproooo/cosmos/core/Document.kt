package com.abhiproooo.cosmos.core

/**
 * A layer owns strokes. Index 0 is the bottom-most layer.
 * Layers are the unit of ordering, masking and (later) bone parenting.
 */
data class Layer(
    val id: Long,
    val name: String,
    val strokes: List<Stroke> = emptyList(),
    val visible: Boolean = true,
    val opacity: Float = 1f,
)

/** Immutable document: undo is a pointer swap, not a replay. */
data class Document(
    val layers: List<Layer> = listOf(Layer(id = 1L, name = "Layer 1")),
) {

    val activeLayer: Layer? get() = layers.lastOrNull()

    fun addStroke(stroke: Stroke, layerId: Long = activeLayer?.id ?: -1L): Document =
        copy(
            layers = layers.map {
                if (it.id == layerId) it.copy(strokes = it.strokes + stroke) else it
            }
        )

    fun clearLayer(layerId: Long = activeLayer?.id ?: -1L): Document =
        copy(layers = layers.map { if (it.id == layerId) it.copy(strokes = emptyList()) else it })

    fun strokeCount(): Int = layers.sumOf { it.strokes.size }
}
