package com.abhiproooo.cosmos.render.gl

import android.opengl.GLES30
import com.abhiproooo.cosmos.core.RibbonTessellator
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer

/**
 * One cached GPU mesh for one stroke.
 *
 * Ownership rule: after [upload] the geometry lives on the GPU and is only ever
 * drawn (and later deformed by bone matrices). It is re-uploaded only when the
 * stroke's own points or settings change.
 */
internal class StrokeMesh {

    private var vao = 0
    private var vbo = 0
    private var ibo = 0
    private var indexCount = 0

    private var vertexBuffer: FloatBuffer? = null
    private var indexBuffer: IntBuffer? = null

    private companion object {
        const val STRIDE_BYTES = RibbonTessellator.FLOATS_PER_VERTEX * 4
    }

    fun ensureCreated() {
        if (vao != 0) return
        val vaos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        vao = vaos[0]
        val buffers = IntArray(2)
        GLES30.glGenBuffers(2, buffers, 0)
        vbo = buffers[0]
        ibo = buffers[1]
    }

    fun upload(data: RibbonTessellator.MeshData, dynamic: Boolean = false) {
        ensureCreated()
        indexCount = data.indexCount
        if (indexCount == 0) return

        vertexBuffer = fill(data.vertices, vertexBuffer)
        indexBuffer = fill(data.indices, indexBuffer)

        val usage = if (dynamic) GLES30.GL_DYNAMIC_DRAW else GLES30.GL_STATIC_DRAW

        GLES30.glBindVertexArray(vao)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(
            GLES30.GL_ARRAY_BUFFER,
            data.vertices.size * 4,
            vertexBuffer,
            usage,
        )
        bindAttributes()

        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES30.glBufferData(
            GLES30.GL_ELEMENT_ARRAY_BUFFER,
            data.indices.size * 4,
            indexBuffer,
            usage,
        )

        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    fun draw() {
        if (indexCount == 0 || vao == 0) return
        GLES30.glBindVertexArray(vao)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, indexCount, GLES30.GL_UNSIGNED_INT, 0)
    }

    fun release() {
        if (vao != 0) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
            vao = 0
        }
        if (vbo != 0 || ibo != 0) {
            GLES30.glDeleteBuffers(2, intArrayOf(vbo, ibo), 0)
            vbo = 0
            ibo = 0
        }
        indexCount = 0
        vertexBuffer = null
        indexBuffer = null
    }

    private fun bindAttributes() {
        // location 0: position xyz
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, STRIDE_BYTES, 0)
        // location 1: colour rgba
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, STRIDE_BYTES, 3 * 4)
        // location 2: u
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 1, GLES30.GL_FLOAT, false, STRIDE_BYTES, 7 * 4)
        // location 3: side
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, STRIDE_BYTES, 8 * 4)
        // location 4: bone indices
        GLES30.glEnableVertexAttribArray(4)
        GLES30.glVertexAttribPointer(4, 4, GLES30.GL_FLOAT, false, STRIDE_BYTES, 9 * 4)
        // location 5: bone weights
        GLES30.glEnableVertexAttribArray(5)
        GLES30.glVertexAttribPointer(5, 4, GLES30.GL_FLOAT, false, STRIDE_BYTES, 13 * 4)
    }

    private fun fill(vertices: FloatArray, cached: FloatBuffer?): FloatBuffer {
        val buffer = if (cached == null || cached.capacity() < vertices.size) {
            ByteBuffer.allocateDirect(vertices.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
        } else {
            cached
        }
        buffer.clear()
        buffer.put(vertices)
        buffer.position(0)
        return buffer
    }

    private fun fill(indices: IntArray, cached: IntBuffer?): IntBuffer {
        val buffer = if (cached == null || cached.capacity() < indices.size) {
            ByteBuffer.allocateDirect(indices.size * 4)
                .order(ByteOrder.nativeOrder())
                .asIntBuffer()
        } else {
            cached
        }
        buffer.clear()
        buffer.put(indices)
        buffer.position(0)
        return buffer
    }
}
