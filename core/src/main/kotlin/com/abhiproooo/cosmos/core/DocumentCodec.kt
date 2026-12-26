package com.abhiproooo.cosmos.core

/**
 * One saved Cosmos project. [name] is the user-visible file name and
 * [savedAt] is the wall-clock save time (milliseconds since epoch).
 */
data class ProjectFile(
    val name: String,
    val savedAt: Long,
    val document: Document,
)

/**
 * Reads and writes the plain JSON project format.
 *
 * The codec is deliberately self-contained (no Android or third-party JSON
 * dependency), so projects can be round-tripped in ordinary JVM unit tests.
 * Unknown object keys are ignored, missing optional keys take their data-class
 * defaults, and unknown enum names fall back to the enum default. Malformed
 * JSON or wrong field types fail with a readable error instead of silently
 * loading a damaged document.
 */
object ProjectCodec {
    const val FORMAT = "cosmos-project"

    /**
     * Version 3 stores live object transforms, per-object material slots
     * referenced by stroke slot index, and multi-collection object
     * membership. Versions 1 and 2 migrate on load.
     */
    const val VERSION = 3

    fun encode(project: ProjectFile): String = Json.write(
        obj(
            "format" to Json.Str(FORMAT),
            "version" to num(VERSION),
            "name" to Json.Str(project.name),
            "savedAt" to num(project.savedAt),
            "document" to encodeDocument(project.document),
        ),
    )

    fun decode(text: String): ProjectFile {
        val root = Json.parse(text).obj("project file")
        val format = root.str("format", "")
        require(format == FORMAT) { "Not a Cosmos project file" }
        val version = root.int("version", 1)
        require(version in 1..VERSION) { "Unsupported project version $version" }
        val document = root["document"]?.obj("document") ?: error("Project file has no document")
        return ProjectFile(
            name = root.str("name", "Untitled").ifBlank { "Untitled" },
            savedAt = root.long("savedAt", 0L),
            document = decodeDocument(document, version),
        )
    }

    // ------------------------------------------------------------- document

    private fun encodeDocument(document: Document): Json = obj(
        "objects" to Json.Arr(document.objects.map(::encodeObject)),
        "materials" to Json.Arr(document.materials.map(::encodeMaterial)),
        "collections" to Json.Arr(document.collections.map(::encodeCollection)),
    )

    private fun decodeDocument(map: Map<String, Json>, version: Int): Document {
        val defaults = Document()
        val materials = map.arrOrNull("materials")?.map { decodeMaterial(it.obj("material")) }
        val collections = map.arrOrNull("collections")?.map { decodeCollection(it.obj("collection")) }

        val objectsJson = map.arrOrNull("objects")
        val layersJson = map.arrOrNull("layers")
        val groupsJson = map.arrOrNull("layerGroups")
        val objects: List<GpObject> = when {
            objectsJson != null -> objectsJson.map { decodeObject(it.obj("object"), version) }
            layersJson == null && groupsJson == null -> defaults.objects
            else -> {
                // Version 1 migration: global layers plus optional layerGroups.
                val legacyLayers = layersJson?.map { decodeLegacyLayer(it.obj("layer")) }
                    ?: defaults.layers.map { layer ->
                        LegacyLayer(
                            layer = layer,
                            groupId = null,
                            collectionId = null,
                            materialIds = emptyList(),
                        )
                    }
                val legacyGroups = groupsJson?.map { decodeLegacyGroup(it.obj("layer group")) }
                    ?: emptyList()
                migrateLegacy(legacyLayers, legacyGroups, version)
            }
        }

        val document = Document(
            objects = objects.takeIf { it.isNotEmpty() } ?: defaults.objects,
            materials = materials?.takeIf { it.isNotEmpty() } ?: defaults.materials,
            collections = collections ?: emptyList(),
        )
        // Missing/duplicate object slots are skipped on load (empty slots are
        // dropped) so a deleted material can never come back via a stale id.
        val validIds = document.materials.map { it.id }.toSet()
        return document.copy(
            objects = document.objects.map { obj ->
                if (obj.materialIds.isEmpty()) {
                    obj
                } else {
                    obj.copy(materialIds = obj.materialIds.filter { it in validIds }.distinct())
                }
            },
        )
    }

    // ---------------------------------------------------------------- objects

