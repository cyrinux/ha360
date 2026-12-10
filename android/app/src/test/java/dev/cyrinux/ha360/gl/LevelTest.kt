package dev.cyrinux.ha360.gl

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.sqrt

class LevelTest {
    private val up = floatArrayOf(0f, 1f, 0f)

    /** GL reads our array column-major, so the shader matrix is the transpose. */
    private fun shaderApply(m: FloatArray, v: FloatArray) = floatArrayOf(
        m[0] * v[0] + m[3] * v[1] + m[6] * v[2],
        m[1] * v[0] + m[4] * v[1] + m[7] * v[2],
        m[2] * v[0] + m[5] * v[1] + m[8] * v[2],
    )

    private fun norm(v: FloatArray): FloatArray {
        val n = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
        return floatArrayOf(v[0] / n, v[1] / n, v[2] / n)
    }

    @Test fun alignToUpMapsVectorOntoUp() {
        listOf(
            floatArrayOf(0f, 1f, 0f), floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 0f, -1f),
            norm(floatArrayOf(0.3f, -0.8f, 0.5f)), norm(floatArrayOf(-0.2f, 0.4f, 0.9f)),
        ).forEach { a -> assertArrayEquals(up, Level.apply(Level.alignToUp(a), a), 1e-5f) }
    }

    @Test fun exactlyUpsideDownFlips() {
        assertArrayEquals(up, Level.apply(Level.alignToUp(floatArrayOf(0f, -1f, 0f)), floatArrayOf(0f, -1f, 0f)), 1e-6f)
    }

    @Test fun cameraOnTopOfUprightPhoneIsIdentity() {
        // Phone upside down (camera on top): gravity reading points along phone -Y.
        assertArrayEquals(Level.IDENTITY, Level.cameraFromWorld(floatArrayOf(0f, -9.81f, 0f)), 1e-6f)
    }

    @Test fun cameraBelowUprightPhoneLooksUpThroughCameraDown() {
        // Upright phone, camera hanging below: world up is camera down.
        val m = Level.cameraFromWorld(floatArrayOf(0f, 9.81f, 0f))
        assertArrayEquals(floatArrayOf(0f, -1f, 0f), shaderApply(m, up), 1e-5f)
    }

    @Test fun tiltedPhoneShaderMapsWorldUpToCameraUpVector() {
        val g = floatArrayOf(2f, -6f, 7f)
        val n = sqrt(4f + 36f + 49f)
        val worldUpInCamera = floatArrayOf(-g[0] / n, -g[1] / n, g[2] / n)
        assertArrayEquals(worldUpInCamera, shaderApply(Level.cameraFromWorld(g), up), 1e-5f)
    }

    @Test fun weakReadingIsIgnored() {
        assertArrayEquals(Level.IDENTITY, Level.cameraFromWorld(floatArrayOf(0.1f, 0.2f, 0f)), 0f)
    }

    @Test fun resultIsARotation() {
        val m = Level.cameraFromWorld(floatArrayOf(3f, 4f, -5f))
        val det = m[0] * (m[4] * m[8] - m[5] * m[7]) - m[1] * (m[3] * m[8] - m[5] * m[6]) + m[2] * (m[3] * m[7] - m[4] * m[6])
        assertEquals(1f, det, 1e-5f)
    }
}
