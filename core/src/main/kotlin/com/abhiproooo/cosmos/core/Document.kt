package com.abhiproooo.cosmos.core

/** One opacity keyframe on a layer. Frame numbers are whole frames, 1-based. */
data class OpacityKey(val frame: Int, val value: Float)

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
    val lineOpacity: Float = 1f,
    val fillOpacity: Float = 1f,
    val locked: Boolean = false,
    val opacityKeys: List<OpacityKey> = emptyList(),
) {
    /** Base opacity, or the linear interpolation of the keyed opacity at [frame]. */
    fun opacityAt(frame: Int): Float {
        if (opacityKeys.isEmpty()) return opacity
        val sorted = opacityKeys.sortedBy { it.frame }
        if (frame <= sorted.first().frame) return sorted.first().value
        if (frame >= sorted.last().frame) return sorted.last().value
        for (i in 0 until sorted.size - 1) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (frame in a.frame..b.frame) {
                val span = (b.frame - a.frame).coerceAtLeast(1)
                val t = (frame - a.frame).toFloat() / span.toFloat()
                return a.value + (b.value - a.value) * t
            }
        }
        return opacity
    }
}

/** Immutable document: undo is a pointer swap, not a replay. */
data class Document(
    val layers: List<Layer> = listOf(Layer(id = 1L, name = "Layer 1")),
    val materials: List<Material> = DefaultMaterials,
) {

    val activeLayer: Layer? get() = layers.lastOrNull()

    fun layer(id: Long): Layer? = layers.firstOrNull { it.id == id }

    fun material(id: Long): Material? = materials.firstOrNull { it.id == id }

    fun addStroke(stroke: Stroke, layerId: Long = activeLayer?.id ?: -1L): Document =
        updateLayer(layerId) { it.copy(strokes = it.strokes + stroke) }

    fun updateLayer(layerId: Long, block: (Layer) -> Layer): Document =
        copy(layers = layers.map { if (it.id == layerId) block(it) else it })

    fun clearLayer(layerId: Long = activeLayer?.id ?: -1L): Document =
        updateLayer(layerId) { it.copy(strokes = emptyList()) }

    fun removeStrokes(ids: Set<Long>, layerId: Long = activeLayer?.id ?: -1L): Document =
        updateLayer(layerId) { layer ->
            layer.copy(strokes = layer.strokes.filterNot { it.id in ids })
        }

    fun addLayer(name: String, id: Long): Document =
        copy(layers = layers + Layer(id = id, name = name))

    fun removeLayer(layerId: Long): Document {
        if (layers.size <= 1) return this
        return copy(layers = layers.filterNot { it.id == layerId })
    }

    fun moveLayer(layerId: Long, delta: Int): Document {
        val index = layers.indexOfFirst { it.id == layerId }
        if (index < 0) return this
        val target = (index + delta).coerceIn(0, layers.size - 1)
        if (target == index) return this
        val mutable = layers.toMutableList()
        val layer = mutable.removeAt(index)
        mutable.add(target, layer)
        return copy(layers = mutable)
    }

    fun updateMaterial(materialId: Long, block: (Material) -> Material): Document =
        copy(materials = materials.map { if (it.id == materialId) block(it) else it })

    fun addMaterial(material: Material): Document = copy(materials = materials + material)

    fun removeMaterial(materialId: Long): Document {
        if (materials.size <= 1) return this
        return copy(materials = materials.filterNot { it.id == materialId })
    }

    /** Inserts or replaces the opacity key at [frame]. */
    fun insertOpacityKey(layerId: Long, frame: Int): Document =
        updateLayer(layerId) { layer ->
            val keys = layer.opacityKeys.filterNot { it.frame == frame } +
                OpacityKey(frame, layer.opacityAt(frame))
            layer.copy(opacityKeys = keys.sortedBy { it.frame })
        }

    fun deleteOpacityKey(layerId: Long, frame: Int): Document =
        updateLayer(layerId) { layer ->
            layer.copy(opacityKeys = layer.opacityKeys.filterNot { it.frame == frame })
        }

    fun strokeCount(): Int = layers.sumOf { it.strokes.size }
}