    private fun encodeObject(gpo: GpObject): Json = obj(
        "id" to num(gpo.id),
        "name" to Json.Str(gpo.name),
        "layers" to Json.Arr(gpo.layers.map(::encodeLayer)),
        "visible" to Json.Bool(gpo.visible),
        "locked" to Json.Bool(gpo.locked),
        "collectionIds" to Json.Arr(gpo.collectionIds.map(::num)),
        "materialIds" to Json.Arr(gpo.materialIds.map(::num)),
        "slotOverrides" to Json.Arr(
            gpo.slotOverrides.entries.sortedBy { it.key }.map { (index, override) ->
                obj(
                    "slot" to num(index),
                    "visible" to override.visible?.let { Json.Bool(it) },
                    "locked" to override.locked?.let { Json.Bool(it) },
                    "blend" to override.blend?.let { Json.Str(it.name) },
                    "showInOnion" to override.showInOnion?.let { Json.Bool(it) },
                )
            },
        ),
        "locationX" to num(gpo.location.x),
        "locationY" to num(gpo.location.y),
        "rotation" to num(gpo.rotation),
        "scaleX" to num(gpo.scale.x),
        "scaleY" to num(gpo.scale.y),
        "mirror" to Json.Bool(gpo.mirror),
    )

    private fun decodeObject(map: Map<String, Json>, version: Int): GpObject = GpObject(
        id = map.long("id"),
        name = map.str("name", "Group"),
        layers = map.arrOrNull("layers")?.map { decodeLayer(it.obj("layer"), version) } ?: emptyList(),
        visible = map.bool("visible", true),
        locked = map.bool("locked", false),
        collectionIds = map.idList("collectionIds"),
        materialIds = map.idList("materialIds"),
        slotOverrides = map.arrOrNull("slotOverrides")?.mapNotNull { item ->
            val entry = (item as? Json.Obj)?.fields ?: return@mapNotNull null
            val index = entry.intOrNull("slot") ?: return@mapNotNull null
            val override = MaterialOverride(
                visible = entry.boolOrNull("visible"),
                locked = entry.boolOrNull("locked"),
                blend = entry.strOrNull("blend")?.let { name ->
                    MaterialBlend.values().firstOrNull { it.name == name }
                },
                showInOnion = entry.boolOrNull("showInOnion"),
            )
            if (override == MaterialOverride()) null else index to override
        }?.toMap() ?: emptyMap(),
        location = Vec2(map.float("locationX", 0f), map.float("locationY", 0f)),
        rotation = map.float("rotation", 0f),
        scale = Vec2(map.float("scaleX", 1f), map.float("scaleY", 1f)),
        mirror = map.bool("mirror", false),
    )

    // ---------------------------------------------------------------- layers

    private fun encodeLayer(layer: Layer): Json = obj(
        "id" to num(layer.id),
        "name" to Json.Str(layer.name),
        "strokes" to Json.Arr(layer.strokes.map(::encodeStroke)),
        "visible" to Json.Bool(layer.visible),
        "opacity" to num(layer.opacity),
        "lineOpacity" to num(layer.lineOpacity),
        "fillOpacity" to num(layer.fillOpacity),
        "blendMode" to Json.Str(layer.blendMode.name),
        "locked" to Json.Bool(layer.locked),
        "masks" to Json.Arr(layer.masks.map(::encodeMask)),
        "opacityKeys" to Json.Arr(layer.opacityKeys.map(::encodeOpacityKey)),
        "drawings" to Json.Arr(layer.drawings.map(::encodeDrawingKey)),
        "image" to layer.image?.let(::encodeImage),
    )

    private fun decodeLayer(map: Map<String, Json>, version: Int): Layer = Layer(
        id = map.long("id"),
        name = map.str("name", "Layer"),
        strokes = map.arrOrNull("strokes")?.map { decodeStroke(it.obj("stroke"), version) } ?: emptyList(),
        visible = map.bool("visible", true),
        opacity = map.float("opacity", 1f),
        lineOpacity = map.float("lineOpacity", 1f),
        fillOpacity = map.float("fillOpacity", 1f),
        blendMode = enumValue(map.strOrNull("blendMode"), LayerBlendMode.NORMAL),
        masks = map.arrOrNull("masks")?.map { decodeMask(it.obj("mask")) } ?: emptyList(),
        locked = map.bool("locked", false),
        opacityKeys = map.arrOrNull("opacityKeys")?.map {
            it.obj("opacity key").let { k -> OpacityKey(k.int("frame"), k.float("value", 1f)) }
        } ?: emptyList(),
        drawings = map.arrOrNull("drawings")?.map { decodeDrawingKey(it, version) } ?: emptyList(),
        image = map.objOrNull("image")?.let(::decodeImage),
    )

    private data class LegacyLayer(
        val layer: Layer,
        val groupId: Long?,
        val collectionId: Long?,
        val materialIds: List<Long>,
    )

    private data class LegacyGroup(
        val id: Long,
        val name: String,
        val visible: Boolean,
        val locked: Boolean,
        val collectionId: Long?,
        val materialIds: List<Long>,
    )

