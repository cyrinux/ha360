package dev.cyrinux.ha360.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class H264Test {
    private fun au(vararg nal: Int) = nal.flatMap { listOf(0, 0, 0, 1, it, 0x11) }.map { it.toByte() }.toByteArray()

    @Test fun findsNalTypes() {
        assertEquals(listOf(7, 8, 5), H264.nalTypes(au(0x67, 0x68, 0x65)))
    }

    @Test fun spsOrIdrIsKeyFrame() {
        assertTrue(H264.isKeyFrame(au(0x67, 0x68, 0x65)))
        assertTrue(H264.isKeyFrame(au(0x65)))
    }

    @Test fun sliceIsNotKeyFrame() {
        assertFalse(H264.isKeyFrame(au(0x41)))
        assertFalse(H264.isKeyFrame(ByteArray(2)))
    }
}
