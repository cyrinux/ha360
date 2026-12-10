package dev.cyrinux.ha360.gl

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.GLSurfaceView

/** Feeds the phone's gravity direction to [renderer] so the panorama stays level. */
class GravityLeveler(
    private val sensors: SensorManager,
    private val renderer: PanoRenderer,
    private val view: GLSurfaceView,
) : SensorEventListener {

    private val sensor: Sensor? =
        sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private var smoothed: FloatArray? = null

    var enabled = true
        set(value) {
            field = value
            if (!value) {
                renderer.level = Level.IDENTITY
                view.requestRender()
            } else {
                smoothed?.let(::publish)
            }
        }

    val available: Boolean get() = sensor != null

    fun start() {
        sensor?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }

    fun stop() {
        sensors.unregisterListener(this)
    }

    override fun onSensorChanged(e: SensorEvent) {
        val prev = smoothed
        // Low-pass: the raw accelerometer fallback is noisy; gravity is already smooth.
        val next = if (prev == null) e.values.copyOf(3)
        else FloatArray(3) { prev[it] + SMOOTH * (e.values[it] - prev[it]) }
        smoothed = next
        if (enabled) publish(next)
    }

    private fun publish(g: FloatArray) {
        renderer.level = Level.cameraFromWorld(g)
        view.requestRender()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private companion object {
        const val SMOOTH = 0.2f
    }
}