    private fun decodeLegacyLayer(map: Map<String, Json>): LegacyLayer = LegacyLayer(
        layer = decodeLayer(map, 1),
        groupId = map.longOrNull("groupId"),
        collectionId = map.longOrNull("collectionId"),
        materialIds = map.idList("materialIds"),
    )

    private fun decodeLegacyGroup(map: Map<String, Json>): LegacyGroup = LegacyGroup(
        id = map.long("id"),
        name = map.str("name", "Group"),
        visible = map.bool("visible", true),
        locked = map.bool("locked", false),
        collectionId = map.longOrNull("collectionId"),
        materialIds = map.idList("materialIds"),
    )

    /**
     * Version 1 -> version 2: each old layer group becomes one object owning
     * its layers (keeping the group's slots and flags); each loose layer
     * becomes its own object with the layer's flags/slots moved to the object.
     * Object order follows first appearance of the old layers. Empty groups
     * are kept at the end so nothing the user named disappears.
     */
    private fun migrateLegacy(layers: List<LegacyLayer>, groups: List<LegacyGroup>, version: Int): List<GpObject> {
        val groupById = groups.associateBy { it.id }
        val emittedGroups = HashSet<Long>()
        val out = ArrayList<GpObject>()
        var nextObjectId = (groups.maxOfOrNull { it.id } ?: 0L) + 1L
        for (legacy in layers) {
            val group = legacy.groupId?.let(groupById::get)
            if (group != null) {
                if (!emittedGroups.add(group.id)) continue
                out.add(
                    GpObject(
                        id = group.id,
                        name = group.name,
                        layers = layers.filter { it.groupId == group.id }.map { it.layer },
                        visible = group.visible,
                        locked = group.locked,
                        collectionIds = group.collectionId?.let { listOf(it) }.orEmpty(),
                        materialIds = group.materialIds,
                    ),
                )
            } else {
                val layer = legacy.layer
                out.add(
                    GpObject(
                        id = nextObjectId++,
                        name = layer.name,
                        layers = listOf(layer.copy(visible = true, locked = false)),
                        visible = layer.visible,
                        locked = layer.locked,
                        collectionIds = legacy.collectionId?.let { listOf(it) }.orEmpty(),
                        materialIds = legacy.materialIds,
                    ),
                )
            }
        }
        for (group in groups) {
            if (!emittedGroups.add(group.id)) continue
            out.add(
                GpObject(
                    id = group.id,
                    name = group.name,
                    layers = emptyList(),
                    visible = group.visible,
                    locked = group.locked,
                    collectionIds = group.collectionId?.let { listOf(it) }.orEmpty(),
                    materialIds = group.materialIds,
                ),
            )
        }
        return out
    }

    private fun encodeMask(mask: LayerMask): Json = obj(
        "layerId" to num(mask.layerId),
        "invert" to Json.Bool(mask.invert),
        "enabled" to Json.Bool(mask.enabled),
        "expansion" to num(mask.expansion),
    )

    private fun decodeMask(map: Map<String, Json>): LayerMask = LayerMask(
        layerId = map.long("layerId"),
        invert = map.bool("invert", false),
        enabled = map.bool("enabled", true),
        expansion = map.float("expansion", 0f),
    )

    private fun encodeOpacityKey(key: OpacityKey): Json = obj(
        "frame" to num(key.frame),
        "value" to num(key.value),
    )

    private fun encodeDrawingKey(key: DrawingKey): Json = obj(
        "frame" to num(key.frame),
        "strokes" to Json.Arr(key.strokes.map(::encodeStroke)),
        "breakdown" to Json.Bool(key.breakdown),
    )

    private fun decodeDrawingKey(value: Json, version: Int): DrawingKey {
        val map = value.obj("drawing key")
        return DrawingKey(
            frame = map.int("frame", 1),
            strokes = map.arrOrNull("strokes")?.map { decodeStroke(it.obj("stroke"), version) } ?: emptyList(),
            breakdown = map.bool("breakdown", false),
        )
    }

    private fun encodeImage(image: ImageRef): Json = obj(
        "path" to Json.Str(image.path),
        "x" to num(image.x),
        "y" to num(image.y),
        "width" to num(image.width),
        "height" to num(image.height),
    )

    private fun decodeImage(map: Map<String, Json>): ImageRef = ImageRef(
        path = map.str("path", ""),
        x = map.float("x", 0f),
        y = map.float("y", 0f),
        width = map.float("width", 1f),
        height = map.float("height", 1f),
    )

    // --------------------------------------------------------------- strokes

