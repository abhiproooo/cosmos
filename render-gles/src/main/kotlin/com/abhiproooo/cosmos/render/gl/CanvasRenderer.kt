package com.abhiproooo.cosmos.render.gl

import android.graphics.BitmapFactory
import android.opengl.GLES30
import android.opengl.GLUtils
import com.abhiproooo.cosmos.core.Document
import com.abhiproooo.cosmos.core.FillTessellator
import com.abhiproooo.cosmos.core.FillStyle
import com.abhiproooo.cosmos.core.StrokeSurfaceStyle
import com.abhiproooo.cosmos.core.MaterialBlend
import com.abhiproooo.cosmos.core.Polygons
import com.abhiproooo.cosmos.core.fillVertexColor
import com.abhiproooo.cosmos.core.Layer
import com.abhiproooo.cosmos.core.LayerBlendMode
import com.abhiproooo.cosmos.core.LayerMask
import com.abhiproooo.cosmos.core.LineType
import com.abhiproooo.cosmos.core.LineTypeParams
import com.abhiproooo.cosmos.core.Mat4
import com.abhiproooo.cosmos.core.MAX_LAYER_MASKS
import com.abhiproooo.cosmos.core.Material
import com.abhiproooo.cosmos.core.OnionSkinSettings
import com.abhiproooo.cosmos.core.RibbonTessellator
import com.abhiproooo.cosmos.core.StampTessellator
import com.abhiproooo.cosmos.core.Stroke
import com.abhiproooo.cosmos.core.drawsFill
import com.abhiproooo.cosmos.core.drawsOutline
import com.abhiproooo.cosmos.core.expandedPoints
import com.abhiproooo.cosmos.core.onionSkins
import com.abhiproooo.cosmos.core.resolveStrokeStyle
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max

/**
 * Draws a [Document] with OpenGL ES 3.0.
 *
 * Committed strokes are tessellated once and cached. A cache entry is rebuilt
 * only when its own geometry or resolved material appearance changes, so
 * scrubbing the timeline or orbiting never re-tessellates the artwork.
 */
class CanvasRenderer {

    private var program = 0
    private var uViewProj = -1
    private var uBones = -1
    private var uAlpha = -1
    private var uBleed = -1
    private var uRoughness = -1
    private var uCoreEdge = -1
    private var uSeed = -1
    private var uMask = -1
    private var uUseMask = -1
    private var uViewport = -1
    private var uModel = -1
    private var uUseTex = -1
    private var uTex = -1
    private var uTexBlend = -1
    private var uTexClip = -1
    private var uTexMode = -1
    private var uTexU = -1
    private var uTexV = -1
    private var uTexUvFactor = -1

    /** Material texture images keyed by file path; unit 1, separate from the mask on unit 0. */
    private val materialTextures = HashMap<String, Int>()

    private data class StrokeKey(val hash: Int)

    private data class FillKey(val hash: Int)

    private class CachedStroke(var key: StrokeKey, val mesh: StrokeMesh)
    private class CachedFill(var key: FillKey, val mesh: StrokeMesh)

    private val strokeMeshes = LinkedHashMap<Long, CachedStroke>()
    private val fillMeshes = LinkedHashMap<Long, CachedFill>()
    private val imageRenderer = ImageQuadRenderer()
    private var activeMesh: StrokeMesh? = null
    private var activeFillMesh: StrokeMesh? = null
    private var cursorMesh: StrokeMesh? = null
    private var cursorKey: Float = -1f

    // Offscreen alpha targets for layer masks, at surface size, one pair per
    // nesting depth. Depth 0 accumulates the masked layer's mask factors;
    // deeper targets hold the effective coverage of mask layers that are
    // themselves masked. The stroke shader samples depth 0 while the masked
    // layer draws.
    private data class MaskTarget(val texture: Int, val fbo: Int)
    private val maskTargets = ArrayList<MaskTarget>()
    private val maskTexture: Int get() = maskTargets.firstOrNull()?.texture ?: 0
    private var maskWidth = 0
    private var maskHeight = 0
    private var maskCombineProgram = 0
    private var uCombineSrc = -1
    private var uCombineViewport = -1
    private var maskQuadVao = 0

    private val identityBones = FloatArray(16).also {
        it[0] = 1f
        it[5] = 1f
        it[10] = 1f
        it[15] = 1f
    }

    fun onSurfaceCreated() {
        release()
        program = GlUtil.link(VERTEX_SHADER, FRAGMENT_SHADER)
        uViewProj = GLES30.glGetUniformLocation(program, "uViewProj")
        uBones = GLES30.glGetUniformLocation(program, "uBones")
        uAlpha = GLES30.glGetUniformLocation(program, "uAlpha")
        uBleed = GLES30.glGetUniformLocation(program, "uBleed")
        uRoughness = GLES30.glGetUniformLocation(program, "uRoughness")
        uCoreEdge = GLES30.glGetUniformLocation(program, "uCoreEdge")
        uSeed = GLES30.glGetUniformLocation(program, "uSeed")
        uMask = GLES30.glGetUniformLocation(program, "uMask")
        uUseMask = GLES30.glGetUniformLocation(program, "uUseMask")
        uViewport = GLES30.glGetUniformLocation(program, "uViewport")
        uModel = GLES30.glGetUniformLocation(program, "uModel")
        uUseTex = GLES30.glGetUniformLocation(program, "uUseTex")
        uTex = GLES30.glGetUniformLocation(program, "uTex")
        uTexBlend = GLES30.glGetUniformLocation(program, "uTexBlend")
        uTexClip = GLES30.glGetUniformLocation(program, "uTexClip")
        uTexMode = GLES30.glGetUniformLocation(program, "uTexMode")
        uTexU = GLES30.glGetUniformLocation(program, "uTexRowU")
        uTexV = GLES30.glGetUniformLocation(program, "uTexRowV")
        uTexUvFactor = GLES30.glGetUniformLocation(program, "uTexUvFactor")
        imageRenderer.onSurfaceCreated()
    }

