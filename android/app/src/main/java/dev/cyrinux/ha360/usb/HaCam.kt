package dev.cyrinux.ha360.usb

import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

data class CameraInfo(val model: String, val firmware: String, val protocol: String, val thermal: Int)

/** One H.264 access unit (Annex-B) plus the metadata of its last chunk. */
class Frame(val data: ByteArray, val resCode: Int, val thermal: Int)

/** Camera session on top of [BotTransport]. Methods block: call them off the main thread. */
class HaCam(private val usb: BotTransport) : AutoCloseable {

    private var keepalive: ScheduledExecutorService? = null

    fun open() {
        usb.reset()
        openCommunication()
        keepalive = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "ha360-keepalive").apply { isDaemon = true }
        }.also { ex ->
            ex.scheduleWithFixedDelay(
                { runCatching { usb.read(byteArrayOf(0x7a, 0x03, 0xff.toByte())) } },
                KEEPALIVE_MS, KEEPALIVE_MS, TimeUnit.MILLISECONDS,
            )
        }
    }

    private fun openCommunication() {
        repeat(200) {
            when (val s = usb.read(Protocol.cdb(0x00, 0x01)).firstOrNull()?.toInt()?.and(0xff)) {
                0 -> return
                1 -> Thread.sleep(100)
                else -> throw CameraException("open communication failed ($s)")
            }
        }
        throw CameraException("camera stayed busy")
    }

    /** Simple command; reopens the session once if the camera dozed off (0xff). */
    private fun simple(b1: Int, b2: Int, extra: Map<Int, Int> = emptyMap()): ByteArray {
        val r = usb.read(Protocol.cdb(b1, b2, extra))
        if (r.firstOrNull() != 0xff.toByte()) return r
        openCommunication()
        return usb.read(Protocol.cdb(b1, b2, extra))
    }

    fun info(): CameraInfo {
        val i = simple(0x03, 0x01)
        val v = simple(0x03, 0x02)
        val s = simple(0x03, 0x30)
        return CameraInfo(
            model = Protocol.cString(i, 1, 32),
            firmware = Protocol.cString(i, 97, 32),
            protocol = Protocol.cString(v, 1, 32),
            thermal = s.getOrNull(4)?.toInt() ?: 0,
        )
    }

    fun clearPictureBuffer() {
        simple(0x01, 0x85)
    }

    fun liveStart(res: Protocol.LiveRes) {
        val r = simple(0x01, 0x01, mapOf(9 to res.code))
        if (r.firstOrNull()?.toInt() != 0) throw CameraException("start live view failed (${r.firstOrNull()})")
    }

    fun liveStop() {
        simple(0x01, 0x02)
    }

    /** Next live-view access unit, or null when the camera has none ready yet. */
    fun frame(): Frame? {
        val buf = ByteArrayOutputStream()
        while (true) {
            val c = Protocol.parseChunk(usb.read(Protocol.cdb(0x05, 0x01)), lenAt = 28)
            if (c.status == 1 && buf.size() == 0) return null
            if (c.status != 0) throw CameraException("get frame failed (${c.status})")
            buf.write(c.payload)
            if (buf.size() > MAX_FRAME) throw CameraException("frame larger than ${MAX_FRAME} bytes")
            if (c.last) return Frame(buf.toByteArray(), c.meta[4].toInt() and 0xff, c.meta[20].toInt() and 0xff)
        }
    }

    fun powerOff() {
        runCatching { simple(0x01, 0xf0) }
    }

    override fun close() {
        keepalive?.shutdownNow()
        keepalive = null
        runCatching { usb.read(Protocol.cdbWithU32(0x00, 0x02, 12, 300, mapOf(8 to 1))) }
        usb.close()
    }

    private companion object {
        const val KEEPALIVE_MS = 500L
        const val MAX_FRAME = 4 * 1024 * 1024
    }
}