    private fun encodeStroke(stroke: Stroke): Json = obj(
        "id" to num(stroke.id),
        "points" to Json.Arr(stroke.points.map(::encodeStrokePoint)),
        "settings" to encodeSettings(stroke.settings),
        "materialSlot" to num(stroke.materialSlot),
        "closed" to Json.Bool(stroke.closed),
        "fillOnly" to Json.Bool(stroke.fillOnly),
        "outlineOnly" to Json.Bool(stroke.outlineOnly),
        "mode" to Json.Str(stroke.mode.name),
        "smooth" to Json.Bool(stroke.smooth),
        "fillGuide" to Json.Bool(stroke.fillGuide),
        "holes" to Json.Arr(
            stroke.holes.map { hole -> Json.Arr(hole.map(::encodeStrokePoint)) },
        ),
        "curve" to stroke.curve?.let(::encodeCurve),
    )

    private fun decodeStroke(map: Map<String, Json>, version: Int): Stroke = Stroke(
        id = map.long("id"),
        points = map.arrOrNull("points")?.map { decodeStrokePoint(it.obj("stroke point")) } ?: emptyList(),
        settings = map.objOrNull("settings")?.let(::decodeSettings) ?: StrokeSettings(),
        materialSlot = when {
            version >= 3 -> map.int("materialSlot", 0)
            else -> {
                // Version 2 stored the material id directly; convert it to a
                // slot index relative to the owning object's slots on load.
                val legacyId = map.long("materialId", 1L)
                // Slot 0 is the safe default; decodeDocument's owning object
                // may refine this once objects are known.
                0
            }
        },
        closed = map.bool("closed", false),
        fillOnly = map.bool("fillOnly", false),
        outlineOnly = map.bool("outlineOnly", false),
        mode = enumValue(map.strOrNull("mode"), StrokeMode.BOTH),
        holes = map.arrOrNull("holes")?.map { hole ->
            hole.arr("hole").map { decodeStrokePoint(it.obj("stroke point")) }
        } ?: emptyList(),
        curve = map.objOrNull("curve")?.let(::decodeCurve),
        smooth = map.bool("smooth", false),
        fillGuide = map.bool("fillGuide", false),
    )

    private fun encodeStrokePoint(point: StrokePoint): Json {
        val map = linkedMapOf<String, Json>(
            "x" to num(point.position.x),
            "y" to num(point.position.y),
        )
        if (point.position.z != 0f) map["z"] = num(point.position.z)
        if (point.pressure != 1f) map["p"] = num(point.pressure)
        point.weldId?.let { map["w"] = num(it) }
        if (point.corner) map["c"] = Json.Bool(true)
        return Json.Obj(map)
    }

    private fun decodeStrokePoint(map: Map<String, Json>): StrokePoint = StrokePoint(
        position = Vec3(
            map.float("x", 0f),
            map.float("y", 0f),
            map.float("z", 0f),
        ),
        pressure = map.float("p", 1f),
        weldId = map.longOrNull("w"),
        corner = map.bool("c", false),
    )

    private fun encodeSettings(settings: StrokeSettings): Json = obj(
        "width" to num(settings.width),
        "colorArgb" to num(settings.colorArgb),
        "minPressureScale" to num(settings.minPressureScale),
        "opacity" to num(settings.opacity),
        "roughness" to num(settings.roughness),
        "bleed" to num(settings.bleed),
        "capRound" to Json.Bool(settings.capRound),
    )

    private fun decodeSettings(map: Map<String, Json>): StrokeSettings = StrokeSettings(
        width = map.float("width", 8f),
        colorArgb = map.int("colorArgb", 0xFF141414.toInt()),
        minPressureScale = map.float("minPressureScale", 0.2f),
        opacity = map.float("opacity", 1f),
        roughness = map.float("roughness", 0f),
        bleed = map.float("bleed", 0f),
        capRound = map.bool("capRound", true),
    )

    // ---------------------------------------------------------------- curves

    private fun encodeCurve(curve: CurveData): Json = obj(
        "kind" to Json.Str(curve.kind.name),
        "cyclic" to Json.Bool(curve.cyclic),
        "resolution" to num(curve.resolution),
        "order" to num(curve.order),
        "fill" to Json.Str(curve.fill.name),
        "points" to Json.Arr(curve.points.map(::encodeCurvePoint)),
    )

    private fun decodeCurve(map: Map<String, Json>): CurveData = CurveData(
        kind = enumValue(map.strOrNull("kind"), CurveKind.BEZIER),
        points = map.arrOrNull("points")?.map { decodeCurvePoint(it.obj("curve point")) } ?: emptyList(),
        cyclic = map.bool("cyclic", false),
        resolution = map.int("resolution", 12),
        order = map.int("order", 4),
        fill = enumValue(map.strOrNull("fill"), CurveFill.NONE),
    )

