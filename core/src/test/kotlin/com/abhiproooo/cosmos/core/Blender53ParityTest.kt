package com.abhiproooo.cosmos.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Blender 5.3 Material/Fill parity coverage: per-slot overrides, new Material
 * fields and codec persistence, Delaunay and multi-seed fill, inverted fill,
 * gap modes, raster adjustments, stamps and gradient math.
 */
class Blender53ParityTest {

    private fun pt(x: Float, y: Float, z: Float = 0f) = StrokePoint(Vec3(x, y, z), 1f)

    private fun square(
        id: Long = 1L,
        x0: Float = 0f,
        y0: Float = 0f,
        x1: Float = 40f,
        y1: Float = 40f,
        closed: Boolean = true,
        guide: Boolean = false,
    ) = Stroke(
        id = id,
        points = listOf(pt(x0, y0), pt(x1, y0), pt(x1, y1), pt(x0, y1)),
        settings = StrokeSettings(width = 8f),
        closed = closed,
        fillGuide = guide,
    )

    private fun baseMaterial(id: Long = 1L) = Material(
        id = id,
        name = "MAT",
        strokeColorArgb = 0xFF141414.toInt(),
        fillColorArgb = 0xFFC9CCD2.toInt(),
        fillEnabled = true,
    )

    private fun docWith(
        material: Material,
        slotOverrides: Map<Int, MaterialOverride> = emptyMap(),
        strokes: List<Stroke> = listOf(square()),
    ): Pair<Document, GpObject> {
        val obj = GpObject(
            id = 10L,
            name = "Obj",
            materialIds = listOf(material.id),
            slotOverrides = slotOverrides,
            layers = listOf(Layer(id = 1L, name = "Layer", strokes = strokes)),
        )
        return Document(objects = listOf(obj), materials = listOf(material)) to obj
    }

    @Test
    fun `slot override changes visibility lock blend and onion without touching shared material`() {
        val material = baseMaterial()
        val override = MaterialOverride(
            visible = false,
            locked = true,
            blend = MaterialBlend.MULTIPLY,
            showInOnion = false,
        )
        val (doc, obj) = docWith(material, mapOf(0 to override))
        val stroke = obj.layers[0].strokes[0]
        val style = resolveStrokeStyle(doc, obj, stroke, obj.layers[0])
        assertFalse(style.drawsAnything)
        val resolved = style.material
        assertNotNull(resolved)
        assertEquals(false, resolved.visible)
        assertEquals(true, resolved.locked)
        assertEquals(MaterialBlend.MULTIPLY, resolved.blend)
        assertFalse(resolved.showInOnion)
        // Shared data-block untouched.
        assertEquals(material, doc.materials[0])
        // Null fields fall back to base data-block.
        val partial = applyMaterialOverride(material, MaterialOverride(blend = MaterialBlend.ERASE))
        assertTrue(partial.visible)
        assertFalse(partial.locked)
        assertEquals(MaterialBlend.ERASE, partial.blend)
        assertTrue(partial.showInOnion)
    }

    @Test
    fun `slot override round-trips through the project codec`() {
        val material = baseMaterial()
        val (doc, _) = docWith(
            material,
            mapOf(0 to MaterialOverride(visible = true, locked = true, blend = MaterialBlend.SCREEN, showInOnion = false)),
            strokes = listOf(square(guide = true)),
        )
        val project = ProjectFile("Overrides", 42L, doc)
        val decoded = ProjectCodec.decode(ProjectCodec.encode(project))
        val obj = decoded.document.gpObject(10L)!!
        assertEquals(
            MaterialOverride(visible = true, locked = true, blend = MaterialBlend.SCREEN, showInOnion = false),
            obj.slotOverrides[0],
        )
        assertTrue(decoded.document.objects[0].layers[0].strokes[0].fillGuide)
    }

