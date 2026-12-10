package dev.cyrinux.ha360.gl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectionTest {
    @Test fun cycleVisitsEveryProjectionAndWraps() {
        val seen = generateSequence(Projection.SPHERE) { it.next() }.take(Projection.entries.size).toList()
        assertEquals(Projection.entries, seen)
        assertEquals(Projection.SPHERE, Projection.FLAT.next())
    }

    @Test fun orbitDistancesMatchTheStockPlayerModel() {
        assertEquals(0f, Projection.SPHERE.distance, 0f)
        // Eye on the sphere surface = stereographic little planet.
        assertEquals(1f, Projection.LITTLE_PLANET.distance, 0f)
        assertTrue(Projection.CRYSTAL_BALL.distance > 1f)
        assertTrue(Projection.CRYSTAL_BALL.nearHit)
        assertFalse(Projection.LITTLE_PLANET.nearHit)
    }

    @Test fun crystalBallFitsInItsDefaultFieldOfView() {
        val p = Projection.CRYSTAL_BALL
        val ballAngularDiameter = 2 * Math.asin(1.0 / p.distance)
        assertTrue(ballAngularDiameter < p.defaultFov)
    }

    @Test fun littlePlanetLooksStraightDownByDefault() {
        assertEquals(ViewState.MAX_PITCH, Projection.LITTLE_PLANET.defaultPitch, 0f)
    }

    @Test fun projectedAppliesDefaultsButKeepsHeading() {
        val s = ViewState(yaw = 1.2f, pitch = 0.3f, fov = 0.7f).projected(Projection.LITTLE_PLANET)
        assertEquals(1.2f, s.yaw, 0f)
        assertEquals(Projection.LITTLE_PLANET.defaultPitch, s.pitch, 0f)
        assertEquals(Projection.LITTLE_PLANET.defaultFov, s.fov, 0f)
    }

    @Test fun resetKeepsProjection() {
        val s = ViewState(yaw = 2f).projected(Projection.CRYSTAL_BALL).zoomed(2f).reset()
        assertEquals(Projection.CRYSTAL_BALL, s.projection)
        assertEquals(0f, s.yaw, 0f)
        assertEquals(Projection.CRYSTAL_BALL.defaultFov, s.fov, 0f)
    }

    @Test fun flatIsDerivedFromProjection() {
        assertTrue(ViewState(projection = Projection.FLAT).flat)
        assertFalse(ViewState().flat)
    }
}