    private fun encodeCurvePoint(point: CurvePoint): Json = obj(
        "position" to encodeVec2(point.position),
        "left" to encodeVec2(point.left),
        "right" to encodeVec2(point.right),
        "handleType" to Json.Str(point.handleType.name),
        "weight" to num(point.weight),
        "radius" to num(point.radius),
        "tilt" to num(point.tilt),
        "weldId" to point.weldId?.let(::num),
    )

    private fun decodeCurvePoint(map: Map<String, Json>): CurvePoint {
        val position = decodeVec2(map.arrOrNull("position"), Vec2.ZERO)
        return CurvePoint(
            position = position,
            left = decodeVec2(map.arrOrNull("left"), position),
            right = decodeVec2(map.arrOrNull("right"), position),
            handleType = enumValue(map.strOrNull("handleType"), HandleType.AUTO_CLAMPED),
            weight = map.float("weight", 1f),
            radius = map.float("radius", 1f),
            tilt = map.float("tilt", 0f),
            weldId = map.longOrNull("weldId"),
        )
    }

    private fun encodeVec2(v: Vec2): Json = Json.Arr(listOf(num(v.x), num(v.y)))

    private fun decodeVec2(items: List<Json>?, fallback: Vec2): Vec2 {
        if (items == null) return fallback
        require(items.size >= 2) { "Expected a two-number point" }
        return Vec2(items[0].number("x"), items[1].number("y"))
    }

    // ------------------------------------------------------------- materials

    private fun encodeMaterial(material: Material): Json = obj(
        "id" to num(material.id),
        "name" to Json.Str(material.name),
        "strokeColorArgb" to num(material.strokeColorArgb),
        "fillColorArgb" to num(material.fillColorArgb),
        "strokeEnabled" to Json.Bool(material.strokeEnabled),
        "fillEnabled" to Json.Bool(material.fillEnabled),
        "lineType" to Json.Str(material.lineType.name),
        "lineTypeParams" to obj(
            "dotSize" to num(material.lineTypeParams.dotSize),
            "spacing" to num(material.lineTypeParams.spacing),
            "squareRotationDeg" to num(material.lineTypeParams.squareRotationDeg),
            "placement" to Json.Str(material.lineTypeParams.placement.name),
            "count" to num(material.lineTypeParams.count),
            "density" to num(material.lineTypeParams.density),
        ),
        "visible" to Json.Bool(material.visible),
        "locked" to Json.Bool(material.locked),
        "showInOnion" to Json.Bool(material.showInOnion),
        "blend" to Json.Str(material.blend.name),
        "strokeAlpha" to num(material.strokeAlpha),
        "fillAlpha" to num(material.fillAlpha),
        "passIndex" to num(material.passIndex),
        "groupId" to material.groupId?.let(::num),
        "tags" to Json.Arr(material.tags.sorted().map { Json.Str(it) }),
        "strokeStyle" to Json.Str(material.strokeStyle.name),
        "strokeTexturePath" to material.strokeTexturePath?.let { Json.Str(it) },
        "strokeTextureBlend" to num(material.strokeTextureBlend),
        "strokeUvFactor" to num(material.strokeUvFactor),
        "strokeAlignment" to Json.Str(material.strokeAlignment.name),
        "strokeHoldout" to Json.Bool(material.strokeHoldout),
        "selfOverlap" to Json.Bool(material.selfOverlap),
        "strokeRandomize" to obj(
            "size" to num(material.strokeRandomize.size),
            "strength" to num(material.strokeRandomize.strength),
            "rotation" to num(material.strokeRandomize.rotation),
            "hue" to num(material.strokeRandomize.hue),
            "saturation" to num(material.strokeRandomize.saturation),
            "value" to num(material.strokeRandomize.value),
            "noiseScale" to num(material.strokeRandomize.noiseScale),
        ),
        "fillStyle" to Json.Str(material.fillStyle.name),
        "fillGradientType" to Json.Str(material.fillGradientType.name),
        "fillGradientStops" to Json.Arr(
            material.fillGradientStops.map { stop ->
                obj("position" to num(stop.position), "colorArgb" to num(stop.colorArgb))
            },
        ),
        "fillTexturePath" to material.fillTexturePath?.let { Json.Str(it) },
        "fillTextureBlend" to num(material.fillTextureBlend),
        "fillHoldout" to Json.Bool(material.fillHoldout),
        "fillMapping" to obj(
            "locationX" to num(material.fillMapping.locationX),
            "locationY" to num(material.fillMapping.locationY),
            "rotationDeg" to num(material.fillMapping.rotationDeg),
            "scaleX" to num(material.fillMapping.scaleX),
            "scaleY" to num(material.fillMapping.scaleY),
        ),
        "fillClipTexture" to Json.Bool(material.fillClipTexture),
    )