    @Test
    fun `all Blender 53 surface fields and settings round-trip through the codec`() {
        val material = baseMaterial().copy(
            strokeStyle = StrokeSurfaceStyle.TEXTURE,
            strokeTexturePath = "/tmp/stroke.png",
            strokeTextureBlend = 0.35f,
            strokeUvFactor = 2.5f,
            strokeAlignment = LineAlignment.FIXED,
            strokeHoldout = true,
            selfOverlap = false,
            strokeRandomize = StrokeRandomize(0.1f, 0.2f, 0.3f, 0.4f, 0.5f, 0.6f, 3.2f),
            fillStyle = FillStyle.GRADIENT,
            fillGradientType = GradientType.RADIAL,
            fillGradientStops = listOf(
                GradientStop(0f, 0xFF112233.toInt()),
                GradientStop(0.6f, 0xFF445566.toInt()),
                GradientStop(1f, 0xFF778899.toInt()),
            ),
            fillTexturePath = "/tmp/fill.png",
            fillTextureBlend = 0.75f,
            fillHoldout = true,
            fillMapping = FillMapping(0.2f, -0.3f, 45f, 1.5f, 0.75f),
            fillClipTexture = true,
            passIndex = 7,
            lineTypeParams = LineTypeParams(
                dotSize = 1.2f,
                spacing = 2.5f,
                squareRotationDeg = 15f,
                placement = LinePlacement.COUNT,
                count = 9,
                density = 12f,
            ),
        )
        val decoded = ProjectCodec.decode(
            ProjectCodec.encode(ProjectFile("Fields", 1L, Document(materials = listOf(material)))),
        ).document.materials.single()
        assertEquals(material, decoded)
    }

    @Test
    fun `gradient math evaluates stops maps linear and radial and flips ramp`() {
        val material = baseMaterial().copy(
            fillStyle = FillStyle.GRADIENT,
            fillGradientType = GradientType.LINEAR,
            fillGradientStops = listOf(
                GradientStop(0f, 0xFFFF0000.toInt()),
                GradientStop(1f, 0xFF0000FF.toInt()),
            ),
        )
        val bounds = Polygons.Bounds(0f, 0f, 20f, 10f)
        assertEquals(0xFFFF0000.toInt(), fillVertexColor(material, Vec2(0f, 5f), bounds, 0xFF000000.toInt()))
        assertEquals(0xFF0000FF.toInt(), fillVertexColor(material, Vec2(20f, 5f), bounds, 0xFF000000.toInt()))
        val mid = fillVertexColor(material, Vec2(10f, 5f), bounds, 0xFF000000.toInt())
        val midRed = (mid ushr 16) and 0xFF
        val midBlue = mid and 0xFF
        assertTrue(abs(midRed - midBlue) <= 1)
        assertTrue(midRed in 127..128 && midBlue in 127..128)

        val flipped = flippedGradientStops(material.fillGradientStops)
        assertEquals(0f, flipped.first().position)
        assertEquals(0xFF0000FF.toInt(), flipped.first().colorArgb)

        val radial = material.copy(fillGradientType = GradientType.RADIAL)
        assertEquals(0f, fillGradientParameter(radial, Vec2(10f, 5f), bounds), 1e-4f)
        assertEquals(1f, fillGradientParameter(radial, Vec2(20f, 5f), bounds), 1e-4f)

        val scaled = material.copy(fillMapping = FillMapping(locationX = 0.5f, scaleX = 2f))
        // Center maps to (0 - 0.5) / 2 = -0.25, so linear t = 0.25.
        assertEquals(0.25f, fillGradientParameter(scaled, Vec2(10f, 5f), bounds), 1e-4f)
    }

