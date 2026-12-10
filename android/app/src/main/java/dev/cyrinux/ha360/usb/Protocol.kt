package dev.cyrinux.ha360.usb

/**
 * Wire format of the Huawei EnVizion 360 (CV60, USB 12d1:109b "HA CAM").
 *
 * Vendor SCSI commands (CDB byte 0 = 0x7a read / 0x7b write) carried over
 * USB mass-storage Bulk-Only Transport on a vendor-class interface.
 * Recovered from the abandoned app com.huawei.cvIntl60 1.9.12.20.
 * Everything here is pure so it can be unit tested on the JVM.
 */
object Protocol {
    const val VENDOR_ID = 0x12d1
    const val PRODUCT_ID = 0x109b

    const val READ_LEN = 65536
    const val CHUNK = 16384
    const val CSW_LEN = 13

    private const val CBW_SIGNATURE = 0x55534243 // "USBC"
    private const val CSW_SIGNATURE = 0x55534253 // "USBS"
    private const val OP_READ = 0x7a

    /** Live-view resolution codes (CDB byte 9 of 7a 01 01) and the frame size they produce. */
    enum class LiveRes(val code: Int, val width: Int, val height: Int, val label: String) {
        R1280(10, 1280, 640, "1280"),
        R1920(9, 1920, 960, "1920"),
        R3840(11, 3840, 1920, "4K"),
    }

    fun cdb(b1: Int, b2: Int, extra: Map<Int, Int> = emptyMap()): ByteArray =
        ByteArray(16) { i ->
            when (i) {
                0 -> OP_READ.toByte()
                1 -> b1.toByte()
                2 -> b2.toByte()
                else -> (extra[i] ?: 0).toByte()
            }
        }

    /** CDB with a little-endian uint32 at [offset] (used by close and picture download). */
    fun cdbWithU32(b1: Int, b2: Int, offset: Int, value: Int, extra: Map<Int, Int> = emptyMap()): ByteArray {
        val le = (0 until 4).associate { offset + it to ((value ushr (8 * it)) and 0xff) }
        return cdb(b1, b2, extra + le)
    }

    fun cbw(tag: Int, length: Int, dataIn: Boolean, cdb: ByteArray): ByteArray {
        require(cdb.size <= 16) { "CDB longer than 16 bytes" }
        val out = ByteArray(31)
        putU32be(out, 0, CBW_SIGNATURE)
        putU32be(out, 4, tag)
        putU32le(out, 8, length)
        out[12] = if (dataIn) 0x80.toByte() else 0
        out[13] = 0
        out[14] = 16
        cdb.copyInto(out, 15)
        return out
    }

    /** True when the last 13 bytes of buf[0 until len] are a CSW for [tag]. */
    fun endsWithCsw(buf: ByteArray, len: Int, tag: Int): Boolean {
        if (len < CSW_LEN) return false
        val o = len - CSW_LEN
        return u32be(buf, o) == CSW_SIGNATURE && u32be(buf, o + 4) == tag
    }

    fun u32le(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xff) or
            ((b[o + 1].toInt() and 0xff) shl 8) or
            ((b[o + 2].toInt() and 0xff) shl 16) or
            ((b[o + 3].toInt() and 0xff) shl 24)

    private fun u32be(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xff) shl 24) or
            ((b[o + 1].toInt() and 0xff) shl 16) or
            ((b[o + 2].toInt() and 0xff) shl 8) or
            (b[o + 3].toInt() and 0xff)

    private fun putU32be(b: ByteArray, o: Int, v: Int) {
        for (i in 0 until 4) b[o + i] = (v ushr (24 - 8 * i)).toByte()
    }

    private fun putU32le(b: ByteArray, o: Int, v: Int) {
        for (i in 0 until 4) b[o + i] = (v ushr (8 * i)).toByte()
    }

    /** NUL-terminated ASCII string inside [b] starting at [from], at most [max] bytes. */
    fun cString(b: ByteArray, from: Int, max: Int): String {
        if (from >= b.size) return ""
        val end = (from until minOf(b.size, from + max)).firstOrNull { b[it].toInt() == 0 }
            ?: minOf(b.size, from + max)
        return String(b, from, end - from, Charsets.US_ASCII)
    }

    /** One reply of a chunked download (live frame, thumbnail or picture). */
    data class Chunk(val status: Int, val last: Boolean, val payload: ByteArray, val meta: ByteArray)

    /**
     * Parse a chunked reply: status in byte 0, "last chunk" flag in byte 1,
     * payload length (LE uint32) at [lenAt] and payload right after it.
     * Live frames use lenAt = 28, thumbnails and pictures use lenAt = 16.
     */
    fun parseChunk(r: ByteArray, lenAt: Int): Chunk {
        if (r.isEmpty()) return Chunk(-1, false, ByteArray(0), ByteArray(0))
        val status = r[0].toInt() and 0xff
        if (status != 0 || r.size < lenAt + 4) return Chunk(status, false, ByteArray(0), r)
        val n = u32le(r, lenAt)
        require(n >= 0 && lenAt + 4 + n <= r.size) { "invalid chunk length $n in ${r.size}-byte reply" }
        val start = lenAt + 4
        return Chunk(status, r[1].toInt() == 1, r.copyOfRange(start, start + n), r.copyOfRange(0, lenAt))
    }
}
