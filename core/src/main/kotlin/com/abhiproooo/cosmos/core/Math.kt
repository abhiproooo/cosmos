package com.abhiproooo.cosmos.core

import kotlin.math.sqrt

/** 2D vector. Cosmos uses a Y-down world space, like a canvas. */
data class Vec2(val x: Float, val y: Float) {
    operator fun plus(o: Vec2) = Vec2(x + o.x, y + o.y)
    operator fun minus(o: Vec2) = Vec2(x - o.x, y - o.y)
    operator fun times(s: Float) = Vec2(x * s, y * s)

    fun dot(o: Vec2): Float = x * o.x + y * o.y
    fun length(): Float = sqrt(x * x + y * y)

    fun normalized(): Vec2 {
        val l = length()
        return if (l < 1e-6f) Vec2(0f, 0f) else Vec2(x / l, y / l)
    }

    fun perpendicular(): Vec2 = Vec2(-y, x)

    companion object {
        val ZERO = Vec2(0f, 0f)
    }
}

/** Point in 2.5D space. Z is per-object depth, not perspective. */
data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)

    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
    }
}

/**
 * 4x4 matrix, column-major to match GLSL / OpenGL conventions.
 * Index = column * 4 + row.
 */
class Mat4(private val e: FloatArray) {

    init {
        require(e.size == 16) { "Mat4 requires exactly 16 floats, got ${e.size}" }
    }

    operator fun get(index: Int): Float = e[index]

    fun toFloatArray(): FloatArray = e.copyOf()

    /** Transform a point (w = 1). */
    fun transform(p: Vec3): Vec3 = Vec3(
        e[0] * p.x + e[4] * p.y + e[8] * p.z + e[12],
        e[1] * p.x + e[5] * p.y + e[9] * p.z + e[13],
        e[2] * p.x + e[6] * p.y + e[10] * p.z + e[14],
    )

    /** Returns this * other. */
    fun times(other: Mat4): Mat4 {
        val r = FloatArray(16)
        for (col in 0 until 4) {
            for (row in 0 until 4) {
                var sum = 0f
                for (k in 0 until 4) {
                    sum += e[k * 4 + row] * other[k * 4 + col]
                }
                r[col * 4 + row] = sum
            }
        }
        return Mat4(r)
    }

    companion object {
        fun identity(): Mat4 = Mat4(
            floatArrayOf(
                1f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f,
                0f, 0f, 1f, 0f,
                0f, 0f, 0f, 1f,
            )
        )

        fun translation(x: Float, y: Float, z: Float = 0f): Mat4 = Mat4(
            floatArrayOf(
                1f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f,
                0f, 0f, 1f, 0f,
                x, y, z, 1f,
            )
        )

        fun scale(sx: Float, sy: Float, sz: Float = 1f): Mat4 = Mat4(
            floatArrayOf(
                sx, 0f, 0f, 0f,
                0f, sy, 0f, 0f,
                0f, 0f, sz, 0f,
                0f, 0f, 0f, 1f,
            )
        )

        fun rotationZ(radians: Float): Mat4 {
            val c = kotlin.math.cos(radians)
            val s = kotlin.math.sin(radians)
            return Mat4(
                floatArrayOf(
                    c, s, 0f, 0f,
                    -s, c, 0f, 0f,
                    0f, 0f, 1f, 0f,
                    0f, 0f, 0f, 1f,
                )
            )
        }

        /** Maps a screen-space canvas (origin top-left, Y down) into clip space. */
        fun screenOrtho(width: Float, height: Float, zoom: Float, offsetX: Float, offsetY: Float): Mat4 {
            val sx = 2f * zoom / width
            val sy = -2f * zoom / height
            return Mat4(
                floatArrayOf(
                    sx, 0f, 0f, 0f,
                    0f, sy, 0f, 0f,
                    0f, 0f, -1f, 0f,
                    -sx * offsetX - 1f, -sy * offsetY + 1f, 0f, 1f,
                )
            )
        }
    }
}

/**
 * Scales then rotates [p] around [origin]. Rotation is in degrees and is
 * positive from +X toward +Y (clockwise on screen, counter-clockwise in a
 * Y-up sense). Used by the transform box and by curve/stroke transforms.
 */
fun transformPoint(
    p: Vec2,
    origin: Vec2,
    scaleX: Float,
    scaleY: Float,
    rotationDegrees: Float,
): Vec2 {
    val dx = (p.x - origin.x) * scaleX
    val dy = (p.y - origin.y) * scaleY
    if (rotationDegrees == 0f) return Vec2(origin.x + dx, origin.y + dy)
    val rad = rotationDegrees * kotlin.math.PI / 180.0
    val c = kotlin.math.cos(rad).toFloat()
    val s = kotlin.math.sin(rad).toFloat()
    return Vec2(origin.x + dx * c - dy * s, origin.y + dx * s + dy * c)
}