    @Test
    fun `tessellated gradient fill bakes per-vertex ramp colors`() {
        val material = baseMaterial().copy(
            fillStyle = FillStyle.GRADIENT,
            fillGradientStops = listOf(
                GradientStop(0f, 0xFF00FF00.toInt()),
                GradientStop(1f, 0xFFFF0000.toInt()),
            ),
        )
        val points = listOf(pt(0f, 0f), pt(10f, 0f), pt(10f, 10f), pt(0f, 10f))
        val bounds = Polygons.bounds(listOf(points.map { it.xy() }))
        val mesh = FillTessellator.tessellate(points, 0xFFFFFFFF.toInt(), holes = emptyList()) { p ->
            fillVertexColor(material, p, bounds, 0xFFFFFFFF.toInt())
        }
        assertEquals(6, mesh.indexCount)
        // Vertex colours are packed RGBA floats at offsets 3..6.
        val stride = RibbonTessellator.FLOATS_PER_VERTEX
        var sawGreen = false
        var sawRed = false
        for (i in 0 until mesh.vertices.size / stride) {
            val r = mesh.vertices[i * stride + 3]
            val g = mesh.vertices[i * stride + 4]
            if (g > 0.9f && r < 0.1f) sawGreen = true
            if (r > 0.9f && g < 0.1f) sawRed = true
        }
        assertTrue(sawGreen, "gradient left end should be green")
        assertTrue(sawRed, "gradient right end should be red")
    }

    @Test
    fun `multi-seed fill merges adjacent regions without internal border`() {
        // Two adjacent 20x20 cells sharing the wall x = 20.
        val left = square(id = 1L, x0 = 0f, y0 = 0f, x1 = 20f, y1 = 20f)
        val right = square(id = 2L, x0 = 20f, y0 = 0f, x1 = 40f, y1 = 20f)
        val separate = RegionFill.findRegions(
            listOf(left, right),
            seeds = listOf(Vec2(10f, 10f), Vec2(30f, 10f)),
            options = RegionFillOptions(precision = 128),
        )
        assertEquals(2, separate.size)

        val merged = RegionFill.findRegions(
            listOf(left, right),
            seeds = listOf(Vec2(10f, 10f), Vec2(30f, 10f)),
            options = RegionFillOptions(precision = 128, mergeSeeds = true),
        )
        assertEquals(1, merged.size)
        val region = merged.single()
        assertFalse(region.touchesBorder)
        // 40x20 joined rectangle; the shared x=20 wall is gone.
        assertEquals(800f, abs(Polygons.signedArea(region.outer)), 2f)
    }

    @Test
    fun `delaunay solver fills planar faces and merges adjacent seeds`() {
        val outer = square(id = 1L)
        val inner = square(id = 2L, x0 = 12f, y0 = 12f, x1 = 28f, y1 = 28f)
        val options = RegionFillOptions(solver = FillSolver.DELAUNAY, precision = 128)
        val ring = RegionFill.findRegions(listOf(outer, inner), listOf(Vec2(5f, 20f)), options)
        assertEquals(1, ring.size)
        assertEquals(1600f, abs(Polygons.signedArea(ring[0].outer)), 0.5f)
        assertEquals(1, ring[0].holes.size)
        assertEquals(256f, abs(Polygons.signedArea(ring[0].holes[0])), 0.5f)

        val hole = RegionFill.findRegions(listOf(outer, inner), listOf(Vec2(20f, 20f)), options)
        assertEquals(1, hole.size)
        assertEquals(256f, abs(Polygons.signedArea(hole[0].outer)), 0.5f)
    }

    @Test
    fun `delaunay multi-seed drag fill removes shared internal wall`() {
        val left = square(id = 1L, x0 = 0f, y0 = 0f, x1 = 20f, y1 = 20f)
        val right = square(id = 2L, x0 = 20f, y0 = 0f, x1 = 40f, y1 = 20f)
        val options = RegionFillOptions(
            precision = 128,
            solver = FillSolver.DELAUNAY,
            mergeSeeds = true,
        )
        val regions = RegionFill.findRegions(
            listOf(left, right),
            listOf(Vec2(10f, 10f), Vec2(30f, 10f)),
            options,
        )
        assertEquals(1, regions.size)
        assertEquals(800f, abs(Polygons.signedArea(regions.single().outer)), 1f)
    }

