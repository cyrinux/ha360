package dev.cyrinux.ha360.gl

import kotlin.math.sqrt

/**
 * Keeps the panorama's horizon level using the phone's gravity sensor.
 *
 * The camera plugs into the phone's USB-C port, so its vertical axis is the
 * phone's long axis, pointing away from the phone (camera "up" = phone -Y when
 * the camera hangs below the phone). Camera frame used by the shader: x right,
 * y up, -z = longitude 0. Mapping from phone axes: y_c = -Y_p, z_c = Z_p, x_c = -X_p.
 */
object Level {
    /** Column-major 3x3 identity. */
    val IDENTITY = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

    /**
     * World-to-camera rotation (column-major mat3 for glUniformMatrix3fv) given a
     * gravity-sensor reading in phone coordinates (it points away from the ground).
     * Returns [IDENTITY] for a reading too small to trust.
     */
    fun cameraFromWorld(gravity: FloatArray): FloatArray {
        val n = sqrt(gravity[0] * gravity[0] + gravity[1] * gravity[1] + gravity[2] * gravity[2])
        if (n < MIN_G) return IDENTITY
        // World "up" expressed in the camera frame.
        val a = floatArrayOf(-gravity[0] / n, -gravity[1] / n, gravity[2] / n)
        // R (row-major) maps camera → world; read column-major by GL it is Rᵀ = world → camera.
        return alignToUp(a)
    }

    /** Rotation (row-major) taking unit vector [a] onto +Y, smallest angle. */
    internal fun alignToUp(a: FloatArray): FloatArray {
        val c = a[1] // a · (0,1,0)
        if (c < -1f + EPS) return floatArrayOf(1f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, -1f) // 180° about X
        // v = a × (0,1,0) = (-a.z, 0, a.x)
        val vx = -a[2]
        val vz = a[0]
        val k = 1f / (1f + c)
        // R = I + [v]x + [v]x² · k, with vy = 0.
        return floatArrayOf(
            1f - vz * vz * k, -vz, vx * vz * k,
            vz, 1f - (vx * vx + vz * vz) * k, -vx,
            vx * vz * k, vx, 1f - vx * vx * k,
        )
    }

    /** Row-major 3x3 times vector. */
    internal fun apply(m: FloatArray, v: FloatArray) = floatArrayOf(
        m[0] * v[0] + m[1] * v[1] + m[2] * v[2],
        m[3] * v[0] + m[4] * v[1] + m[5] * v[2],
        m[6] * v[0] + m[7] * v[1] + m[8] * v[2],
    )

    private const val MIN_G = 1f
    private const val EPS = 1e-4f
}
