package dev.cyrinux.ha360.gl

/** Where the 360° viewer looks. Immutable: every gesture produces a new state. */
data class ViewState(
    val yaw: Float = 0f,
    val pitch: Float = 0f,
    val fov: Float = DEFAULT_FOV,
    val projection: Projection = Projection.SPHERE,
) {
    val flat: Boolean get() = projection == Projection.FLAT

    /** Drag by (dx, dy) screen pixels on a view [heightPx] tall. */
    fun dragged(dx: Float, dy: Float, heightPx: Int): ViewState {
        val k = fov / heightPx.coerceAtLeast(1)
        return copy(yaw = yaw - dx * k, pitch = (pitch + dy * k).coerceIn(-MAX_PITCH, MAX_PITCH))
    }

    /** Pinch: [scale] > 1 means fingers moving apart (zoom in). */
    fun zoomed(scale: Float): ViewState =
        if (scale <= 0f) this else copy(fov = (fov / scale).coerceIn(MIN_FOV, MAX_FOV))

    /** Switch to [p] with its default framing, keeping the heading. */
    fun projected(p: Projection): ViewState =
        copy(projection = p, fov = p.defaultFov, pitch = p.defaultPitch)

    /** Double tap: back to the default framing of the current projection. */
    fun reset(): ViewState = ViewState().projected(projection)

    companion object {
        const val DEFAULT_FOV = 1.6f
        const val MIN_FOV = 0.4f
        const val MAX_FOV = 2.6f
        const val MAX_PITCH = 1.5f
    }
}
