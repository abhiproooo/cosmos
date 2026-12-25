package com.abhiproooo.cosmos.render.gl

import android.opengl.GLES30
import com.abhiproooo.cosmos.core.Document
import com.abhiproooo.cosmos.core.FillTessellator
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

    // Offscreen alpha target for layer masks. One RGBA texture and FBO at
    // surface size; masks are drawn into its alpha, then sampled by the
    // stroke shader while the masked layer draws.
    private var maskFbo = 0
    private var maskTexture = 0
    private var maskWidth = 0
    private var maskHeight = 0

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
                setInk(roughness = 0f, bleed = 0f, seed = 0f)
                continue
            }

            // Ghosts of this layer's neighbouring keys sit under its own
            // current drawing but over the layers below it.
            drawOnionSkins(layer, document, frame, onion, minWorldWidth)

            val masks = document.masksOf(layer).filter { it.enabled }
            val maskReady = masks.isNotEmpty() &&
                drawMaskTexture(
                    masks, document, frame, minWorldWidth,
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
                val obj = document.gpObjectOf(layer)
                if (obj == null) continue
                val style = resolveStrokeStyle(document, obj, stroke, layer)
                val material = style.material ?: continue
                if (!style.drawsAnything) continue

                if (stroke.drawsFill(material)) {
                    drawFill(stroke, style.fillColorArgb, layerAlpha * layer.fillOpacity)
                }
                if (!stroke.fillOnly && material.strokeEnabled) {
                    val width = max(stroke.settings.width, minWorldWidth)
                    if (stroke.id in selected) {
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
                        drawStroke(
                            stroke = stroke,
                            material = material,
                            color = style.strokeColorArgb,
                            width = width,
                            highlight = false,
                            alpha = layerAlpha * layer.lineOpacity * stroke.settings.opacity,
                        )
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
                    fill.upload(
                        FillTessellator.tessellate(
                            preview.expandedPoints(),
                            style.fillColorArgb,
                            holes = preview.holes,
                        ),
                        dynamic = true,
                    )
                    GLES30.glUniform1f(uAlpha, fillAlpha)
                    setInk(roughness = 0f, bleed = 0f, seed = 0f)
                    fill.draw()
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
                    mesh.draw()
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
            for (source in ghost.key.strokes) {
                val material = document.materialFor(layer, source)
                    ?: document.materials.firstOrNull() ?: continue
                if (!material.visible || !material.showInOnion) continue
                val stroke = source.copy(id = onionGhostId(source.id, ghost.offset < 0))
                if (stroke.drawsFill(material)) {
                    drawFill(stroke, tint, alpha * layer.fillOpacity)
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
     * The texture starts fully opaque and every mask multiplies its alpha in
     * (Blender's mask list), or erases with 1 - alpha when inverted. The
     * masked layer then samples it per fragment, so the clip follows the
     * masks' soft edges instead of a binary stencil.
     *
     * Returns false when no mask could be resolved (or the target failed), so
     * the layer draws unmasked instead of disappearing.
     */
    private fun drawMaskTexture(
        masks: List<LayerMask>,
        document: Document,
        frame: Int,
        minWorldWidth: Float,
        width: Int,
        height: Int,
    ): Boolean {
        val resolved = masks.mapNotNull { entry ->
            document.layer(entry.layerId)?.let { entry to it }
        }.take(MAX_LAYER_MASKS)
        if (resolved.isEmpty() || !ensureMaskTarget(width, height)) return false

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, maskFbo)
        GLES30.glColorMask(true, true, true, true)
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        // Only alpha matters: each mask multiplies what is already there.
        GLES30.glColorMask(false, false, false, true)
        for ((entry, maskLayer) in resolved) {
            if (entry.invert) {
                // dst * (1 - src): reverse subtract with src scaled by dst.
                GLES30.glBlendEquation(GLES30.GL_FUNC_REVERSE_SUBTRACT)
                GLES30.glBlendFunc(GLES30.GL_DST_ALPHA, GLES30.GL_ONE)
            } else {
                // dst * src.
                GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
                GLES30.glBlendFunc(GLES30.GL_DST_ALPHA, GLES30.GL_ZERO)
            }
            drawMaskContent(maskLayer, document, frame, minWorldWidth)
        }
        GLES30.glColorMask(true, true, true, true)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        return true
    }

    /** Creates or resizes the offscreen mask target; false when unavailable. */
    private fun ensureMaskTarget(width: Int, height: Int): Boolean {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        if (maskTexture != 0 && maskWidth == w && maskHeight == h) return true
        releaseMaskTarget()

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
            return false
        }
        maskTexture = tex[0]
        maskFbo = fbo[0]
        maskWidth = w
        maskHeight = h
        return true
    }

    private fun releaseMaskTarget() {
        if (maskFbo != 0) {
            GLES30.glDeleteFramebuffers(1, intArrayOf(maskFbo), 0)
            maskFbo = 0
        }
        if (maskTexture != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(maskTexture), 0)
            maskTexture = 0
        }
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
        for (stroke in maskLayer.drawingAt(frame)) {
            val material = document.materialFor(maskLayer, stroke)
                ?: document.materials.firstOrNull() ?: continue
            if (stroke.drawsFill(material)) {
                drawFill(stroke, material.fillColorArgb, 1f)
            }
            if (stroke.drawsOutline(material)) {
                drawStroke(
                    stroke = stroke,
                    material = material,
                    color = material.strokeColorArgb,
                    width = max(stroke.settings.width, minWorldWidth),
                    highlight = false,
                    alpha = 1f,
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
            geometryHash(stroke, width, color, material.lineType, material.lineTypeParams, highlight),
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
        cachedMesh.draw()
    }

    private fun drawFill(stroke: Stroke, color: Int, alpha: Float) {
        if (alpha <= 0.001f) return
        val key = FillKey(fillHash(stroke, color))
        val cached = fillMeshes[stroke.id]
        val cachedMesh: StrokeMesh
        if (cached == null) {
            val mesh = StrokeMesh()
            mesh.upload(FillTessellator.tessellate(stroke.expandedPoints(), color, holes = stroke.holes))
            fillMeshes[stroke.id] = CachedFill(key, mesh)
            cachedMesh = mesh
        } else {
            if (cached.key != key) {
                cached.mesh.upload(FillTessellator.tessellate(stroke.expandedPoints(), color, holes = stroke.holes))
                cached.key = key
            }
            cachedMesh = cached.mesh
        }
        GLES30.glUniform1f(uAlpha, alpha)
        setInk(roughness = 0f, bleed = 0f, seed = 0f)
        cachedMesh.draw()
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
    ): Int {
        var h = 17
        h = 31 * h + width.toRawBits()
        h = 31 * h + color
        h = 31 * h + lineType.ordinal
        h = 31 * h + params.dotSize.toRawBits()
        h = 31 * h + params.spacing.toRawBits()
        h = 31 * h + params.squareRotationDeg.toRawBits()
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

    private fun fillHash(stroke: Stroke, color: Int): Int {
        var h = 19
        h = 31 * h + color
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
            )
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

uniform float uAlpha;
uniform float uBleed;
uniform float uRoughness;
uniform float uCoreEdge;
uniform float uSeed;
uniform sampler2D uMask;
uniform int uUseMask;
uniform vec2 uViewport;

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
    float alpha = vColor.a * coverage * uAlpha;
    // Layer mask: the offscreen alpha at this pixel clips the layer softly.
    if (uUseMask == 1) {
        alpha *= texture(uMask, gl_FragCoord.xy / uViewport).a;
    }
    if (alpha <= 0.001) discard;
    fragColor = vec4(vColor.rgb, alpha);
}
"""
    }
}
