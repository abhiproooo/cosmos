package com.abhiproooo.cosmos.render.gl

import android.opengl.GLES30
import com.abhiproooo.cosmos.core.Document
import com.abhiproooo.cosmos.core.RibbonTessellator
import com.abhiproooo.cosmos.core.Stroke

/**
 * Draws a [Document] with OpenGL ES 3.0.
 *
 * The renderer never rebuilds committed geometry: each stroke is tessellated
 * once, cached in [meshes], and afterwards only drawn — which is what keeps a
 * bone drag from re-rasterising the artwork every frame.
 */
class CanvasRenderer {

    private var program = 0
    private var uViewProj = -1
    private var uBones = -1

    private val meshes = LinkedHashMap<Long, StrokeMesh>()
    private var activeMesh: StrokeMesh? = null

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
    }

    fun draw(document: Document, activeStroke: Stroke?, viewProj: FloatArray) {
        if (program == 0) return

        syncMeshes(document)

        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(uViewProj, 1, false, viewProj, 0)
        GLES30.glUniformMatrix4fv(uBones, 1, false, identityBones, 0)

        for (layer in document.layers) {
            if (!layer.visible) continue
            for (stroke in layer.strokes) {
                meshes[stroke.id]?.draw()
            }
        }

        // The in-progress stroke is the only geometry rebuilt per frame.
        if (activeStroke != null && activeStroke.points.isNotEmpty()) {
            val mesh = activeMesh ?: StrokeMesh().also { activeMesh = it }
            mesh.upload(RibbonTessellator.tessellate(activeStroke), dynamic = true)
            mesh.draw()
        }

        GLES30.glBindVertexArray(0)
    }

    fun release() {
        for (mesh in meshes.values) mesh.release()
        meshes.clear()
        activeMesh?.release()
        activeMesh = null
        if (program != 0) {
            GLES30.glDeleteProgram(program)
            program = 0
        }
    }

    private fun syncMeshes(document: Document) {
        val live = HashSet<Long>(document.strokeCount() * 2)

        for (layer in document.layers) {
            for (stroke in layer.strokes) {
                live.add(stroke.id)
                if (!meshes.containsKey(stroke.id)) {
                    val mesh = StrokeMesh()
                    mesh.upload(RibbonTessellator.tessellate(stroke))
                    meshes[stroke.id] = mesh
                }
            }
        }

        val iterator = meshes.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (!live.contains(entry.key)) {
                entry.value.release()
                iterator.remove()
            }
        }
    }

    private companion object {

        /**
         * Ribbon vertices are expanded on the CPU, so the shader only has to
         * apply the skinning palette and the camera. Skinning is identity until
         * bones exist.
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

out vec4 vColor;
out float vSide;

void main() {
    mat4 skin =
        aBoneW.x * uBones[int(aBoneIdx.x)] +
        aBoneW.y * uBones[int(aBoneIdx.y)] +
        aBoneW.z * uBones[int(aBoneIdx.z)] +
        aBoneW.w * uBones[int(aBoneIdx.w)];

    vec4 posed = skin * vec4(aPos, 1.0);
    gl_Position = uViewProj * posed;
    vColor = aColor;
    vSide = aSide;
}
"""

        const val FRAGMENT_SHADER = """#version 300 es
precision mediump float;

in vec4 vColor;
in float vSide;

out vec4 fragColor;

void main() {
    // Analytic coverage across the ribbon: |vSide| == 1 at the edge.
    float d = abs(vSide);
    float w = max(fwidth(d), 0.0001);
    float coverage = 1.0 - smoothstep(1.0 - w, 1.0, d);
    float alpha = vColor.a * coverage;
    if (alpha <= 0.001) discard;
    fragColor = vec4(vColor.rgb, alpha);
}
"""
    }
}