    fun draw(
        document: Document,
        activeStroke: Stroke?,
        activeLayer: Layer? = null,
        viewProj: FloatArray,
        frame: Int,
        selected: Set<Long>,
        cursorX: Float?,
        cursorY: Float?,
        zoom: Float,
        minStrokeScreenPx: Float = 0f,
        onion: OnionSkinSettings = OnionSkinSettings(),
        viewportWidth: Int = 1,
        viewportHeight: Int = 1,
    ) {
        if (program == 0) return

        sync(document)
        // Width is in world units (px at zoom 1). Keep thin strokes at least
        // minStrokeScreenPx tall on screen, so hairlines do not disappear when
        // zoomed out. The effective width feeds the geometry hash, so a zoom
        // level that changes it re-tessellates only the affected strokes.
        val minWorldWidth = if (zoom > 0.001f) minStrokeScreenPx / zoom else 0f

        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(uViewProj, 1, false, viewProj, 0)
        GLES30.glUniformMatrix4fv(uBones, 1, false, identityBones, 0)
        GLES30.glUniform1i(uUseMask, 0)
        GLES30.glUniform1i(uUseTex, 0)
        GLES30.glUniform1i(uTexMode, 0)
        GLES30.glUniform2f(
            uViewport,
            viewportWidth.coerceAtLeast(1).toFloat(),
            viewportHeight.coerceAtLeast(1).toFloat(),
        )
        setInk(roughness = 0f, bleed = 0f, seed = 0f)

        for (layer in document.layers) {
            if (!document.isLayerVisible(layer)) continue
            val layerAlpha = layer.opacityAt(frame).coerceIn(0f, 1f)

            // Apply the owning object's live transform as a model matrix, so
            // object location/rotation/scale are never baked into stroke points.
            val obj = document.gpObjectOf(layer)
            if (obj != null) {
                GLES30.glUniformMatrix4fv(uModel, 1, false, document.objectModelMatrix(obj).toFloatArray(), 0)
            } else {
                GLES30.glUniformMatrix4fv(uModel, 1, false, Mat4.identity().toFloatArray(), 0)
            }

            // References and ghosts always composite normally.
            applyBlend(LayerBlendMode.NORMAL)

            val reference = layer.image
            if (reference != null) {
                imageRenderer.draw(layer.id, reference, viewProj, layerAlpha)
                // The image pass binds its own program; restore the stroke pass
                // so the next layers draw with the ribbon shader again.
                GLES30.glUseProgram(program)
                GLES30.glUniform1f(uAlpha, 1f)
                GLES30.glUniformMatrix4fv(uViewProj, 1, false, viewProj, 0)
                GLES30.glUniformMatrix4fv(uBones, 1, false, identityBones, 0)
                GLES30.glUniform1i(uUseTex, 0)
                setInk(roughness = 0f, bleed = 0f, seed = 0f)
                continue
            }

            // Ghosts of this layer's neighbouring keys sit under its own
            // current drawing but over the layers below it.
            drawOnionSkins(layer, document, frame, onion, minWorldWidth)

            val masks = document.masksOf(layer).filter { it.enabled }
            val maskReady = masks.isNotEmpty() &&
                drawMaskTexture(
                    masks, document, layer, frame, minWorldWidth,
                    viewportWidth, viewportHeight,
                )
            applyBlend(layer.blendMode)
            if (maskReady) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, maskTexture)
                GLES30.glUniform1i(uMask, 0)
                GLES30.glUniform1i(uUseMask, 1)
            }
            for (stroke in layer.drawingAt(frame)) {
                if (stroke.fillGuide) continue
                val obj = document.gpObjectOf(layer)
                if (obj == null) continue
                val style = resolveStrokeStyle(document, obj, stroke, layer)
                val material = style.material ?: continue
                if (!style.drawsAnything) continue

                if (stroke.drawsFill(material)) {
                    applyMaterialBlend(
                        if (material.fillHoldout) MaterialBlend.ERASE else material.blend,
                        layer.blendMode,
                    )
                    drawFill(stroke, material, style.fillColorArgb, layerAlpha * layer.fillOpacity)
                    applyBlend(layer.blendMode)
                }
                if (!stroke.fillOnly && material.strokeEnabled) {
                    val width = max(stroke.settings.width, minWorldWidth)
                    if (stroke.id in selected) {
                        applyBlend(layer.blendMode)
                        drawStroke(
                            stroke = stroke,
                            material = material,
                            color = HIGHLIGHT_COLOR,
                            width = max(stroke.settings.width + 4f, minWorldWidth),
                            highlight = true,
                            alpha = layerAlpha,
                        )
                    }
                    if (stroke.drawsOutline(material)) {
                        applyMaterialBlend(
                            if (material.strokeHoldout) MaterialBlend.ERASE else material.blend,
                            layer.blendMode,
                        )
                        drawStroke(
                            stroke = stroke,
                            material = material,
                            color = style.strokeColorArgb,
                            width = width,
                            highlight = false,
                            alpha = layerAlpha * layer.lineOpacity * stroke.settings.opacity,
                        )
                        applyBlend(layer.blendMode)
                    }
                }
            }
            if (maskReady) GLES30.glUniform1i(uUseMask, 0)
        }

        applyBlend(LayerBlendMode.NORMAL)

        // The in-progress stroke is the only geometry rebuilt per frame. A
        // material can draw fill and outline together, so upload each half to
        // its own dynamic mesh and honour Stroke Mode exactly like committed
        // strokes.
        if (activeStroke != null && activeStroke.points.isNotEmpty()) {
            val layerObj = activeLayer?.let { document.gpObjectOf(it) } ?: return
            val style = resolveStrokeStyle(document, layerObj, activeStroke, activeLayer)
            val material = style.material ?: return
            if (!style.drawsAnything) return

            val width = max(activeStroke.settings.width, minWorldWidth)
            val preview = activeStroke.copy(
                settings = activeStroke.settings.copy(
                    width = width,
                    colorArgb = material.strokeColorArgb,
                ),
            )
            val layerAlpha = activeLayer?.opacityAt(frame)?.coerceIn(0f, 1f) ?: 1f
            val strokeAlpha = activeStroke.settings.opacity.coerceIn(0f, 1f)

            if (preview.drawsFill(material)) {
                val fillAlpha = layerAlpha * (activeLayer?.fillOpacity ?: 1f)
                if (fillAlpha > 0.001f) {
                    val fill = activeFillMesh ?: StrokeMesh().also { activeFillMesh = it }
                    val previewPoints = preview.expandedPoints()
                    val previewBounds = Polygons.bounds(
                        listOf(previewPoints.map { it.xy() }) + preview.holes.map { h -> h.map { it.xy() } },
                    )
                    fill.upload(
                        FillTessellator.tessellate(
                            previewPoints,
                            style.fillColorArgb,
                            holes = preview.holes,
                            colorAt = if (material.fillStyle == FillStyle.GRADIENT) {
                                { point -> fillVertexColor(material, point, previewBounds, style.fillColorArgb) }
                            } else {
                                null
                            },
                        ),
                        dynamic = true,
                    )
                    GLES30.glUniform1f(uAlpha, fillAlpha)
                    setInk(roughness = 0f, bleed = 0f, seed = 0f)
                    applyMaterialTexture(material, isFill = true, bounds = previewBounds)
                    fill.draw()
                    disableMaterialTexture()
                }
            }
            if (preview.drawsOutline(material)) {
                val outlineAlpha = layerAlpha * (activeLayer?.lineOpacity ?: 1f) * strokeAlpha
                if (outlineAlpha > 0.001f) {
                    val mesh = activeMesh ?: StrokeMesh().also { activeMesh = it }
                    mesh.upload(tessellate(preview, material), dynamic = true)
                    GLES30.glUniform1f(uAlpha, outlineAlpha)
                    setInk(
                        roughness = if (material.lineType == LineType.LINE) preview.settings.roughness else 0f,
                        bleed = if (material.lineType == LineType.LINE) preview.settings.bleed else 0f,
                        seed = seedFor(preview),
                    )
                    applyMaterialTexture(material, isFill = false, bounds = null)
                    mesh.draw()
                    disableMaterialTexture()
                }
            }
        }

        if (cursorX != null && cursorY != null) {
            drawCursor(cursorX, cursorY, zoom)
        }

        GLES30.glBindVertexArray(0)
    }

    /**
     * Sets fixed-function blending for a layer's blend mode. Colours are
     * non-premultiplied (the shader emits straight alpha), so each mode picks
     * the blend factors that reproduce its 2D compositing result.
     */
    private fun applyBlend(mode: LayerBlendMode) {
        GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
        when (mode) {
            LayerBlendMode.NORMAL ->
                GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            LayerBlendMode.ADD ->
                GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
            // dst * src + dst * (1 - srcA): opaque strokes multiply, feathered
            // edges keep the destination instead of darkening it twice.
            LayerBlendMode.MULTIPLY ->
                GLES30.glBlendFunc(GLES30.GL_DST_COLOR, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            // src * A + dst * (1 - src): a screen-like lighten that still
            // respects the stroke's alpha.
            LayerBlendMode.SCREEN ->
                GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_COLOR)
            LayerBlendMode.SUBTRACT -> {
                GLES30.glBlendEquation(GLES30.GL_FUNC_REVERSE_SUBTRACT)
                GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
            }
        }
    }

    /** Per-material blend (Stroke/Fill Blend + Holdout) layered over the layer blend. */
    private fun applyMaterialBlend(materialBlend: MaterialBlend, layerMode: LayerBlendMode) {
        if (materialBlend == MaterialBlend.NORMAL) {
            applyBlend(layerMode)
            return
        }
        GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
        when (materialBlend) {
            MaterialBlend.NORMAL -> applyBlend(layerMode)
            MaterialBlend.MULTIPLY ->
                GLES30.glBlendFunc(GLES30.GL_DST_COLOR, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            MaterialBlend.SCREEN ->
                GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_COLOR)
            MaterialBlend.OVERLAY ->
                GLES30.glBlendFunc(GLES30.GL_DST_COLOR, GLES30.GL_SRC_ALPHA)
            MaterialBlend.ERASE ->
                GLES30.glBlendFunc(GLES30.GL_ZERO, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        }
    }

    /**
     * Draws the ghost drawings around the current one for one layer:
     * neighbouring keys are tinted (red before, green after) and faded,
     * furthest first. Ghosts use synthetic stroke ids so they never share a
     * cache entry with the real artwork, and their meshes are reused across
     * frames like normal strokes.
     */
    private fun drawOnionSkins(
        layer: Layer,
        document: Document,
        frame: Int,
        onion: OnionSkinSettings,
        minWorldWidth: Float,
    ) {
        if (!onion.enabled || onion.opacity <= 0.001f) return
        if (onion.before <= 0 && onion.after <= 0) return
        val base = onion.opacity.coerceIn(0f, 1f)
        for (ghost in layer.onionSkins(frame, onion.before, onion.after)) {
            val level = abs(ghost.offset).coerceAtLeast(1)
            val alpha = (base / level).coerceIn(0f, 1f)
            if (alpha <= 0.001f) continue
            val tint = if (ghost.offset < 0) onion.beforeColorArgb else onion.afterColorArgb
            val obj = document.gpObjectOf(layer) ?: continue
            for (source in ghost.key.strokes) {
                if (source.fillGuide) continue
                val style = resolveStrokeStyle(document, obj, source, layer)
                val material = style.material ?: continue
                if (!material.visible || !material.showInOnion) continue
                val stroke = source.copy(id = onionGhostId(source.id, ghost.offset < 0))
                if (stroke.drawsFill(material)) {
                    drawFill(stroke, material, tint, alpha * layer.fillOpacity)
                }
                if (stroke.drawsOutline(material)) {
                    drawStroke(
                        stroke = stroke,
                        material = material,
                        color = tint,
                        width = max(source.settings.width, minWorldWidth),
                        highlight = false,
                        alpha = alpha * layer.lineOpacity * source.settings.opacity,
                    )
                }
            }
        }
    }

    /**
     * Renders the mask layers' alpha into the offscreen mask texture.
     *
     * The accumulator starts fully opaque. Each mask layer's effective coverage
     * is drawn into a depth-1 target cleared to transparent, so pixels outside
     * its artwork have alpha 0 (and invert turns that into coverage). Its own
     * masks are applied recursively before it combines, so a mask layer that is
     * itself clipped (e.g. cornea masked to face) clips its dependents by the
     * visible intersection. The combine pass multiplies the accumulator by that
     * coverage (or by 1 - coverage when inverted). The masked layer samples the
     * accumulator per fragment, so the clip follows soft edges instead of a
     * binary stencil.
     *
     * Returns false when no mask could be resolved (or the targets failed), so
     * the layer draws unmasked instead of disappearing.
     */
    private fun drawMaskTexture(
        masks: List<LayerMask>,
        document: Document,
        maskedLayer: Layer,
        frame: Int,
        minWorldWidth: Float,
        width: Int,
        height: Int,
    ): Boolean {
        val resolved = masks.mapNotNull { entry ->
            val maskLayer = document.layer(entry.layerId) ?: return@mapNotNull null
            if (!document.isLayerVisible(maskLayer)) return@mapNotNull null
            entry to maskLayer
        }.take(MAX_LAYER_MASKS)
        if (resolved.isEmpty() || !ensureMaskTarget(width, height)) return false
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val maskedObj = document.gpObjectOf(maskedLayer)
        val maskedModel = if (maskedObj != null) {
            document.objectModelMatrix(maskedObj).toFloatArray()
        } else {
            Mat4.identity().toFloatArray()
        }
        val root = maskTargets[0]

        // Accumulator starts fully opaque (no clipping yet).
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, root.fbo)
        GLES30.glColorMask(true, true, true, true)
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        GLES30.glEnable(GLES30.GL_BLEND)
        val visited = mutableSetOf(maskedLayer.id)
        for ((entry, maskLayer) in resolved) {
            // 1. Draw the mask layer's effective coverage (including its own
            // masks) into the depth-1 target.
            if (!renderMaskCoverage(1, maskLayer, document, frame, minWorldWidth, w, h, visited)) {
                GLES30.glColorMask(true, true, true, true)
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
                GLES30.glUseProgram(program)
                return false
            }
            val child = maskTargets[1]

            // 2. Blender's mask expansion: grow (positive) or shrink (negative)
            // the mask boundary in pixels before it combines.
            if (entry.expansion != 0f) {
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, child.fbo)
                GLES30.glColorMask(true, true, true, true)
                applyMaskExpansion(entry.expansion, w, h, child.texture)
            }

            // 3. Multiply the accumulator by the coverage (or its inverse).
            multiplyMaskTarget(root.fbo, child.texture, entry.invert, w, h)
        }

        GLES30.glColorMask(true, true, true, true)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(uModel, 1, false, maskedModel, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        return true
    }

    /**
     * Renders [maskLayer]'s effective coverage into the target at [depth]:
     * its drawn alpha, then multiplied by each enabled mask on the layer
     * itself. [visited] holds the layers already in the current mask chain so
     * mutually masking layers settle without recursing forever.
     */
    private fun renderMaskCoverage(
        depth: Int,
        maskLayer: Layer,
        document: Document,
        frame: Int,
        minWorldWidth: Float,
        width: Int,
        height: Int,
        visited: MutableSet<Long>,
    ): Boolean {
        if (!ensureMaskTargetAt(depth, width, height)) return false
        val target = maskTargets[depth]

        // Draw the layer itself, cleared transparent so empty regions have
        // alpha 0. Do not leave the attachment bound to unit 0 while drawing
        // into its own framebuffer (avoids a feedback loop).
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, target.fbo)
        GLES30.glColorMask(true, true, true, true)
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        GLES30.glColorMask(false, false, false, true)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
        // Accumulate coverage over: alpha = src + dst * (1 - src).
        GLES30.glBlendFuncSeparate(
            GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA,
            GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA,
        )
        val maskObj = document.gpObjectOf(maskLayer)
        val maskModel = if (maskObj != null) {
            document.objectModelMatrix(maskObj).toFloatArray()
        } else {
            Mat4.identity().toFloatArray()
        }
        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(uModel, 1, false, maskModel, 0)
        GLES30.glUniform1i(uUseMask, 0)
        drawMaskContent(maskLayer, document, frame, minWorldWidth)

        // A mask layer that is itself masked only contributes where its own
        // masks let it show. This makes chains like pupil -> cornea -> face
        // transitive and matches what the layers actually display.
        val nested = document.masksOf(maskLayer).filter { it.enabled }
        if (nested.isNotEmpty()) {
            visited.add(maskLayer.id)
            for (entry in nested) {
                val nestedLayer = document.layer(entry.layerId) ?: continue
                if (!document.isLayerVisible(nestedLayer)) continue
                if (nestedLayer.id in visited) continue
                if (!renderMaskCoverage(
                        depth + 1, nestedLayer, document, frame, minWorldWidth,
                        width, height, visited,
                    )
                ) {
                    visited.remove(maskLayer.id)
                    return false
                }
                val child = maskTargets[depth + 1]
                if (entry.expansion != 0f) {
                    GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, child.fbo)
                    GLES30.glColorMask(true, true, true, true)
                    applyMaskExpansion(entry.expansion, width, height, child.texture)
                }
                multiplyMaskTarget(target.fbo, child.texture, entry.invert, width, height)
            }
            visited.remove(maskLayer.id)
        }
        return true
    }

    /** Multiplies the bound mask accumulator by [srcTexture]'s coverage. */
    private fun multiplyMaskTarget(
        dstFbo: Int,
        srcTexture: Int,
        invert: Boolean,
        width: Int,
        height: Int,
    ) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, dstFbo)
        GLES30.glColorMask(false, false, false, true)
        GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
        if (invert) {
            GLES30.glBlendFunc(GLES30.GL_ZERO, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        } else {
            GLES30.glBlendFunc(GLES30.GL_ZERO, GLES30.GL_SRC_ALPHA)
        }
        combineMaskScratch(srcTexture, width, height)
    }

    /** Multiplies the bound mask accumulator by the source texture's alpha. */
    private fun combineMaskScratch(sourceTexture: Int, width: Int, height: Int) {
        if (maskCombineProgram == 0 || maskQuadVao == 0) return
        GLES30.glUseProgram(maskCombineProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sourceTexture)
        GLES30.glUniform1i(uCombineSrc, 0)
        GLES30.glUniform2f(uCombineViewport, width.toFloat(), height.toFloat())
        GLES30.glBindVertexArray(maskQuadVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glBindVertexArray(0)
        GLES30.glUseProgram(program)
    }

    /**
     * Grows (positive) or shrinks (negative) the mask boundary in pixels.
     *
     * Reads the bound target's alpha, applies a morphological dilation
     * (expand) or erosion (contract) one pixel at a time, and uploads the
     * result back to [texture].
     */
    private fun applyMaskExpansion(expansion: Float, width: Int, height: Int, texture: Int) {
        val steps = if (expansion < 0f) -expansion.coerceIn(-20f, 0f).toInt() else expansion.coerceIn(0f, 20f).toInt()
        if (steps == 0) return

        // Read the current mask alpha from the bound framebuffer.
        val pixels = ByteArray(width * height * 4)
        val buffer = ByteBuffer.wrap(pixels)
        GLES30.glReadPixels(
            0, 0, width, height, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buffer,
        )

        // Extract alpha as 0/255 values (mask is binary-ish, but anti-aliased).
        val alpha = IntArray(width * height)
        for (i in 0 until width * height) {
            alpha[i] = pixels[i * 4 + 3].toInt() and 0xFF
        }

        var current = alpha
        val grow = expansion > 0f
        repeat(steps) {
            val next = current.copyOf()
            if (grow) {
                // Dilate: a pixel lights up if it or any orthogonal neighbour is lit.
                for (y in 0 until height) {
                    val rowBase = y * width
                    for (x in 0 until width) {
                        val idx = rowBase + x
                        if (current[idx] != 0) continue
                        val lit =
                            (x > 0 && current[idx - 1] != 0) ||
                            (x < width - 1 && current[idx + 1] != 0) ||
                            (y > 0 && current[idx - width] != 0) ||
                            (y < height - 1 && current[idx + width] != 0)
                        if (lit) next[idx] = 255
                    }
                }
            } else {
                // Erode: a pixel stays lit only if all orthogonal neighbours are lit.
                for (y in 0 until height) {
                    val rowBase = y * width
                    for (x in 0 until width) {
                        val idx = rowBase + x
                        if (current[idx] == 0) continue
                        val allLit =
                            (x == 0 || current[idx - 1] != 0) &&
                            (x == width - 1 || current[idx + 1] != 0) &&
                            (y == 0 || current[idx - width] != 0) &&
                            (y == height - 1 || current[idx + width] != 0)
                        if (!allLit) next[idx] = 0
                    }
                }
            }
            current = next
        }

        // Write modified alpha back into the pixel buffer.
        for (i in 0 until width * height) {
            pixels[i * 4 + 3] = (current[i] and 0xFF).toByte()
        }

        // Upload back to the scratch texture while its FBO is still bound.
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        GLES30.glTexSubImage2D(
            GLES30.GL_TEXTURE_2D, 0, 0, 0, width, height,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buffer,
        )
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    /** Creates or resizes the mask targets and the combine pass. */
    private fun ensureMaskTarget(width: Int, height: Int): Boolean =
        ensureMaskTargetAt(0, width, height)

    /** Ensures targets 0 through [depth] exist at [width] x [height]. */
    private fun ensureMaskTargetAt(depth: Int, width: Int, height: Int): Boolean {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        if (maskWidth != 0 && (maskWidth != w || maskHeight != h)) {
            releaseMaskTarget()
        }
        if (maskCombineProgram == 0) {
            maskCombineProgram = GlUtil.link(MASK_COMBINE_VERTEX_SHADER, MASK_COMBINE_FRAGMENT_SHADER)
            uCombineSrc = GLES30.glGetUniformLocation(maskCombineProgram, "uSrc")
            uCombineViewport = GLES30.glGetUniformLocation(maskCombineProgram, "uViewport")
            val vao = IntArray(1)
            GLES30.glGenVertexArrays(1, vao, 0)
            maskQuadVao = vao[0]
        }
        maskWidth = w
        maskHeight = h
        while (maskTargets.size <= depth) {
            val created = createColorTarget(w, h) ?: return false
            maskTargets.add(MaskTarget(created.first, created.second))
        }
        return true
    }

    /** Creates one RGBA8 colour texture attached to a framebuffer. */
    private fun createColorTarget(w: Int, h: Int): Pair<Int, Int>? {
        val tex = IntArray(1)
        GLES30.glGenTextures(1, tex, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null,
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        val fbo = IntArray(1)
        GLES30.glGenFramebuffers(1, fbo, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo[0])
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
            GLES30.GL_TEXTURE_2D, tex[0], 0,
        )
        val ok = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) ==
            GLES30.GL_FRAMEBUFFER_COMPLETE
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        if (!ok) {
            GLES30.glDeleteFramebuffers(1, fbo, 0)
            GLES30.glDeleteTextures(1, tex, 0)
            return null
        }
        return tex[0] to fbo[0]
    }

    private fun releaseMaskTarget() {
        for (target in maskTargets) {
            if (target.fbo != 0) {
                GLES30.glDeleteFramebuffers(1, intArrayOf(target.fbo), 0)
            }
            if (target.texture != 0) {
                GLES30.glDeleteTextures(1, intArrayOf(target.texture), 0)
            }
        }
        maskTargets.clear()
        if (maskQuadVao != 0) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(maskQuadVao), 0)
            maskQuadVao = 0
        }
        if (maskCombineProgram != 0) {
            GLES30.glDeleteProgram(maskCombineProgram)
            maskCombineProgram = 0
        }
        uCombineSrc = -1
        uCombineViewport = -1
        maskWidth = 0
        maskHeight = 0
    }

    /** Draws one mask layer's fills and strokes; colour writes are off. */
    private fun drawMaskContent(
        maskLayer: Layer,
        document: Document,
        frame: Int,
        minWorldWidth: Float,
    ) {
        val obj = document.gpObjectOf(maskLayer)
        // Blender's mask pass renders the mask layer's raw geometry alpha:
        // layer opacity, line/fill opacity and blend mode belong to the
        // layer's normal appearance, so an opacity-0 mask layer stays
        // invisible while still masking at full strength.
        for (stroke in maskLayer.drawingAt(frame)) {
            if (stroke.fillGuide) continue
            val style = if (obj != null) {
                resolveStrokeStyle(document, obj, stroke, maskLayer)
            } else {
                null
            }
            val material = style?.material ?: document.materialFor(maskLayer, stroke)
                ?: document.materials.firstOrNull() ?: continue
            if (!material.visible) continue
            val fillColor = style?.fillColorArgb ?: material.fillColorArgb
            val strokeColor = style?.strokeColorArgb ?: material.strokeColorArgb
            if (stroke.drawsFill(material)) {
                drawFill(stroke, material, fillColor, 1f)
            }
            if (stroke.drawsOutline(material)) {
                drawStroke(
                    stroke = stroke,
                    material = material,
                    color = strokeColor,
                    width = max(stroke.settings.width, minWorldWidth),
                    highlight = false,
                    alpha = stroke.settings.opacity,
                )
            }
        }
    }

    /**
     * Cache id for an onion-skin copy of a stroke. The high bits keep ghosts
     * apart from real stroke ids; a collision would only cost a
     * re-tessellation, never draw the wrong mesh, because cache entries also
     * compare a geometry hash.
     */
    private fun onionGhostId(id: Long, before: Boolean): Long =
        id xor (if (before) 0x6E00000000000000L else 0x6F00000000000000L)

    fun release() {
        for (entry in strokeMeshes.values) entry.mesh.release()
        strokeMeshes.clear()
        for (entry in fillMeshes.values) entry.mesh.release()
        fillMeshes.clear()
        activeMesh?.release()
        activeMesh = null
        activeFillMesh?.release()
        activeFillMesh = null
        cursorMesh?.release()
        cursorMesh = null
        cursorKey = -1f
        releaseMaskTarget()
        for (id in materialTextures.values) {
            GLES30.glDeleteTextures(1, intArrayOf(id), 0)
        }
        materialTextures.clear()
        imageRenderer.release()
        if (program != 0) {
            GLES30.glDeleteProgram(program)
            program = 0
        }
    }

    private fun drawStroke(
        stroke: Stroke,
        material: Material,
        color: Int,
        width: Float,
        highlight: Boolean,
        alpha: Float,
    ) {
        val key = StrokeKey(
            geometryHash(
                stroke, width, color, material.lineType, material.lineTypeParams, highlight,
                material.strokeAlignment, material.strokeRandomize,
                material.strokeStyle, material.strokeTexturePath,
                material.strokeTextureBlend, material.strokeUvFactor,
            ),
        )
        val cached = strokeMeshes[stroke.id]
        val cachedMesh: StrokeMesh
        if (cached == null) {
            val mesh = StrokeMesh()
            mesh.upload(
                tessellate(
                    stroke.copy(settings = stroke.settings.copy(width = width, colorArgb = color)),
                    material,
                )
            )
            strokeMeshes[stroke.id] = CachedStroke(key, mesh)
            cachedMesh = mesh
        } else {
            if (cached.key != key) {
                cached.mesh.upload(
                    tessellate(
                        stroke.copy(settings = stroke.settings.copy(width = width, colorArgb = color)),
                        material,
                    )
                )
                cached.key = key
            }
            cachedMesh = cached.mesh
        }
        if (alpha <= 0.001f) return
        GLES30.glUniform1f(uAlpha, alpha)
        setInk(
            roughness = if (material.lineType == LineType.LINE) stroke.settings.roughness else 0f,
            bleed = if (material.lineType == LineType.LINE) stroke.settings.bleed else 0f,
            seed = seedFor(stroke),
        )
        applyMaterialTexture(material, isFill = false, bounds = null)
        cachedMesh.draw()
        disableMaterialTexture()
    }

    private fun drawFill(stroke: Stroke, material: Material, color: Int, alpha: Float) {
        if (alpha <= 0.001f) return
        val key = FillKey(fillHash(stroke, material, color))
        val cached = fillMeshes[stroke.id]
        val expanded = stroke.expandedPoints()
        val bounds = Polygons.bounds(
            listOf(expanded.map { it.xy() }) + stroke.holes.map { h -> h.map { it.xy() } },
        )
        fun build(): RibbonTessellator.MeshData {
            val colorAt: ((com.abhiproooo.cosmos.core.Vec2) -> Int)? =
                if (material.fillStyle == FillStyle.GRADIENT) {
                    { point -> fillVertexColor(material, point, bounds, color) }
                } else {
                    null
                }
            return FillTessellator.tessellate(expanded, color, holes = stroke.holes, colorAt = colorAt)
        }
        val cachedMesh: StrokeMesh
        if (cached == null) {
            val mesh = StrokeMesh()
            mesh.upload(build())
            fillMeshes[stroke.id] = CachedFill(key, mesh)
            cachedMesh = mesh
        } else {
            if (cached.key != key) {
                cached.mesh.upload(build())
                cached.key = key
            }
            cachedMesh = cached.mesh
        }
        GLES30.glUniform1f(uAlpha, alpha)
        setInk(roughness = 0f, bleed = 0f, seed = 0f)
        applyMaterialTexture(material, isFill = true, bounds = bounds)
        cachedMesh.draw()
        disableMaterialTexture()
    }

    /**
     * Sets the shared ink uniforms. With zero bleed and roughness the shader's
     * coverage reduces to the original analytic ribbon edge.
     */
    private fun setInk(roughness: Float, bleed: Float, seed: Float) {
        val r = roughness.coerceIn(0f, 1f)
        val b = bleed.coerceIn(0f, 1f)
        GLES30.glUniform1f(uRoughness, r)
        GLES30.glUniform1f(uBleed, b)
        GLES30.glUniform1f(uCoreEdge, 1f / RibbonTessellator.bleedScale(b))
        GLES30.glUniform1f(uSeed, seed)
    }

    private fun seedFor(stroke: Stroke): Float =
        (stroke.id and 0xFFFFL).toFloat() / 257f

    /**
     * Geometry hash: the cache must rebuild when the points, pressure, width or
     * resolved colour change. Tweak drags and auto-key edits reuse stroke IDs,
     * so an ID-only key would keep drawing the old shape.
     */
    private fun geometryHash(
        stroke: Stroke,
        width: Float,
        color: Int,
        lineType: LineType,
        params: LineTypeParams,
        highlight: Boolean,
        alignment: com.abhiproooo.cosmos.core.LineAlignment = com.abhiproooo.cosmos.core.LineAlignment.PATH,
        randomize: com.abhiproooo.cosmos.core.StrokeRandomize = com.abhiproooo.cosmos.core.StrokeRandomize(),
        strokeStyle: StrokeSurfaceStyle = StrokeSurfaceStyle.SOLID,
        texturePath: String? = null,
        textureBlend: Float = 1f,
        uvFactor: Float = 1f,
    ): Int {
        var h = 17
        h = 31 * h + alignment.ordinal
        h = 31 * h + randomize.size.toRawBits()
        h = 31 * h + randomize.strength.toRawBits()
        h = 31 * h + randomize.rotation.toRawBits()
        h = 31 * h + randomize.hue.toRawBits()
        h = 31 * h + randomize.saturation.toRawBits()
        h = 31 * h + randomize.value.toRawBits()
        h = 31 * h + randomize.noiseScale.toRawBits()
        h = 31 * h + strokeStyle.ordinal
        h = 31 * h + (texturePath?.hashCode() ?: 0)
        h = 31 * h + textureBlend.toRawBits()
        h = 31 * h + uvFactor.toRawBits()
        h = 31 * h + width.toRawBits()
        h = 31 * h + color
        h = 31 * h + lineType.ordinal
        h = 31 * h + params.dotSize.toRawBits()
        h = 31 * h + params.spacing.toRawBits()
        h = 31 * h + params.squareRotationDeg.toRawBits()
        h = 31 * h + params.placement.ordinal
        h = 31 * h + params.count
        h = 31 * h + params.density.toRawBits()
        h = 31 * h + if (highlight) 1 else 0
        h = 31 * h + if (stroke.closed) 1 else 0
        h = 31 * h + if (stroke.smooth) 1 else 0
        h = 31 * h + stroke.settings.minPressureScale.toRawBits()
        h = 31 * h + stroke.settings.roughness.toRawBits()
        h = 31 * h + stroke.settings.bleed.toRawBits()
        h = 31 * h + stroke.points.size
        for (p in stroke.points) {
            h = 31 * h + p.position.x.toRawBits()
            h = 31 * h + p.position.y.toRawBits()
            h = 31 * h + p.position.z.toRawBits()
            h = 31 * h + p.pressure.toRawBits()
            h = 31 * h + if (p.corner) 1 else 0
        }
        return h
    }

    private fun fillHash(stroke: Stroke, material: Material, color: Int): Int {
        var h = 19
        h = 31 * h + color
        h = 31 * h + material.fillStyle.ordinal
        h = 31 * h + material.fillGradientType.ordinal
        h = 31 * h + material.fillAlpha.toRawBits()
        h = 31 * h + (material.fillTexturePath?.hashCode() ?: 0)
        h = 31 * h + material.fillTextureBlend.toRawBits()
        h = 31 * h + if (material.fillClipTexture) 1 else 0
        h = 31 * h + material.fillMapping.locationX.toRawBits()
        h = 31 * h + material.fillMapping.locationY.toRawBits()
        h = 31 * h + material.fillMapping.rotationDeg.toRawBits()
        h = 31 * h + material.fillMapping.scaleX.toRawBits()
        h = 31 * h + material.fillMapping.scaleY.toRawBits()
        for (stop in material.fillGradientStops) {
            h = 31 * h + stop.position.toRawBits()
            h = 31 * h + stop.colorArgb
        }
        h = 31 * h + if (stroke.closed) 1 else 0
        h = 31 * h + if (stroke.smooth) 1 else 0
        h = 31 * h + stroke.points.size
        for (p in stroke.points) {
            h = 31 * h + p.position.x.toRawBits()
            h = 31 * h + p.position.y.toRawBits()
            h = 31 * h + p.position.z.toRawBits()
            h = 31 * h + if (p.corner) 1 else 0
        }
        for (hole in stroke.holes) {
            h = 31 * h + hole.size
            for (p in hole) {
                h = 31 * h + p.position.x.toRawBits()
                h = 31 * h + p.position.y.toRawBits()
            }
        }
        return h
    }

    private fun tessellate(stroke: Stroke, material: Material): RibbonTessellator.MeshData =
        when (material.lineType) {
            LineType.LINE -> RibbonTessellator.tessellate(stroke)
            LineType.DOTS, LineType.SQUARES -> StampTessellator.tessellate(
                points = stroke.expandedPoints(),
                colorArgb = stroke.settings.colorArgb,
                width = stroke.settings.width,
                lineType = material.lineType,
                params = material.lineTypeParams,
                alignment = material.strokeAlignment,
                randomize = material.strokeRandomize,
            )
        }

    /**
     * Binds a Stroke/Fill texture on sampler unit 1 and configures either
     * world-space Fill mapping (from material.fillMapping and the fill bounds)
     * or path-space Stroke UVs. Disabled automatically for SOLID styles.
     */
    private fun applyMaterialTexture(material: Material, isFill: Boolean, bounds: Polygons.Bounds?) {
        val path: String?
        val blend: Float
        if (isFill) {
            if (material.fillStyle != FillStyle.TEXTURE) {
                disableMaterialTexture()
                return
            }
            path = material.fillTexturePath
            blend = material.fillTextureBlend.coerceIn(0f, 1f)
        } else {
            if (material.strokeStyle != StrokeSurfaceStyle.TEXTURE) {
                disableMaterialTexture()
                return
            }
            path = material.strokeTexturePath
            blend = material.strokeTextureBlend.coerceIn(0f, 1f)
        }
        val texture = path?.let { materialTextureFor(it) }
        if (texture == null) {
            disableMaterialTexture()
            return
        }
        GLES30.glUniform1i(uUseTex, 1)
        GLES30.glUniform1i(uTex, 1)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glUniform1f(uTexBlend, blend)
        if (isFill) {
            val b = bounds ?: Polygons.Bounds(0f, 0f, 1f, 1f)
            val sx = if (b.width < 1e-4f) 1f else b.width
            val sy = if (b.height < 1e-4f) 1f else b.height
            val dx = 1f / sx
            val dy = 1f / sy
            val mapping = material.fillMapping
            val rad = -mapping.rotationDeg * Math.PI.toFloat() / 180f
            val c = kotlin.math.cos(rad)
            val s = kotlin.math.sin(rad)
            val nx0 = -dx * b.center.x - mapping.locationX
            val ny0 = -dy * b.center.y - mapping.locationY
            val scaleX = mapping.scaleX.coerceAtLeast(0.001f)
            val scaleY = mapping.scaleY.coerceAtLeast(0.001f)
            val uA = dx * c / scaleX
            val uB = -dy * s / scaleX
            val uC = (nx0 * c - ny0 * s) / scaleX + 0.5f
            val vA = dx * s / scaleY
            val vB = dy * c / scaleY
            val vC = (nx0 * s + ny0 * c) / scaleY + 0.5f
            GLES30.glUniform1i(uTexMode, 1)
            GLES30.glUniform3f(uTexU, uA, uB, uC)
            GLES30.glUniform3f(uTexV, vA, vB, vC)
            GLES30.glUniform1f(uTexUvFactor, 1f)
            GLES30.glUniform1i(uTexClip, if (material.fillClipTexture) 1 else 0)
        } else {
            GLES30.glUniform1i(uTexMode, 2)
            GLES30.glUniform3f(uTexU, 0f, 0f, 0f)
            GLES30.glUniform3f(uTexV, 0f, 0f, 0f)
            GLES30.glUniform1f(uTexUvFactor, material.strokeUvFactor.coerceIn(0.01f, 20f))
            GLES30.glUniform1i(uTexClip, 0)
        }
    }

    private fun disableMaterialTexture() {
        GLES30.glUniform1i(uUseTex, 0)
        GLES30.glUniform1i(uTexMode, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
    }

    private fun materialTextureFor(path: String): Int? {
        materialTextures[path]?.let { return it }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth / sample, bounds.outHeight / sample) > 2048) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPremultiplied = false
        }
        val bitmap = try {
            BitmapFactory.decodeFile(path, options)
        } catch (_: Throwable) {
            null
        } ?: return null
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        if (ids[0] == 0) {
            bitmap.recycle()
            return null
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        bitmap.recycle()
        materialTextures[path] = ids[0]
        return ids[0]
    }

    private fun drawCursor(x: Float, y: Float, zoom: Float) {
        val size = (14f / zoom.coerceAtLeast(0.01f)).coerceIn(6f, 40f)
        val thickness = (1.5f / zoom.coerceAtLeast(0.01f)).coerceAtLeast(0.6f)
        val key = size * 100f + thickness
        if (cursorMesh == null || cursorKey != key) {
            val mesh = cursorMesh ?: StrokeMesh().also { cursorMesh = it }
            mesh.upload(crosshairMesh(x, y, size, thickness, CURSOR_COLOR), dynamic = true)
            cursorKey = key
        }
        GLES30.glUniform1f(uAlpha, 0.9f)
        setInk(roughness = 0f, bleed = 0f, seed = 0f)
        disableMaterialTexture()
        cursorMesh?.draw()
    }

    private fun crosshairMesh(
        x: Float,
        y: Float,
        size: Float,
        thickness: Float,
        color: Int,
    ): RibbonTessellator.MeshData {
        val r = ((color shr 16) and 0xFF) / 255f
        val g = ((color shr 8) and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        val a = ((color ushr 24) and 0xFF) / 255f
        val h = thickness * 0.5f
        val verts = FloatArray(8 * RibbonTessellator.FLOATS_PER_VERTEX)
        val indices = IntArray(12)
        var v = 0

        fun quad(x0: Float, y0: Float, x1: Float, y1: Float, i0: Int) {
            writeVertex(verts, v, x0, y0, 0f, r, g, b, a)
            writeVertex(verts, v + 1, x1, y0, 0f, r, g, b, a)
            writeVertex(verts, v + 2, x0, y1, 0f, r, g, b, a)
            writeVertex(verts, v + 3, x1, y1, 0f, r, g, b, a)
            indices[i0] = v
            indices[i0 + 1] = v + 1
            indices[i0 + 2] = v + 2
            indices[i0 + 3] = v + 1
            indices[i0 + 4] = v + 3
            indices[i0 + 5] = v + 2
            v += 4
        }

        quad(x - size, y - h, x + size, y + h, 0)
        quad(x - h, y - size, x + h, y + size, 6)
        return RibbonTessellator.MeshData(verts, indices)
    }

    private fun writeVertex(
        out: FloatArray,
        vertexIndex: Int,
        x: Float,
        y: Float,
        z: Float,
        r: Float,
        g: Float,
        b: Float,
        a: Float,
    ) {
        val o = vertexIndex * RibbonTessellator.FLOATS_PER_VERTEX
        out[o] = x
        out[o + 1] = y
        out[o + 2] = z
        out[o + 3] = r
        out[o + 4] = g
        out[o + 5] = b
        out[o + 6] = a
        out[o + 7] = 0f
        out[o + 8] = 0f
        out[o + 9] = 0f
        out[o + 10] = 0f
        out[o + 11] = 0f
        out[o + 12] = 0f
        out[o + 13] = 1f
        out[o + 14] = 0f
        out[o + 15] = 0f
        out[o + 16] = 0f
    }

    private fun sync(document: Document) {
        val live = HashSet<Long>(document.strokeCount() * 2)
        val liveLayers = HashSet<Long>(document.layers.size)
        for (layer in document.layers) {
            liveLayers.add(layer.id)
            for (stroke in layer.strokes) live.add(stroke.id)
            for (key in layer.drawings) {
                for (stroke in key.strokes) live.add(stroke.id)
            }
        }
        val strokeIterator = strokeMeshes.entries.iterator()
        while (strokeIterator.hasNext()) {
            val entry = strokeIterator.next()
            if (!live.contains(entry.key)) {
                entry.value.mesh.release()
                strokeIterator.remove()
            }
        }
        imageRenderer.releaseUnused(liveLayers)
        val fillIterator = fillMeshes.entries.iterator()
        while (fillIterator.hasNext()) {
            val entry = fillIterator.next()
            if (!live.contains(entry.key)) {
                entry.value.mesh.release()
                fillIterator.remove()
            }
        }
    }

    private companion object {
        const val HIGHLIGHT_COLOR = 0xFFFF9A3C.toInt()
        const val CURSOR_COLOR = 0xFFFFB74D.toInt()

        /**
         * Ribbon vertices are expanded on the CPU, so the shader only has to
         * apply the skinning palette, the camera and per-layer opacity.
         */
        const val VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec4 aColor;
layout(location = 2) in float aU;
layout(location = 3) in float aSide;
layout(location = 4) in vec4 aBoneIdx;
layout(location = 5) in vec4 aBoneW;

uniform mat4 uViewProj;
uniform mat4 uBones[32];
uniform mat4 uModel;

out vec4 vColor;
out float vU;
out float vSide;
out vec2 vTexCoord;

uniform int uTexMode;
uniform vec3 uTexRowU;
uniform vec3 uTexRowV;
uniform float uTexUvFactor;

void main() {
    mat4 skin =
        aBoneW.x * uBones[int(aBoneIdx.x)] +
        aBoneW.y * uBones[int(aBoneIdx.y)] +
        aBoneW.z * uBones[int(aBoneIdx.z)] +
        aBoneW.w * uBones[int(aBoneIdx.w)];

    vec4 posed = skin * vec4(aPos, 1.0);
    gl_Position = uViewProj * uModel * posed;
    vColor = aColor;
    vU = aU;
    vSide = aSide;
    if (uTexMode == 1) {
        vec2 w = posed.xy;
        vTexCoord = vec2(dot(w, uTexRowU.xy) + uTexRowU.z,
                         dot(w, uTexRowV.xy) + uTexRowV.z);
    } else if (uTexMode == 2) {
        vTexCoord = vec2(fract(vU * uTexUvFactor), aSide * 0.5 + 0.5);
    } else {
        vTexCoord = vec2(0.0);
    }
}
"""

        const val FRAGMENT_SHADER = """#version 300 es
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

in vec4 vColor;
in float vU;
in float vSide;
in vec2 vTexCoord;

uniform float uAlpha;
uniform float uBleed;
uniform float uRoughness;
uniform float uCoreEdge;
uniform float uSeed;
uniform sampler2D uMask;
uniform int uUseMask;
uniform vec2 uViewport;
uniform sampler2D uTex;
uniform int uUseTex;
uniform int uTexClip;
uniform float uTexBlend;

out vec4 fragColor;

float inkHash(float x) {
    return fract(sin(x * 12.9898 + 78.233) * 43758.5453);
}

void main() {
    // |vSide| == 1 is the outer ribbon edge. With bleed it is the edge of the
    // feathered spill, and the opaque core sits at uCoreEdge = 1 / spread.
    float d = abs(vSide);
    float w = max(fwidth(d), 0.0001);
    float edge = uCoreEdge;
    if (uRoughness > 0.0) {
        float nibble = inkHash(vU * 41.0 + uSeed * 1.37);
        edge = max(edge - uRoughness * 0.12 * nibble, 0.05);
    }
    float coverage = 1.0 - smoothstep(edge - w, edge, d);
    if (uBleed > 0.0) {
        float spill = inkHash(vU * 19.0 + uSeed * 0.71);
        float halo = uBleed * (0.18 + 0.30 * spill) * (1.0 - smoothstep(uCoreEdge, 1.0, d));
        coverage = max(coverage, halo);
    }
    vec3 rgb = vColor.rgb;
    float tintAlpha = vColor.a;
    if (uUseTex == 1) {
        if (uTexClip == 1 && (vTexCoord.x < 0.0 || vTexCoord.x > 1.0 ||
                              vTexCoord.y < 0.0 || vTexCoord.y > 1.0)) {
            discard;
        }
        vec4 texel = texture(uTex, vTexCoord);
        rgb = mix(vColor.rgb, texel.rgb, uTexBlend);
        tintAlpha *= texel.a;
    }
    float alpha = tintAlpha * coverage * uAlpha;
    // Layer mask: the offscreen alpha at this pixel clips the layer softly.
    if (uUseMask == 1) {
        alpha *= texture(uMask, gl_FragCoord.xy / uViewport).a;
    }
    if (alpha <= 0.001) discard;
    fragColor = vec4(rgb, alpha);
}
"""

        /**
         * Full-screen triangle for the mask combine pass. Position is derived
         * from gl_VertexID, so no vertex buffer is needed.
         */
        const val MASK_COMBINE_VERTEX_SHADER = """#version 300 es
void main() {
    vec2 pos = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
    gl_Position = vec4(pos * 2.0 - 1.0, 0.0, 1.0);
}
"""

        const val MASK_COMBINE_FRAGMENT_SHADER = """#version 300 es
precision mediump float;
uniform sampler2D uSrc;
uniform vec2 uViewport;
out vec4 fragColor;
void main() {
    float a = texture(uSrc, gl_FragCoord.xy / uViewport).a;
    fragColor = vec4(0.0, 0.0, 0.0, a);
}
"""
    }
}