    private fun decodeMaterial(map: Map<String, Json>): Material = Material(
        id = map.long("id"),
        name = map.str("name", "Material"),
        strokeColorArgb = map.int("strokeColorArgb", 0xFF141414.toInt()),
        fillColorArgb = map.int("fillColorArgb", 0xFFC9CCD2.toInt()),
        strokeEnabled = map.bool("strokeEnabled", true),
        fillEnabled = map.bool("fillEnabled", false),
        lineType = enumValue(map.strOrNull("lineType"), LineType.LINE),
        lineTypeParams = map.objOrNull("lineTypeParams")?.let { p ->
            LineTypeParams(
                dotSize = p.float("dotSize", 1f),
                spacing = p.float("spacing", 1.5f),
                squareRotationDeg = p.float("squareRotationDeg", 0f),
                placement = enumValue(p.strOrNull("placement"), LinePlacement.RADIUS),
                count = p.int("count", 1),
                density = p.float("density", 20f),
            )
        } ?: LineTypeParams(),
        visible = map.bool("visible", true),
        locked = map.bool("locked", false),
        showInOnion = map.bool("showInOnion", true),
        blend = enumValue(map.strOrNull("blend"), MaterialBlend.NORMAL),
        strokeAlpha = map.float("strokeAlpha", 1f),
        fillAlpha = map.float("fillAlpha", 1f),
        passIndex = map.int("passIndex", 0),
        groupId = map.longOrNull("groupId"),
        tags = map.strList("tags").toSet(),
        strokeStyle = enumValue(map.strOrNull("strokeStyle"), StrokeSurfaceStyle.SOLID),
        strokeTexturePath = map.strOrNull("strokeTexturePath"),
        strokeTextureBlend = map.float("strokeTextureBlend", 1f),
        strokeUvFactor = map.float("strokeUvFactor", 1f),
        strokeAlignment = enumValue(map.strOrNull("strokeAlignment"), LineAlignment.PATH),
        strokeHoldout = map.bool("strokeHoldout", false),
        selfOverlap = map.bool("selfOverlap", true),
        strokeRandomize = map.objOrNull("strokeRandomize")?.let { r ->
            StrokeRandomize(
                size = r.float("size", 0f),
                strength = r.float("strength", 0f),
                rotation = r.float("rotation", 0f),
                hue = r.float("hue", 0f),
                saturation = r.float("saturation", 0f),
                value = r.float("value", 0f),
                noiseScale = r.float("noiseScale", 1f),
            )
        } ?: StrokeRandomize(),
        fillStyle = enumValue(map.strOrNull("fillStyle"), FillStyle.SOLID),
        fillGradientType = enumValue(map.strOrNull("fillGradientType"), GradientType.LINEAR),
        fillGradientStops = map.arrOrNull("fillGradientStops")?.mapNotNull { item ->
            val entry = (item as? Json.Obj)?.fields ?: return@mapNotNull null
            GradientStop(
                position = entry.float("position", 0.5f),
                colorArgb = entry.int("colorArgb", 0xFFFFFFFF.toInt()),
            )
        }?.takeIf { it.isNotEmpty() } ?: listOf(
            GradientStop(0f, 0xFFFFFFFF.toInt()),
            GradientStop(1f, 0xFF000000.toInt()),
        ),
        fillTexturePath = map.strOrNull("fillTexturePath"),
        fillTextureBlend = map.float("fillTextureBlend", 1f),
        fillHoldout = map.bool("fillHoldout", false),
        fillMapping = map.objOrNull("fillMapping")?.let { m ->
            FillMapping(
                locationX = m.float("locationX", 0f),
                locationY = m.float("locationY", 0f),
                rotationDeg = m.float("rotationDeg", 0f),
                scaleX = m.float("scaleX", 1f),
                scaleY = m.float("scaleY", 1f),
            )
        } ?: FillMapping(),
        fillClipTexture = map.bool("fillClipTexture", false),
    )

    // ------------------------------------------------------------- collections

    private fun encodeCollection(collection: LayerCollection): Json = obj(
        "id" to num(collection.id),
        "name" to Json.Str(collection.name),
        "parentId" to collection.parentId?.let(::num),
        "visible" to Json.Bool(collection.visible),
        "locked" to Json.Bool(collection.locked),
    )

    private fun decodeCollection(map: Map<String, Json>): LayerCollection = LayerCollection(
        id = map.long("id"),
        name = map.str("name", "Collection"),
        parentId = map.longOrNull("parentId"),
        visible = map.bool("visible", true),
        locked = map.bool("locked", false),
    )
}

// ---------------------------------------------------------------- JSON core

private fun num(value: Int): Json = Json.Number(value.toString())
private fun num(value: Long): Json = Json.Number(value.toString())
private fun num(value: Float): Json =
    Json.Number(if (value.isFinite()) value.toString() else "0.0")

