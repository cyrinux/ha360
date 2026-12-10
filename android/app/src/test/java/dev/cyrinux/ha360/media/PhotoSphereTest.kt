package dev.cyrinux.ha360.media

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoSphereTest {
    private val jpeg = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xdb.toByte(), 1, 2)

    @Test fun insertsApp1RightAfterSoi() {
        val out = PhotoSphere.tag(jpeg, 1920, 960)
        assertArrayEquals(jpeg.copyOfRange(0, 2), out.copyOfRange(0, 2))
        assertEquals(0xe1.toByte(), out[3])
        val segLen = ((out[4].toInt() and 0xff) shl 8) or (out[5].toInt() and 0xff)
        assertEquals(out.size - jpeg.size, segLen + 2)
        assertArrayEquals(jpeg.copyOfRange(2, jpeg.size), out.copyOfRange(out.size - 4, out.size))
    }

    @Test fun xmpDeclaresEquirectangularSize() {
        val text = String(PhotoSphere.tag(jpeg, 3840, 1920), Charsets.UTF_8)
        assertTrue(text.contains("http://ns.adobe.com/xap/1.0/\u0000"))
        assertTrue(text.contains("GPano:ProjectionType=\"equirectangular\""))
        assertTrue(text.contains("GPano:FullPanoWidthPixels=\"3840\""))
        assertTrue(text.contains("GPano:FullPanoHeightPixels=\"1920\""))
    }

    @Test fun inputIsNotMutated() {
        val copy = jpeg.copyOf()
        PhotoSphere.tag(jpeg, 2, 1)
        assertArrayEquals(copy, jpeg)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonJpeg() {
        PhotoSphere.tag(byteArrayOf(1, 2, 3), 2, 1)
    }
}
