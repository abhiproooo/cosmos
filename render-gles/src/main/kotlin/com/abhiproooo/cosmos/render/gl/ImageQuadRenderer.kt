package com.abhiproooo.cosmos.render.gl

import android.graphics.BitmapFactory
import android.opengl.GLES30
import android.opengl.GLUtils
import com.abhiproooo.cosmos.core.ImageRef
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Draws tracing reference bitmaps as textured quads in world space.
 *
 * One texture per reference layer is decoded lazily on the GL thread and kept
 * until the layer disappears from the document, so scrubbing and zooming never
 * re-decode the file.
 */
internal class ImageQuadRenderer {

    private var program = 0
    private var uViewProj = -1
    private var uAlpha = -1
    private var uTex = -1

    private var vao = 0
    private var vbo = 0
    private var ibo = 0

    private var vertices: FloatBuffer? = null

    private val textures = HashMap<Long, Pair<String, Int>>()

    fun onSurfaceCreated() {
        release()
        program = GlUtil.link(VERTEX_SHADER, FRAGMENT_SHADER)
        uViewProj = GLES30.glGetUniformLocation(program, "uViewProj")
        uAlpha = GLES30.glGetUniformLocation(program, "uAlpha")
        uTex = GLES30.glGetUniformLocation(program, "uTex")
    }

    fun draw(layerId: Long, image: ImageRef, viewProj: FloatArray, alpha: Float) {
        if (program == 0) return
        val texture = textureFor(layerId, image.path) ?: return

        ensureQuad()
        uploadQuad(image)

        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(uViewProj, 1, false, viewProj, 0)
        GLES30.glUniform1f(uAlpha, alpha.coerceIn(0f, 1f))
        GLES30.glUniform1i(uTex, 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        GLES30.glBindVertexArray(vao)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, 6, GLES30.GL_UNSIGNED_INT, 0)
        GLES30.glBindVertexArray(0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    /** Frees textures for layers that no longer exist. */
    fun releaseUnused(live: Set<Long>) {
        val iterator = textures.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (!live.contains(entry.key)) {
                GLES30.glDeleteTextures(1, intArrayOf(entry.value.second), 0)
                iterator.remove()
            }
        }
    }

    fun release() {
        for (entry in textures.values) {
            GLES30.glDeleteTextures(1, intArrayOf(entry.second), 0)
        }
        textures.clear()
        if (vao != 0) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
            vao = 0
        }
        if (vbo != 0 || ibo != 0) {
            GLES30.glDeleteBuffers(2, intArrayOf(vbo, ibo), 0)
            vbo = 0
            ibo = 0
        }
        vertices = null
        if (program != 0) {
            GLES30.glDeleteProgram(program)
            program = 0
        }
    }

    private fun textureFor(layerId: Long, path: String): Int? {
        val cached = textures[layerId]
        if (cached != null && cached.first == path) return cached.second
        if (cached != null) {
            GLES30.glDeleteTextures(1, intArrayOf(cached.second), 0)
            textures.remove(layerId)
        }

        val bitmap = try {
            decodeCapped(path)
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

        textures[layerId] = path to ids[0]
        return ids[0]
    }

    /**
     * Decodes with straight (non-premultiplied) alpha so the standard alpha
     * blend stays correct, and downsamples to at most [MAX_TEXTURE] pixels on
     * the long edge to stay inside every GLES 3.0 texture limit.
     */
    private fun decodeCapped(path: String): android.graphics.Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (maxOf(bounds.outWidth / sample, bounds.outHeight / sample) > MAX_TEXTURE) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPremultiplied = false
        }
        return BitmapFactory.decodeFile(path, options)
    }

    private fun ensureQuad() {
        if (vao != 0) return
        val vaos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        vao = vaos[0]
        val buffers = IntArray(2)
        GLES30.glGenBuffers(2, buffers, 0)
        vbo = buffers[0]
        ibo = buffers[1]

        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, 4 * 4 * 4, null, GLES30.GL_DYNAMIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, 8)

        val indices = intArrayOf(0, 1, 2, 0, 2, 3)
        val buffer = ByteBuffer.allocateDirect(indices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asIntBuffer()
        buffer.put(indices)
        buffer.position(0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES30.glBufferData(
            GLES30.GL_ELEMENT_ARRAY_BUFFER,
            indices.size * 4,
            buffer,
            GLES30.GL_STATIC_DRAW,
        )
        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    private fun uploadQuad(image: ImageRef) {
        val x0 = image.x
        val y0 = image.y
        val x1 = image.x + image.width
        val y1 = image.y + image.height
        val data = floatArrayOf(
            x0, y0, 0f, 0f,
            x1, y0, 1f, 0f,
            x1, y1, 1f, 1f,
            x0, y1, 0f, 1f,
        )
        val buffer = vertices ?: ByteBuffer.allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .also { vertices = it }
        buffer.clear()
        buffer.put(data)
        buffer.position(0)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, data.size * 4, buffer)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private companion object {
        const val MAX_TEXTURE = 2048

        const val VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUv;

uniform mat4 uViewProj;

out vec2 vUv;

void main() {
    vUv = aUv;
    gl_Position = uViewProj * vec4(aPos, 0.0, 1.0);
}
"""

        const val FRAGMENT_SHADER = """#version 300 es
precision mediump float;

in vec2 vUv;
uniform sampler2D uTex;
uniform float uAlpha;

out vec4 fragColor;

void main() {
    vec4 c = texture(uTex, vUv);
    fragColor = vec4(c.rgb, c.a * uAlpha);
}
"""
    }
}