    @Test
    fun `inverted direction fills outer area with boundary as a hole`() {
        val region = RegionFill.findRegions(
            listOf(square()),
            seed = Vec2(20f, 20f),
            precision = 128,
            inverted = true,
        )
        assertEquals(1, region.size)
        val inverted = region.single()
        assertTrue(inverted.touchesBorder)
        assertTrue(Polygons.signedArea(inverted.outer) > 1600f)
        assertEquals(1, inverted.holes.size)
        assertEquals(1600f, abs(Polygons.signedArea(inverted.holes.single())), 1f)
        assertFalse(RegionFill.containsRegion(inverted, Vec2(20f, 20f)))
        assertTrue(RegionFill.containsRegion(inverted, Vec2(-0.5f, -0.5f)))
    }

    @Test
    fun `gap modes produce bridges within detection factor`() {
        // Square with an 8-unit break on the left edge.
        val open = Stroke(
            id = 1L,
            points = listOf(pt(0f, 0f), pt(40f, 0f), pt(40f, 40f), pt(0f, 40f), pt(0f, 8f)),
            settings = StrokeSettings(width = 2f),
        )
        val radius = RegionFill.gapBridges(
            listOf(open),
            gap = 12f,
            options = RegionFillOptions(precision = 128, gapMode = GapClosureMode.RADIUS),
        )
        assertTrue(radius.isNotEmpty())
        val extend = RegionFill.gapBridges(
            listOf(open),
            gap = 12f,
            options = RegionFillOptions(precision = 128, gapMode = GapClosureMode.EXTEND),
        )
        assertTrue(extend.isNotEmpty())

        val options = RegionFillOptions(
            precision = 128,
            gap = 12f,
            detectionFactor = 0.5f,
            gapMode = GapClosureMode.RADIUS,
        )
        // Effective gap 6 < 8-unit break: no closed region.
        assertTrue(RegionFill.findRegions(listOf(open), listOf(Vec2(20f, 20f)), options).isEmpty())
        // Higher detection factor closes the gap.
        val closed = RegionFill.findRegions(
            listOf(open),
            listOf(Vec2(20f, 20f)),
            options.copy(detectionFactor = 1.5f),
        )
        assertEquals(1, closed.size)
    }

    @Test
    fun `dilate contract thickness and simplify alter pixel fill results`() {
        val stroke = square()
        val base = RegionFill.findRegions(listOf(stroke), listOf(Vec2(20f, 20f)), RegionFillOptions(precision = 96))
        val grown = RegionFill.findRegions(
            listOf(stroke),
            listOf(Vec2(20f, 20f)),
            RegionFillOptions(precision = 96, dilateContract = 3),
        )
        val shrunk = RegionFill.findRegions(
            listOf(stroke),
            listOf(Vec2(20f, 20f)),
            RegionFillOptions(precision = 96, dilateContract = -3),
        )
        val baseArea = abs(Polygons.signedArea(base.single().outer))
        val grownArea = abs(Polygons.signedArea(grown.single().outer))
        val shrunkArea = abs(Polygons.signedArea(shrunk.single().outer))
        assertTrue(grownArea > baseArea, "dilate grew: $grownArea vs $baseArea")
        assertTrue(shrunkArea < baseArea, "contract shrank: $shrunkArea vs $baseArea")

        val simplified = RegionFill.findRegions(
            listOf(stroke),
            listOf(Vec2(20f, 20f)),
            RegionFillOptions(precision = 96, simplify = 0.8f),
        )
        assertTrue(simplified.isNotEmpty())
        assertTrue(simplified.single().outer.size <= base.single().outer.size)
    }

