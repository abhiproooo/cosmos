package com.abhiproooo.cosmos.core

/** One opacity keyframe on a layer. Frame numbers are whole frames, 1-based. */
data class OpacityKey(val frame: Int, val value: Float)

/**
 * One drawing (a Grease Pencil keyframe) on a layer.
 *
 * [breakdown] marks a key created by the Interpolate tool. Breakdowns can be
 * excluded when picking the two extremes for the next interpolation, matching
 * the tool's "Exclude Breakdowns" option.
 */
data class DrawingKey(
    val frame: Int,
    val strokes: List<Stroke>,
    val breakdown: Boolean = false,
)

/**
 * A bitmap reference drawn behind a layer's strokes. [x]/[y] is the top-left
 * corner in world units, [width]/[height] the size on the drawing plane.
 *
 * A layer carrying an [ImageRef] is a reference layer: it renders the bitmap
 * and never accepts strokes, so artwork can be traced on the layers above it.
 */
data class ImageRef(
    val path: String,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
)

/**
 * How a layer composites its strokes onto the layers below it.
 *
 * This is the subset of Grease Pencil's layer blend modes that maps directly
 * onto fixed-function OpenGL blending: [NORMAL] alpha-over, [ADD] lightens by
 * adding, [MULTIPLY] darkens by multiplying, [SCREEN] lightens toward white and
 * [SUBTRACT] removes colour. The GL renderer implements each one with blend
 * factors, so no shader variant is needed.
 */
enum class LayerBlendMode(val label: String) {
    NORMAL("Regular"),
    ADD("Add"),
    MULTIPLY("Multiply"),
    SCREEN("Screen"),
    SUBTRACT("Subtract"),
}

/** Most mask layers one layer can use (one stencil bit each). */
const val MAX_LAYER_MASKS = 8

/**
 * One entry of a layer's mask list: another layer that clips it, plus the
 * per-entry Invert and Hide toggles Blender shows next to a mask's name.
 */
data class LayerMask(
    val layerId: Long,
    val invert: Boolean = false,
    val enabled: Boolean = true,
)

/**
 * A Grease Pencil object in the scene, matching Blender's Object → Layers
 * hierarchy. It owns an ordered list of [layers], ordered shared-material
 * slots ([materialIds]), its own visibility/lock flags and at most one
 * Outliner collection ([collectionId]).
 *
 * Draw order is object order, then layer order inside each object. Objects are
 * the unit of object-level transforms; layers keep their own visibility, lock,
 * opacity, masks and drawing keys. [collapsed] hides this object's layer rows
 * in the Object tree (the separate Layers tab always lists them).
 *
 * [visible] and [locked] combine with each layer's and ancestor collection's
 * flags (see [Document.isLayerVisible] and [Document.isLayerLocked]).
 */
data class GpObject(
    val id: Long,
    val name: String,
    val layers: List<Layer> = emptyList(),
    val collapsed: Boolean = false,
    val visible: Boolean = true,
    val locked: Boolean = false,
    /** Optional Outliner collection this object belongs to. */
    val collectionId: Long? = null,
    /**
     * Ordered material slots owned by this object, referencing shared
     * document materials. Strokes still name a material directly; slots are
     * the object's palette/organisation list shown in the Materials tab.
     */
    val materialIds: List<Long> = emptyList(),
)

/**
 * An Outliner-style collection: a folder that holds objects and nested child
 * collections. Collections nest through [parentId], forming a phone-friendly
 * tree. They are organisational only; their visibility and lock flags combine
 * with the objects inside them. They never own layers, slots or materials.
 */
data class LayerCollection(
    val id: Long,
    val name: String,
    val parentId: Long? = null,
    val collapsed: Boolean = false,
    val visible: Boolean = true,
    val locked: Boolean = false,
)

/**
 * A layer owns strokes. Index 0 is the bottom-most layer.
 * Layers are the unit of ordering, masking and (later) bone parenting.
 *
 * A layer with no [drawings] behaves as one static drawing stored in [strokes].
 * As soon as the first drawing key is inserted, [drawings] becomes the
 * authoritative timeline and [strokes] is kept only as the pre-key state.
 */