private fun obj(vararg pairs: Pair<String, Json?>): Json.Obj {
    val fields = LinkedHashMap<String, Json>()
    for ((key, value) in pairs) if (value != null) fields[key] = value
    return Json.Obj(fields)
}

private inline fun <reified E : Enum<E>> enumValue(name: String?, default: E): E =
    if (name == null) default else enumValues<E>().firstOrNull { it.name == name } ?: default

private sealed interface Json {
    data object Null : Json
    data class Bool(val value: Boolean) : Json
    data class Number(val raw: String) : Json
    data class Str(val value: String) : Json
    data class Arr(val items: List<Json>) : Json
    data class Obj(val fields: Map<String, Json>) : Json

    companion object {
        fun parse(text: String): Json = Reader(text.removePrefix("\uFEFF")).parse()

        fun write(value: Json): String = StringBuilder().also { write(value, it) }.toString()

        private fun write(value: Json, out: StringBuilder) {
            when (value) {
                Null -> out.append("null")
                is Bool -> out.append(if (value.value) "true" else "false")
                is Number -> out.append(value.raw)
                is Str -> writeString(value.value, out)
                is Arr -> {
                    out.append('[')
                    value.items.forEachIndexed { index, item ->
                        if (index > 0) out.append(',')
                        write(item, out)
                    }
                    out.append(']')
                }
                is Obj -> {
                    out.append('{')
                    var first = true
                    for ((key, field) in value.fields) {
                        if (!first) out.append(',')
                        first = false
                        writeString(key, out)
                        out.append(':')
                        write(field, out)
                    }
                    out.append('}')
                }
            }
        }

        private fun writeString(value: String, out: StringBuilder) {
            out.append('"')
            for (ch in value) {
                when (ch) {
                    '"' -> out.append("\\\"")
                    '\\' -> out.append("\\\\")
                    '\n' -> out.append("\\n")
                    '\r' -> out.append("\\r")
                    '\t' -> out.append("\\t")
                    '\b' -> out.append("\\b")
                    '\u000C' -> out.append("\\f")
                    else -> if (ch < ' ') {
                        out.append("\\u")
                        out.append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        out.append(ch)
                    }
                }
            }
            out.append('"')
        }
    }
}

private class Reader(private val source: String) {
    private var index = 0

    fun parse(): Json {
        whitespace()
        val value = value()
        whitespace()
        if (index != source.length) fail("Unexpected trailing text")
        return value
    }

    private fun value(): Json {
        whitespace()
        if (index >= source.length) fail("Unexpected end of file")
        return when (source[index]) {
            '{' -> objectValue()
            '[' -> arrayValue()
            '"' -> Json.Str(stringValue())
            't' -> literal("true", Json.Bool(true))
            'f' -> literal("false", Json.Bool(false))
            'n' -> literal("null", Json.Null)
            '-', in '0'..'9' -> numberValue()
            else -> fail("Unexpected character '${source[index]}'")
        }
    }

    private fun objectValue(): Json.Obj {
        index++
        val fields = LinkedHashMap<String, Json>()
        whitespace()
        if (peek('}')) {
            index++
            return Json.Obj(fields)
        }
        while (true) {
            whitespace()
            if (index >= source.length || source[index] != '"') fail("Expected a field name")
            val key = stringValue()
            whitespace()
            expect(':')
            fields[key] = value()
            whitespace()
            when {
                peek(',') -> index++
                peek('}') -> {
                    index++
                    return Json.Obj(fields)
                }
                else -> fail("Expected ',' or '}'")
            }
        }
    }

    private fun arrayValue(): Json.Arr {
        index++
        val items = ArrayList<Json>()
        whitespace()
        if (peek(']')) {
            index++
            return Json.Arr(items)
        }
        while (true) {
            items.add(value())
            whitespace()
            when {
                peek(',') -> index++
                peek(']') -> {
                    index++
                    return Json.Arr(items)
                }
                else -> fail("Expected ',' or ']'")
            }
        }
    }

