package dev.cyrinux.ha360.gl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Test

class ViewStateTest {
    @Test fun dragTurnsAndReturnsNewState() {
        val s = ViewState()
        val d = s.dragged(100f, 0f, 1000)
        assertNotSame(s, d)
        assertEquals(0f, s.yaw, 0f)
        assertEquals(-0.16f, d.yaw, 1e-5f)
    }

    @Test fun pitchIsClamped() {
        assertEquals(ViewState.MAX_PITCH, ViewState().dragged(0f, 1e6f, 100).pitch, 0f)
        assertEquals(-ViewState.MAX_PITCH, ViewState().dragged(0f, -1e6f, 100).pitch, 0f)
    }

    @Test fun zoomIsClampedAndIgnoresBadScale() {
        assertEquals(ViewState.MIN_FOV, ViewState().zoomed(100f).fov, 0f)
        assertEquals(ViewState.MAX_FOV, ViewState().zoomed(0.01f).fov, 0f)
        assertEquals(ViewState.DEFAULT_FOV, ViewState().zoomed(0f).fov, 0f)
    }

    @Test fun zeroHeightDoesNotDivideByZero() {
        assertEquals(-ViewState.DEFAULT_FOV, ViewState().dragged(1f, 0f, 0).yaw, 1e-5f)
    }
}