data class Layer(
    val id: Long,
    val name: String,
    val strokes: List<Stroke> = emptyList(),
    val visible: Boolean = true,
    val opacity: Float = 1f,
    val lineOpacity: Float = 1f,
    val fillOpacity: Float = 1f,
    val blendMode: LayerBlendMode = LayerBlendMode.NORMAL,
    /**
     * Layers in the same document whose drawn content clips this one, with
     * per-entry invert/enable flags. A pixel shows only where every enabled
     * mask has content, matching Blender's multiplicative mask alpha. A mask
     * layer's own visibility only controls whether it is also drawn normally.
     */
    val masks: List<LayerMask> = emptyList(),
    val locked: Boolean = false,
    val opacityKeys: List<OpacityKey> = emptyList(),
    val drawings: List<DrawingKey> = emptyList(),
    val image: ImageRef? = null,
) {
    /** True for a tracing reference: it draws a bitmap and takes no strokes. */
    val isReference: Boolean get() = image != null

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

    fun drawingKeyAt(frame: Int): DrawingKey? = drawings.firstOrNull { it.frame == frame }

    /**
     * The key that is displayed at [frame]. Grease Pencil holds the last key
     * forward and the first key backward, so a missing key is never empty.
     */
    fun shownKey(frame: Int): DrawingKey? {
        if (drawings.isEmpty()) return null
        val sorted = drawings.sortedBy { it.frame }
        return sorted.lastOrNull { it.frame <= frame } ?: sorted.first()
    }

    fun drawingAt(frame: Int): List<Stroke> =
        if (drawings.isEmpty()) strokes else shownKey(frame)?.strokes ?: emptyList()

    fun keyFrames(): List<Int> = drawings.map { it.frame }.sorted()

    /** Previous and next key around [frame], optionally ignoring breakdowns. */
    fun neighbors(frame: Int, excludeBreakdowns: Boolean = false): Pair<DrawingKey?, DrawingKey?> {
        val usable = drawings
            .filter { !excludeBreakdowns || !it.breakdown }
            .sortedBy { it.frame }
        return usable.lastOrNull { it.frame < frame } to usable.firstOrNull { it.frame > frame }
    }
}

/**
 * One object row in the Materials tab roll-up, with its ordered effective
 * material slots.
 */
data class MaterialSlotObject(
    val id: Long,
    val name: String,
    val collectionName: String?,
    val materialIds: List<Long>,
)

/**
 * Immutable document: undo is a pointer swap, not a replay.
 *
 * [objects] are ordered bottom-to-top and each [GpObject] owns its ordered
 * [Layer] list. [layers] is the flattened draw/render order (object order,
 * then layer order inside each object) kept as a read-only view for the
 * renderer, timeline and drawing tools.
 */
