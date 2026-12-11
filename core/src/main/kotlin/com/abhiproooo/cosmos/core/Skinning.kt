package com.abhiproooo.cosmos.core

/**
 * Linear blend skinning.
 *
 * Implemented from the standard formulation:
 *   p' = Σ wᵢ · (Bᵢ · Mᵢ⁻¹ · Tᵢ) · p
 * where Bᵢ is the bone's rest matrix and Tᵢ the current pose matrix. The [palette]
 * passed in already contains Bᵢ·Mᵢ⁻¹·Tᵢ per bone, so this function only blends.
 *
 * This is the same maths the GPU shader performs; keeping a CPU copy lets us unit
 * test skinning on the JVM without a device.
 */
object Skinning {

    const val MAX_INFLUENCES = 4

    /**
     * @param boneIndices bone index per influence
     * @param weights weight per influence (need not sum to 1)
     * @param palette skinning matrix per bone
     *
     * Influences that reference a missing bone are dropped and the remaining weights
     * are renormalised, so a bad index never drags a vertex toward the origin.
     */
    fun skin(
        position: Vec3,
        boneIndices: IntArray,
        weights: FloatArray,
        palette: List<Mat4>,
    ): Vec3 {
        require(boneIndices.size >= MAX_INFLUENCES) { "need $MAX_INFLUENCES bone indices" }
        require(weights.size >= MAX_INFLUENCES) { "need $MAX_INFLUENCES weights" }

        var x = 0f
        var y = 0f
        var z = 0f
        var total = 0f

        for (i in 0 until MAX_INFLUENCES) {
            val w = weights[i]
            if (w <= 0f) continue
            val bone = boneIndices[i]
            if (bone < 0 || bone >= palette.size) continue
            val p = palette[bone].transform(position)
            x += p.x * w
            y += p.y * w
            z += p.z * w
            total += w
        }

        if (total <= 1e-6f) return position
        return Vec3(x / total, y / total, z / total)
    }
}
