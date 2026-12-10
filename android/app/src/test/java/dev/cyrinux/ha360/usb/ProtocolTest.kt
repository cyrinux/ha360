package dev.cyrinux.ha360.usb

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test fun cdbPutsOpcodeCommandAndExtras() {
        val c = Protocol.cdb(0x01, 0x01, mapOf(9 to 10))
        assertEquals(16, c.size)
        assertArrayEquals(bytes(0x7a, 0x01, 0x01, 0, 0, 0, 0, 0, 0, 10, 0, 0, 0, 0, 0, 0), c)
    }

    @Test fun cdbWithU32IsLittleEndian() {
        val c = Protocol.cdbWithU32(0x05, 0x02, 8, 0x01020304)
        assertArrayEquals(bytes(0x04, 0x03, 0x02, 0x01), c.copyOfRange(8, 12))
    }

    @Test fun cdbWithU32KeepsOtherExtras() {
        val c = Protocol.cdbWithU32(0x00, 0x02, 12, 300, mapOf(8 to 1))
        assertEquals(1, c[8].toInt())
        assertEquals(300, Protocol.u32le(c, 12))
    }

    @Test fun cbwLayout() {
        val cdb = Protocol.cdb(0x03, 0xff)
        val b = Protocol.cbw(0x11223344, 65536, dataIn = true, cdb = cdb)
        assertEquals(31, b.size)
        assertArrayEquals("USBC".toByteArray(), b.copyOfRange(0, 4))
        assertArrayEquals(bytes(0x11, 0x22, 0x33, 0x44), b.copyOfRange(4, 8))
        assertEquals(65536, Protocol.u32le(b, 8))
        assertEquals(0x80.toByte(), b[12])
        assertEquals(16, b[14].toInt())
        assertArrayEquals(cdb, b.copyOfRange(15, 31))
    }

    @Test fun cbwDataOutFlag() {
        assertEquals(0, Protocol.cbw(1, 0, dataIn = false, cdb = Protocol.cdb(0, 1))[12].toInt())
    }

    @Test fun cswDetectionMatchesTag() {
        val data = bytes(9, 9, 9) + "USBS".toByteArray() + bytes(0xaa, 0xbb, 0xcc, 0xdd) + ByteArray(5)
        assertTrue(Protocol.endsWithCsw(data, data.size, 0xaabbccdd.toInt()))
        assertFalse(Protocol.endsWithCsw(data, data.size, 0x12345678))
        assertFalse(Protocol.endsWithCsw(data, 12, 0xaabbccdd.toInt()))
    }

    @Test fun cStringStopsAtNul() {
        val b = bytes(0) + "v1.3B00".toByteArray() + bytes(0, 0x41)
        assertEquals("v1.3B00", Protocol.cString(b, 1, 32))
        assertEquals("v1.", Protocol.cString(b, 1, 3))
        assertEquals("", Protocol.cString(b, 99, 4))
    }

    @Test fun parseLiveFrameChunk() {
        val r = ByteArray(32 + 3)
        r[1] = 1
        r[4] = 10
        r[28] = 3
        r[32] = 0x65; r[33] = 0x66; r[34] = 0x67
        val c = Protocol.parseChunk(r, lenAt = 28)
        assertEquals(0, c.status)
        assertTrue(c.last)
        assertArrayEquals(bytes(0x65, 0x66, 0x67), c.payload)
        assertEquals(10, c.meta[4].toInt())
    }

    @Test fun parseBusyChunkHasNoPayload() {
        val c = Protocol.parseChunk(bytes(1, 1), lenAt = 28)
        assertEquals(1, c.status)
        assertFalse(c.last)
        assertEquals(0, c.payload.size)
    }

    @Test fun parseEmptyReply() {
        assertEquals(-1, Protocol.parseChunk(ByteArray(0), 16).status)
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseRejectsLengthPastEnd() {
        val r = ByteArray(24)
        r[16] = 100
        Protocol.parseChunk(r, lenAt = 16)
    }

    @Test fun liveResolutionsAreTwoToOne() {
        Protocol.LiveRes.entries.forEach { assertEquals(it.width, it.height * 2) }
        assertEquals(10, Protocol.LiveRes.R1280.code)
    }
}