data class Document(
    val objects: List<GpObject> = listOf(
        GpObject(
            id = 1L,
            name = "Group 1",
            layers = listOf(Layer(id = 1L, name = "Layer 1")),
        ),
    ),
    val materials: List<Material> = DefaultMaterials,
    val collections: List<LayerCollection> = emptyList(),
) {

    /** Flattened draw order: each object's layers, object by object. */
    val layers: List<Layer> get() = objects.flatMap { it.layers }

    val activeLayer: Layer? get() = layers.lastOrNull()

    fun layer(id: Long): Layer? = layers.firstOrNull { it.id == id }

    fun gpObject(id: Long): GpObject? = objects.firstOrNull { it.id == id }

    /** The object that owns [layer], or null if the layer is not in any object. */
    fun gpObjectOf(layer: Layer): GpObject? =
        objects.firstOrNull { obj -> obj.layers.any { it.id == layer.id } }

    fun gpObjectIndexOf(objectId: Long): Int = objects.indexOfFirst { it.id == objectId }

    fun collection(id: Long): LayerCollection? = collections.firstOrNull { it.id == id }

    /** The collection an object sits in, or null for an uncollected object. */
    fun collectionOf(obj: GpObject): LayerCollection? = obj.collectionId?.let(::collection)

    /** The collection the object owning [layer] sits in, if any. */
    fun collectionOf(layer: Layer): LayerCollection? =
        gpObjectOf(layer)?.let(::collectionOf)

    /** Ancestor chain root -> leaf for a collection id, guarded against cycles. */
    fun collectionChain(collectionId: Long?): List<LayerCollection> {
        if (collectionId == null) return emptyList()
        val out = ArrayList<LayerCollection>()
        val seen = HashSet<Long>()
        var current = collection(collectionId)
        while (current != null && seen.add(current.id) && out.size < 32) {
            out.add(current)
            current = current.parentId?.let { collection(it) }
        }
        out.reverse()
        return out
    }

    fun collectionChainOf(obj: GpObject): List<LayerCollection> =
        collectionChain(obj.collectionId)

    fun collectionChainOf(layer: Layer): List<LayerCollection> =
        gpObjectOf(layer)?.let(::collectionChainOf).orEmpty()

    /** Number of objects in a collection, including its nested collections. */
    fun objectCountInCollection(collectionId: Long): Int =
        objects.count { obj ->
            collectionChain(obj.collectionId).any { it.id == collectionId }
        }

    /** Number of layers inside objects of a collection (including nested). */
    fun layerCountInCollection(collectionId: Long): Int =
        objects.filter { obj ->
            collectionChain(obj.collectionId).any { it.id == collectionId }
        }.sumOf { it.layers.size }

    /** An object shows only when the object and every ancestor collection show. */
    fun isObjectVisible(obj: GpObject): Boolean =
        obj.visible && collectionChain(obj.collectionId).all { it.visible }

    /** An object is editable only when neither it nor an ancestor collection locks it. */
    fun isObjectLocked(obj: GpObject): Boolean =
        obj.locked || collectionChain(obj.collectionId).any { it.locked }

    /** A layer draws only when the layer, its object and its collections show. */
    fun isLayerVisible(layer: Layer): Boolean =
        layer.visible &&
            (gpObjectOf(layer)?.visible ?: true) &&
            collectionChainOf(layer).all { it.visible }

    /** A layer is editable only when neither it, its object nor a collection locks it. */
    fun isLayerLocked(layer: Layer): Boolean =
        layer.locked ||
            (gpObjectOf(layer)?.locked ?: false) ||
            collectionChainOf(layer).any { it.locked }

    /** Strokes in every drawing of [layer], used by object-level transforms. */
    fun allStrokesOf(layer: Layer): List<Stroke> =
        if (layer.drawings.isEmpty()) layer.strokes else layer.drawings.flatMap { it.strokes }

    /**
     * Bounding box of every drawing in an object's layers. Reference layers are
     * skipped because their bitmap placement is independent of strokes.
     */
    fun objectBounds(objectId: Long): Polygons.Bounds? {
        val obj = gpObject(objectId) ?: return null
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var any = false
        for (layer in obj.layers) {
            if (layer.isReference) continue
            for (stroke in allStrokesOf(layer)) {
                for (point in stroke.expandedPoints()) {
                    val x = point.position.x
                    val y = point.position.y
                    if (x < minX) minX = x
                    if (y < minY) minY = y
                    if (x > maxX) maxX = x
                    if (y > maxY) maxY = y
                    any = true
                }
            }
        }
        return if (any) Polygons.Bounds(minX, minY, maxX, maxY) else null
    }

    /**
     * Applies one object-style transform to every stored stroke of every layer
     * in [objectId]. Scale/rotation happen around [origin], then [dx]/[dy]
     * translate the result. Drawing keys (all frames) move together.
     */
    fun transformObject(
        objectId: Long,
        origin: Vec2,
        scaleX: Float,
        scaleY: Float,
        rotationDegrees: Float,
        dx: Float = 0f,
        dy: Float = 0f,
    ): Document {
        if (scaleX == 1f && scaleY == 1f && rotationDegrees == 0f && dx == 0f && dy == 0f) {
            return this
        }
        fun transform(stroke: Stroke): Stroke {
            val turned = if (scaleX == 1f && scaleY == 1f && rotationDegrees == 0f) {
                stroke
            } else {
                stroke.transformed(origin, scaleX, scaleY, rotationDegrees)
            }
            return if (dx == 0f && dy == 0f) turned else turned.translated(dx, dy)
        }
        return copy(
            objects = objects.map { obj ->
                if (obj.id != objectId) return@map obj
                obj.copy(
                    layers = obj.layers.map { layer ->
                        if (layer.isReference) return@map layer
                        if (layer.drawings.isEmpty()) {
                            layer.copy(strokes = layer.strokes.map(::transform))
                        } else {
                            layer.copy(
                                drawings = layer.drawings.map { key ->
                                    key.copy(strokes = key.strokes.map(::transform))
                                },
                            )
                        }
                    },
                )
            },
        )
    }

    /**
     * Valid mask entries of [layer], in list order: self references and ids
     * that no longer exist are dropped, duplicates are removed and the list is
     * capped to [MAX_LAYER_MASKS] stencil bits. Invert/enabled flags are kept.
     */
    fun masksOf(layer: Layer): List<LayerMask> =
        layer.masks
            .asSequence()
            .filter { it.layerId != layer.id && this.layer(it.layerId) != null }
            .distinctBy { it.layerId }
            .take(MAX_LAYER_MASKS)
            .toList()

    fun material(id: Long): Material? = materials.firstOrNull { it.id == id }

    /**
     * Ordered materials of the object that owns [layer]. Explicit slots come
     * first; any material used by the object's strokes is appended so geometry
     * never points at a hidden material.
     */
    fun effectiveMaterialSlots(layer: Layer): List<Long> =
        gpObjectOf(layer)?.let(::effectiveMaterialSlots)
            ?: effectiveSlots(emptyList(), listOf(layer))

    /** Ordered, valid material slots of [obj], including used stroke materials. */
    fun effectiveMaterialSlots(obj: GpObject): List<Long> =
        effectiveSlots(obj.materialIds, obj.layers)

    fun effectiveMaterialSlots(objectId: Long): List<Long> =
        gpObject(objectId)?.let(::effectiveMaterialSlots).orEmpty()

    /** Layers that make up the same object as [layer]. */
    fun objectLayersOf(layer: Layer): List<Layer> =
        gpObjectOf(layer)?.layers ?: listOf(layer)

    /** True when any drawing stroke in [layer]'s object points at [materialId]. */
    fun objectUsesMaterial(layer: Layer, materialId: Long): Boolean =
        gpObjectOf(layer)?.let { objectUsesMaterial(it, materialId) } ?: false

    /** True when any drawing stroke in [obj] points at [materialId]. */
    fun objectUsesMaterial(obj: GpObject, materialId: Long): Boolean =
        obj.layers.any { member ->
            allStrokesOf(member).any { it.materialId == materialId }
        }

    private fun effectiveSlots(explicit: List<Long>, objectLayers: List<Layer>): List<Long> {
        val slots = explicit.filter { material(it) != null }.distinct()
        val used = LinkedHashSet<Long>()
        for (l in objectLayers) {
            for (stroke in allStrokesOf(l)) {
                if (material(stroke.materialId) != null) used.add(stroke.materialId)
            }
        }
        return (slots + used.filterNot { it in slots }).distinct()
    }

    /**
     * Materials-tab roll-up for the active collection scope. When
     * [collectionId] is non-null, objects in that collection and its nested
     * child collections are included; null means objects outside collections.
     * Each object appears once, in object order, grouped by its own slots.
     */
    fun materialScope(collectionId: Long?): List<MaterialSlotObject> =
        objects.mapNotNull { obj ->
            val owner = collectionOf(obj)
            val included = if (collectionId == null) {
                owner == null
            } else {
                owner != null && collectionChain(owner.id).any { it.id == collectionId }
            }
            if (!included) {
                null
            } else {
                MaterialSlotObject(
                    id = obj.id,
                    name = obj.name,
                    collectionName = owner?.name,
                    materialIds = effectiveMaterialSlots(obj),
                )
            }
        }

    fun addStroke(
        stroke: Stroke,
        layerId: Long = activeLayer?.id ?: -1L,
        frame: Int = 1,
    ): Document = editDrawing(layerId, frame) { it + stroke }

    fun updateLayer(layerId: Long, block: (Layer) -> Layer): Document =
        copy(
            objects = objects.map { obj ->
                if (obj.layers.none { it.id == layerId }) {
                    obj
                } else {
                    obj.copy(
                        layers = obj.layers.map { if (it.id == layerId) block(it) else it },
                    )
                }
            },
        )

    /**
     * Edits the drawing displayed at [frame]. A layer without keys edits its
     * static drawing. A layer with keys gets a new key at [frame] the first
     * time it is edited on an unkeyed frame (the manual's auto-key behaviour).
     */
    fun editDrawing(layerId: Long, frame: Int, block: (List<Stroke>) -> List<Stroke>): Document =
        updateLayer(layerId) { layer ->
            if (layer.drawings.isEmpty()) {
                layer.copy(strokes = block(layer.strokes))
            } else {
                val strokes = block(layer.drawingAt(frame))
                val existing = layer.drawingKeyAt(frame)
                val drawings = if (existing != null) {
                    layer.drawings.map {
                        if (it.frame == frame) it.copy(strokes = strokes) else it
                    }
                } else {
                    (layer.drawings + DrawingKey(frame, strokes)).sortedBy { it.frame }
                }
                layer.copy(drawings = drawings)
            }
        }

    /** Inserts a drawing key at [frame], copying the currently displayed drawing. */
    fun insertDrawingKey(layerId: Long, frame: Int, breakdown: Boolean = false): Document =
        updateLayer(layerId) { layer ->
            if (layer.drawingKeyAt(frame) != null) {
                layer
            } else {
                layer.copy(
                    drawings = (layer.drawings +
                        DrawingKey(frame, layer.drawingAt(frame), breakdown))
                        .sortedBy { it.frame },
                )
            }
        }

    /**
     * Replaces (or creates) the key at [frame] with exactly [strokes].
     * Used by Interpolate and by the Trim/Carver tools.
     */
    fun putDrawingKey(
        layerId: Long,
        frame: Int,
        strokes: List<Stroke>,
        breakdown: Boolean = false,
    ): Document =
        updateLayer(layerId) { layer ->
            layer.copy(
                drawings = (layer.drawings.filterNot { it.frame == frame } +
                    DrawingKey(frame, strokes, breakdown)).sortedBy { it.frame },
            )
        }

    /**
     * Deletes the key at [frame]. Deleting the final key folds its drawing back
     * into the static drawing so the artwork is not lost.
     */
    fun deleteDrawingKey(layerId: Long, frame: Int): Document =
        updateLayer(layerId) { layer ->
            val key = layer.drawingKeyAt(frame) ?: return@updateLayer layer
            val remaining = layer.drawings.filterNot { it.frame == frame }
            if (remaining.isEmpty()) {
                layer.copy(drawings = emptyList(), strokes = key.strokes)
            } else {
                layer.copy(drawings = remaining)
            }
        }

    fun clearLayer(layerId: Long = activeLayer?.id ?: -1L, frame: Int? = null): Document =
        if (frame == null) {
            updateLayer(layerId) { it.copy(strokes = emptyList()) }
        } else {
            editDrawing(layerId, frame) { emptyList() }
        }

    fun removeStrokes(
        ids: Set<Long>,
        layerId: Long = activeLayer?.id ?: -1L,
        frame: Int = 1,
    ): Document = editDrawing(layerId, frame) { strokes -> strokes.filterNot { it.id in ids } }

    /**
     * A view with [strokeId] removed from every drawing, without touching the
     * undo stack or the document itself. The Curve tool uses this to hide the
     * committed stroke it is editing: the live preview is the only copy on
     * screen, so moving an anchor cannot leave the old shape behind as an
     * accidental onion skin.
     */
    fun withoutStroke(strokeId: Long): Document {
        var changed = false

        fun keep(list: List<Stroke>): List<Stroke> {
            if (list.none { it.id == strokeId }) return list
            changed = true
            return list.filterNot { it.id == strokeId }
        }

        val next = objects.map { obj ->
            obj.copy(
                layers = obj.layers.map { layer ->
                    if (layer.drawings.isEmpty()) {
                        val strokes = keep(layer.strokes)
                        if (strokes === layer.strokes) layer else layer.copy(strokes = strokes)
                    } else {
                        val drawings = layer.drawings.map { key ->
                            val strokes = keep(key.strokes)
                            if (strokes === key.strokes) key else key.copy(strokes = strokes)
                        }
                        if (drawings == layer.drawings) layer else layer.copy(drawings = drawings)
                    }
                },
            )
        }
        return if (changed) copy(objects = next) else this
    }

    /**
     * Translates every selected stroke on the drawing shown at [frame], plus
     * fills whose boundary is one of the moved strokes. Locked materials are
     * left alone. Used by the Tweak drag so one gesture is one undo step.
     */
    fun translateStrokesAt(ids: Set<Long>, dx: Float, dy: Float, frame: Int): Document {
        if (ids.isEmpty()) return this

        fun move(list: List<Stroke>): List<Stroke> {
            val selectedPoints = list
                .filter { it.id in ids && material(it.materialId)?.locked != true }
                .map { it.expandedPoints() }
                .toSet()
            return list.map { stroke ->
                val followsBoundary = stroke.fillOnly && stroke.points in selectedPoints
                val movable = (stroke.id in ids || followsBoundary) &&
                    material(stroke.materialId)?.locked != true
                if (movable) stroke.translated(dx, dy) else stroke
            }
        }

        return copy(
            objects = objects.map { obj ->
                obj.copy(
                    layers = obj.layers.map { layer ->
                        if (layer.drawings.isEmpty()) {
                            layer.copy(strokes = move(layer.strokes))
                        } else {
                            layer.copy(
                                drawings = layer.drawings.map { key ->
                                    if (key.frame == frame) {
                                        key.copy(strokes = move(key.strokes))
                                    } else {
                                        key
                                    }
                                },
                            )
                        }
                    },
                )
            },
        )
    }

    /** Appends a new layer to [objectId] (default: the top object). */
    fun addLayer(name: String, id: Long, objectId: Long? = null): Document {
        val targetId = objectId ?: objects.lastOrNull()?.id ?: return this
        if (gpObject(targetId) == null) return this
        return copy(
            objects = objects.map { obj ->
                if (obj.id == targetId) {
                    obj.copy(layers = obj.layers + Layer(id = id, name = name))
                } else {
                    obj
                }
            },
        )
    }

    /**
     * Adds a non-drawable reference layer underneath [objectId]'s other
     * layers. Without an explicit object, it goes to the top object's bottom.
     */
    fun addImageLayer(
        name: String,
        id: Long,
        image: ImageRef,
        objectId: Long? = null,
    ): Document {
        val targetId = objectId ?: objects.lastOrNull()?.id ?: return this
        if (gpObject(targetId) == null) return this
        return copy(
            objects = objects.map { obj ->
                if (obj.id == targetId) {
                    obj.copy(layers = listOf(Layer(id = id, name = name, image = image)) + obj.layers)
                } else {
                    obj
                }
            },
        )
    }

    /** Removes a layer from its object; an object keeps at least one layer. */
    fun removeLayer(layerId: Long): Document {
        val owner = gpObjectOf(layer(layerId) ?: return this) ?: return this
        if (owner.layers.size <= 1) return this
        return copy(
            objects = objects.map { obj ->
                if (obj.id == owner.id) {
                    obj.copy(layers = obj.layers.filterNot { it.id == layerId })
                } else {
                    obj
                }
            },
        )
    }

    /** Reorders a layer inside its own object only. */
    fun moveLayer(layerId: Long, delta: Int): Document {
        val owner = gpObjectOf(layer(layerId) ?: return this) ?: return this
        val index = owner.layers.indexOfFirst { it.id == layerId }
        if (index < 0) return this
        val target = (index + delta).coerceIn(0, owner.layers.size - 1)
        if (target == index) return this
        val mutable = owner.layers.toMutableList()
        val moved = mutable.removeAt(index)
        mutable.add(target, moved)
        return copy(
            objects = objects.map { obj ->
                if (obj.id == owner.id) obj.copy(layers = mutable) else obj
            },
        )
    }

    /** Adds [obj] at the top of the object order (or bottom when [atBottom]). */
    fun addObject(obj: GpObject, atBottom: Boolean = false): Document =
        copy(objects = if (atBottom) listOf(obj) + objects else objects + obj)

    /** Removes an object with all its layers; a document keeps at least one. */
    fun removeObject(objectId: Long): Document {
        if (objects.size <= 1 || gpObject(objectId) == null) return this
        return copy(objects = objects.filterNot { it.id == objectId })
    }

    /** Reorders an object in the scene's draw order. */
    fun moveObject(objectId: Long, delta: Int): Document {
        val index = gpObjectIndexOf(objectId)
        if (index < 0) return this
        val target = (index + delta).coerceIn(0, objects.size - 1)
        if (target == index) return this
        val mutable = objects.toMutableList()
        val moved = mutable.removeAt(index)
        mutable.add(target, moved)
        return copy(objects = mutable)
    }

    fun updateMaterial(materialId: Long, block: (Material) -> Material): Document =
        copy(materials = materials.map { if (it.id == materialId) block(it) else it })

    fun addMaterial(material: Material): Document = copy(materials = materials + material)

    fun removeMaterial(materialId: Long): Document {
        if (materials.size <= 1) return this
        return copy(
            materials = materials.filterNot { it.id == materialId },
            objects = objects.map { obj ->
                if (materialId in obj.materialIds) {
                    obj.copy(materialIds = obj.materialIds.filterNot { it == materialId })
                } else {
                    obj
                }
            },
        )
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

    /** Unique stroke count across static and keyed drawings (cache sizing). */
    fun strokeCount(): Int {
        var count = 0
        for (layer in layers) {
            count += layer.strokes.size
            for (key in layer.drawings) count += key.strokes.size
        }
        return count
    }
}