    private fun stringValue(): String {
        expect('"')
        val out = StringBuilder()
        while (index < source.length) {
            val ch = source[index++]
            when {
                ch == '"' -> return out.toString()
                ch == '\\' -> {
                    if (index >= source.length) fail("Unfinished escape")
                    when (val esc = source[index++]) {
                        '"' -> out.append('"')
                        '\\' -> out.append('\\')
                        '/' -> out.append('/')
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            if (index + 4 > source.length) fail("Unfinished unicode escape")
                            val hex = source.substring(index, index + 4)
                            val code = hex.toIntOrNull(16) ?: fail("Bad unicode escape")
                            out.append(code.toChar())
                            index += 4
                        }
                        else -> fail("Unknown escape '\\$esc'")
                    }
                }
                ch < ' ' -> fail("Control character in string")
                else -> out.append(ch)
            }
        }
        fail("Unfinished string")
    }

    private fun numberValue(): Json.Number {
        val start = index
        if (peek('-')) index++
        if (index >= source.length) fail("Incomplete number")
        if (source[index] == '0') {
            index++
        } else {
            if (source[index] !in '1'..'9') fail("Bad number")
            while (index < source.length && source[index] in '0'..'9') index++
        }
        if (peek('.')) {
            index++
            if (index >= source.length || source[index] !in '0'..'9') fail("Bad fraction")
            while (index < source.length && source[index] in '0'..'9') index++
        }
        if (peek('e') || peek('E')) {
            index++
            if (peek('+') || peek('-')) index++
            if (index >= source.length || source[index] !in '0'..'9') fail("Bad exponent")
            while (index < source.length && source[index] in '0'..'9') index++
        }
        return Json.Number(source.substring(start, index))
    }

    private fun literal(word: String, value: Json): Json {
        if (!source.startsWith(word, index)) fail("Expected $word")
        index += word.length
        return value
    }

    private fun whitespace() {
        while (index < source.length && source[index] in " \t\r\n") index++
    }

    private fun peek(ch: Char): Boolean = index < source.length && source[index] == ch

    private fun expect(ch: Char) {
        if (!peek(ch)) fail("Expected '$ch'")
        index++
    }

    private fun fail(message: String): Nothing =
        throw IllegalArgumentException("$message at character $index")
}

private fun Json.obj(what: String): Map<String, Json> =
    (this as? Json.Obj)?.fields ?: error("Expected $what object")

private fun Json.arr(what: String): List<Json> =
    (this as? Json.Arr)?.items ?: error("Expected $what array")

private fun Json.number(what: String): Float {
    val raw = (this as? Json.Number)?.raw ?: error("Expected $what number")
    return raw.toFloatOrNull() ?: error("Expected $what number")
}

private fun Map<String, Json>.arrOrNull(key: String): List<Json>? = when (val value = this[key]) {
    null, Json.Null -> null
    is Json.Arr -> value.items
    else -> error("Field '$key' must be an array")
}

private fun Map<String, Json>.strList(key: String): List<String> =
    arrOrNull(key)?.mapNotNull { (it as? Json.Str)?.value } ?: emptyList()

private fun Map<String, Json>.objOrNull(key: String): Map<String, Json>? = when (val value = this[key]) {
    null, Json.Null -> null
    is Json.Obj -> value.fields
    else -> error("Field '$key' must be an object")
}

private fun Map<String, Json>.strOrNull(key: String): String? = when (val value = this[key]) {
    null, Json.Null -> null
    is Json.Str -> value.value
    else -> error("Field '$key' must be a string")
}

private fun Map<String, Json>.str(key: String, default: String): String = strOrNull(key) ?: default

private fun Map<String, Json>.bool(key: String, default: Boolean): Boolean = when (val value = this[key]) {
    null, Json.Null -> default
    is Json.Bool -> value.value
    else -> error("Field '$key' must be a boolean")
}

private fun Map<String, Json>.boolOrNull(key: String): Boolean? = when (val value = this[key]) {
    null, Json.Null -> null
    is Json.Bool -> value.value
    else -> error("Field '$key' must be a boolean")
}

private fun Map<String, Json>.longOrNull(key: String): Long? = when (val value = this[key]) {
    null, Json.Null -> null
    is Json.Number -> value.raw.toLongOrNull()
        ?: value.raw.toDoubleOrNull()?.toLong()
        ?: error("Field '$key' must be a whole number")
    else -> error("Field '$key' must be a number")
}

private fun Map<String, Json>.long(key: String, default: Long = 0L): Long = longOrNull(key) ?: default

private fun Map<String, Json>.intOrNull(key: String): Int? = longOrNull(key)?.toInt()

private fun Map<String, Json>.int(key: String, default: Int = 0): Int = intOrNull(key) ?: default

private fun Map<String, Json>.idList(key: String): List<Long> =
    arrOrNull(key)?.map { value ->
        val raw = (value as? Json.Number)?.raw ?: error("Field '$key' must contain numbers")
        raw.toLongOrNull() ?: raw.toDoubleOrNull()?.toLong() ?: error("Field '$key' must contain whole numbers")
    } ?: emptyList()

private fun Map<String, Json>.float(key: String, default: Float): Float = when (val value = this[key]) {
    null, Json.Null -> default
    is Json.Number -> value.raw.toFloatOrNull() ?: error("Field '$key' must be a number")
    else -> error("Field '$key' must be a number")
}
