package com.abhiproooo.cosmos.core

import kotlin.math.max
import kotlin.math.min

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
 * slots ([materialIds]), its own visibility/lock flags, an ordered list of
 * Outliner collections it belongs to ([collectionIds]) and a live object
 * transform ([location], [rotation] degrees, [scale]).
 *
 * Draw order is object order, then layer order inside each object. Objects are
 * the unit of object-level transforms; layers keep their own visibility, lock,
 * opacity, masks and drawing keys. The transform is live: it is applied in
 * rendering and interaction math rather than baked into stored stroke points.
 *
 * [visible] and [locked] combine with each layer's and ancestor collections'
 * flags (see [Document.isLayerVisible] and [Document.isLayerLocked]).
 */
data class GpObject(
    val id: Long,
    val name: String,
    val layers: List<Layer> = emptyList(),
    val visible: Boolean = true,
    val locked: Boolean = false,
    /**
     * Outliner collections this object belongs to. An object may be a member of
     * multiple collections; visibility/lock combine across every ancestor chain.
     */
    val collectionIds: List<Long> = emptyList(),
    /**
     * Ordered material slots owned by this object, referencing shared document
     * materials. A stroke's [Stroke.materialSlot] indexes this list. The first
     * slot always resolves to a valid material so geometry never points at a
     * missing slot.
     */
    val materialIds: List<Long> = listOf(1L),
    /** Object-space translation, in world units. */
    val location: Vec2 = Vec2.ZERO,
    /** Object rotation, in degrees, applied counter-clockwise (Y-up sense). */
    val rotation: Float = 0f,
    /** Object-space scale, applied before rotation. Defaults to (1, 1). */
    val scale: Vec2 = Vec2(1f, 1f),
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
     * Masks are restricted to layers of the same owning object.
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
            materialIds = listOf(1L),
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

    /**
     * The Outliner collections an object belongs to, in ancestor-first order.
     * An object may belong to several collections; every ancestor chain is
     * included so visibility/lock combine across all of them.
     */
    fun collectionChainsOf(obj: GpObject): List<List<LayerCollection>> =
        obj.collectionIds.mapNotNull { collectionChain(it) }

    /** The collections [obj] is a direct member of. */
    fun collectionsOf(obj: GpObject): List<LayerCollection> =
        obj.collectionIds.mapNotNull(::collection)

    /** The first collection [obj] belongs to, or null if it belongs to none. */
    fun collectionOf(obj: GpObject): LayerCollection? = collectionsOf(obj).firstOrNull()

    /** Whether [obj] is a member of [collectionId], directly or via nesting. */
    fun isObjectInCollection(obj: GpObject, collectionId: Long): Boolean =
        collectionChainsOf(obj).any { chain -> chain.any { it.id == collectionId } }

    /** Number of objects in a collection, including its nested collections. */
    fun objectCountInCollection(collectionId: Long): Int =
        objects.count { isObjectInCollection(it, collectionId) }

    /** Number of layers inside objects of a collection (including nested). */
    fun layerCountInCollection(collectionId: Long): Int =
        objects.filter { isObjectInCollection(it, collectionId) }
            .sumOf { it.layers.size }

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

    /** All ancestor collections of [obj], across every collection it belongs to. */
    fun ancestorCollectionsOf(obj: GpObject): List<LayerCollection> {
        val out = ArrayList<LayerCollection>()
        val seen = HashSet<Long>()
        for (chain in collectionChainsOf(obj)) {
            for (c in chain) {
                if (seen.add(c.id)) out.add(c)
            }
        }
        return out
    }

    /** An object shows only when the object and every ancestor collection show. */
    fun isObjectVisible(obj: GpObject): Boolean =
        obj.visible && ancestorCollectionsOf(obj).all { it.visible }

    /** An object is editable only when neither it nor an ancestor collection locks it. */
    fun isObjectLocked(obj: GpObject): Boolean =
        obj.locked || ancestorCollectionsOf(obj).any { it.locked }

    /** A layer draws only when the layer, its object and its collections show. */
    fun isLayerVisible(layer: Layer): Boolean = layer.visible &&
        gpObjectOf(layer)?.let { owner ->
            owner.visible && ancestorCollectionsOf(owner).all { it.visible }
        } ?: true

    /** A layer is editable only when neither it, its object nor a collection locks it. */
    fun isLayerLocked(layer: Layer): Boolean = layer.locked ||
        gpObjectOf(layer)?.let { owner ->
            owner.locked || ancestorCollectionsOf(owner).any { it.locked }
        } ?: false

    /** Strokes in every drawing of [layer], used by object-level transforms. */
    fun allStrokesOf(layer: Layer): List<Stroke> =
        if (layer.drawings.isEmpty()) layer.strokes else layer.drawings.flatMap { it.strokes }

    /**
     * The model matrix (column-major) for [obj]: scale, then rotate around the
     * object's origin, then translate by [location]. Applied live in rendering
     * instead of baking into stored stroke points.
     */
    fun objectModelMatrix(obj: GpObject): Mat4 {
        val rad = obj.rotation * kotlin.math.PI / 180.0
        val c = kotlin.math.cos(rad).toFloat()
        val s = kotlin.math.sin(rad).toFloat()
        val sx = obj.scale.x
        val sy = obj.scale.y
        return Mat4(
            floatArrayOf(
                c * sx, s * sx, 0f, 0f,
                -s * sy, c * sy, 0f, 0f,
                0f, 0f, 1f, 0f,
                obj.location.x, obj.location.y, 0f, 1f,
            ),
        )
    }

    /** Transforms a local-space point [p] into world space using [obj]'s live transform. */
    fun localToWorld(obj: GpObject, p: Vec2): Vec2 =
        transformPoint(p, Vec2.ZERO, obj.scale.x, obj.scale.y, obj.rotation) + obj.location

    /** Transforms a world-space point [p] into [obj]'s local space. */
    fun worldToLocal(obj: GpObject, p: Vec2): Vec2 {
        val rad = -obj.rotation * kotlin.math.PI / 180.0
        val c = kotlin.math.cos(rad).toFloat()
        val s = kotlin.math.sin(rad).toFloat()
        // Inverse: translate by -location, then un-rotate, then un-scale.
        val dx = (p.x - obj.location.x)
        val dy = (p.y - obj.location.y)
        val ux = dx * c - dy * s
        val uy = dx * s + dy * c
        return Vec2(ux / sx(obj), uy / sy(obj))
    }

    private fun sx(obj: GpObject) = if (obj.scale.x == 0f) 1f else obj.scale.x
    private fun sy(obj: GpObject) = if (obj.scale.y == 0f) 1f else obj.scale.y

    /**
     * Axis-aligned local bounds of every drawing in an object's layers (raw
     * stroke points, before the object's live transform). Reference layers are
     * skipped because their bitmap placement is independent of strokes. Used by
     * the transform UI as the object's intrinsic reference; rendering applies
     * [objectModelMatrix] live instead of baking into points.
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
     * Material id resolved from [stroke] through its owning object's ordered
     * material slots. [stroke.materialSlot] indexes
     * [GpObject.materialIds]; when the slot is missing or out of range it
     * falls back to slot 0, and when the object has no slots it falls back to
     * null (the caller should then use the document's first material).
     */
    fun materialIdFor(layer: Layer, stroke: Stroke): Long? {
        val obj = gpObjectOf(layer) ?: return null
        if (obj.materialIds.isEmpty()) return null
        // Out-of-range slots fall back to slot 0 so geometry never points at a gap.
        val slot = if (stroke.materialSlot < 0 || stroke.materialSlot >= obj.materialIds.size) 0 else stroke.materialSlot
        return obj.materialIds[slot]
    }

    /** The resolved material for [stroke], falling back to the document's first material. */
    fun materialFor(layer: Layer, stroke: Stroke): Material? =
        materialIdFor(layer, stroke)?.let(::material) ?: materials.firstOrNull()

    fun material(id: Long): Material? = materials.firstOrNull { it.id == id }

    /** True when any drawing stroke in [obj] resolves to [materialId] through its slots. */
    fun objectUsesMaterial(obj: GpObject, materialId: Long): Boolean =
        obj.layers.any { member ->
            allStrokesOf(member).any { stroke ->
                materialIdFor(member, stroke) == materialId
            }
        }

    /** Rewrites [obj]'s stored stroke slots after a slot was removed at [removedIndex]. */
    private fun remapSlotsAfterRemoval(obj: GpObject, removedIndex: Int): GpObject {
        fun remap(stroke: Stroke): Stroke {
            var slot = stroke.materialSlot
            if (slot == removedIndex) {
                slot = max(0, removedIndex - 1)
            } else if (slot > removedIndex) {
                slot = slot - 1
            }
            return stroke.copy(materialSlot = slot)
        }
        return obj.copy(layers = obj.layers.map { layer ->
            if (layer.drawings.isEmpty()) {
                layer.copy(strokes = layer.strokes.map(::remap))
            } else {
                layer.copy(
                    drawings = layer.drawings.map { key ->
                        key.copy(strokes = key.strokes.map(::remap))
                    },
                )
            }
        })
    }

    /** Removes [materialId] from every object's ordered slots and remaps strokes that pointed at it. */
    fun removeMaterial(materialId: Long): Document {
        if (materials.size <= 1) return this
        var changed = false
        val nextObjects = objects.map { obj ->
            val index = obj.materialIds.indexOfFirst { it == materialId }
            if (index < 0) obj else {
                changed = true
                remapSlotsAfterRemoval(obj.copy(materialIds = obj.materialIds.filterNot { it == materialId }), index)
            }
        }
        return if (!changed) this else copy(
            materials = materials.filterNot { it.id == materialId },
            objects = nextObjects,
        )
    }

    /** Removes the ordered material slot at [removedIndex] on [objectId], remapping every stroke in that object that referenced it. */
    fun removeMaterialSlot(objectId: Long, removedIndex: Int): Document {
        val obj = gpObject(objectId) ?: return this
        if (removedIndex < 0 || removedIndex >= obj.materialIds.size) return this
        val nextIds = obj.materialIds.filterIndexed { index, _ -> index != removedIndex }
        val remapped = remapSlotsAfterRemoval(obj.copy(materialIds = nextIds), removedIndex)
        return copy(objects = objects.map { if (it.id == objectId) remapped else obj })
    }

    /**
     * Valid mask entries of [layer], in list order: self references, masks that
     * no longer exist, masks on layers of a different owning object, and
     * duplicates are dropped; the list is capped to [MAX_LAYER_MASKS] stencil
     * bits. Invert/enabled flags are kept.
     */
    fun masksOf(layer: Layer): List<LayerMask> {
        val owner = gpObjectOf(layer)
        return layer.masks
            .asSequence()
            .filter { it.layerId != layer.id }
            .filter { this.layer(it.layerId) != null }
            .filter { owner == null || gpObjectOf(this.layer(it.layerId)!!) == owner }
            .distinctBy { it.layerId }
            .take(MAX_LAYER_MASKS)
            .toList()
    }

    /**
     * Layers that make up the same object as [layer]: the only valid mask
     * candidates for [layer].
     */
    fun objectLayersOf(layer: Layer): List<Layer> =
        gpObjectOf(layer)?.layers ?: listOf(layer)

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

        // Resolve each stroke's material through its owning object's slots so
        // the material-lock check matches rendering.
        val strokeMaterialId = HashMap<Long, Long>()
        for (layer in layers) {
            for (stroke in allStrokesOf(layer)) {
                materialIdFor(layer, stroke)?.let { strokeMaterialId[stroke.id] = it }
            }
        }
        fun materialLocked(stroke: Stroke): Boolean =
            strokeMaterialId[stroke.id]?.let { material(it)?.locked == true } == true

        fun move(list: List<Stroke>): List<Stroke> {
            val selectedPoints = list
                .filter { it.id in ids && !materialLocked(it) }
                .map { it.expandedPoints() }
                .toSet()
            return list.map { stroke ->
                val followsBoundary = stroke.fillOnly && stroke.points in selectedPoints
                val movable = (stroke.id in ids || followsBoundary) && !materialLocked(stroke)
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
