package dev.cyrinux.ha360.gl

/**
 * How the 360° sphere is projected on screen.
 *
 * Mirrors the stock app's player: a unit sphere textured with the equirectangular
 * frame, viewed by a camera that orbits [distance] sphere radii away from the
 * centre, looking at it. Distance 0 is the classic inside view; distance 1 puts
 * the eye on the sphere surface, which is the stereographic "little planet";
 * beyond 1 the eye is outside and sees a "crystal ball".
 *
 * [nearHit] selects which ray/sphere intersection is sampled: the far wall when
 * the eye is inside or on the sphere, the front surface when it is outside.
 */
enum class Projection(
    val distance: Float,
    val defaultFov: Float,
    val defaultPitch: Float,
    val nearHit: Boolean,
    val label: String,
) {
    SPHERE(0f, 1.6f, 0f, false, "360°"),
    LITTLE_PLANET(1f, 2.0f, ViewState.MAX_PITCH, false, "Planet"),
    CRYSTAL_BALL(2.6f, 0.9f, 0f, true, "Ball"),
    FLAT(0f, 1.6f, 0f, false, "Flat");

    fun next(): Projection = entries[(ordinal + 1) % entries.size]
}