    @Test
    fun `stamp placement alignment and randomize change stamp output`() {
        val points = listOf(pt(0f, 0f), pt(100f, 0f))
        val count = StampTessellator.tessellate(
            points, 0xFF000000.toInt(), 6f, LineType.DOTS,
            LineTypeParams(placement = LinePlacement.COUNT, count = 5),
        )
        val dense = StampTessellator.tessellate(
            points, 0xFF000000.toInt(), 6f, LineType.DOTS,
            LineTypeParams(placement = LinePlacement.DENSITY, density = 40f),
        )
        val sparse = StampTessellator.tessellate(
            points, 0xFF000000.toInt(), 6f, LineType.DOTS,
            LineTypeParams(placement = LinePlacement.DENSITY, density = 5f),
        )
        assertTrue(count.indexCount > 0)
        assertTrue(dense.indexCount > sparse.indexCount)

        val rotated = StampTessellator.tessellate(
            points, 0xFF000000.toInt(), 6f, LineType.SQUARES,
            LineTypeParams(squareRotationDeg = 0f),
            alignment = LineAlignment.FIXED,
        )
        val fixed45 = StampTessellator.tessellate(
            points, 0xFF000000.toInt(), 6f, LineType.SQUARES,
            LineTypeParams(squareRotationDeg = 45f),
            alignment = LineAlignment.FIXED,
        )
        assertTrue(rotated.indexCount > 0 && fixed45.indexCount > 0)
        assertFalse(rotated.vertices.contentEquals(fixed45.vertices))

        val randomized = StampTessellator.tessellate(
            points, 0xFF000000.toInt(), 6f, LineType.DOTS,
            LineTypeParams(placement = LinePlacement.COUNT, count = 6),
            randomize = StrokeRandomize(size = 0.5f, rotation = 0.8f, hue = 0.5f, value = 0.5f),
        )
        val plain = StampTessellator.tessellate(
            points, 0xFF000000.toInt(), 6f, LineType.DOTS,
            LineTypeParams(placement = LinePlacement.COUNT, count = 6),
        )
        assertFalse(randomized.vertices.contentEquals(plain.vertices))
    }

    @Test
    fun `fill tool settings clamp every range and build region options`() {
        val settings = FillToolSettings()
            .withSize(99999f)
            .withPrecision(4)
            .withDilateContract(99)
            .withThickness(0f)
            .withSimplify(2f)
            .withGapSize(9999f)
            .withDetectionFactor(0f)
            .withIgnoreTransparentThreshold(4f)
            .withDirection(FillDirection.INVERTED)
            .withSolver(FillSolver.DELAUNAY)
        assertEquals(2000f, settings.size)
        assertEquals(64, settings.precision)
        assertEquals(20, settings.dilateContract)
        assertEquals(0.1f, settings.thickness)
        assertEquals(1f, settings.simplify)
        assertEquals(500f, settings.gapSize)
        assertEquals(0.1f, settings.detectionFactor)
        assertEquals(1f, settings.ignoreTransparentThreshold)
        val options = RegionFillOptions.from(settings)
        assertTrue(options.inverted)
        assertEquals(FillSolver.DELAUNAY, options.solver)
        assertEquals(500f, options.gap)
        assertEquals(64, options.precision)
    }

    @Test
    fun `alpha scaling and gradient stops handle edge cases`() {
        assertEquals(0x80FFFFFF.toInt(), scaleArgbAlpha(0xFFFFFFFF.toInt(), 128f / 255f))
        assertEquals(0x00123456, scaleArgbAlpha(0xFF123456.toInt(), 0f))
        assertEquals(0xFFFFFFFF.toInt(), evaluateGradientStops(emptyList(), 0.5f))
        assertEquals(0xFF00FF00.toInt(), evaluateGradientStops(listOf(GradientStop(0.5f, 0xFF00FF00.toInt())), 0.1f))
        assertNull(docWith(baseMaterial()).first.material(999L))
    }
}
