package dev.cyrinux.ha360.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.random.Random

class CameraException(message: String) : IOException(message)

/**
 * USB mass-storage Bulk-Only Transport carrying the camera's vendor CDBs.
 * Every exchange is serialised: the camera handles one command at a time.
 */
class BotTransport private constructor(
    private val conn: UsbDeviceConnection,
    private val iface: UsbInterface,
    private val epOut: UsbEndpoint,
    private val epIn: UsbEndpoint,
) : AutoCloseable {

    private val lock = Any()
    private val chunk = ByteArray(Protocol.CHUNK)

    fun read(cdb: ByteArray, timeoutMs: Int = 2000): ByteArray = synchronized(lock) {
        val tag = Random.nextInt()
        val cbw = Protocol.cbw(tag, Protocol.READ_LEN, dataIn = true, cdb = cdb)
        if (conn.bulkTransfer(epOut, cbw, cbw.size, timeoutMs) != cbw.size) {
            throw CameraException("command ${hex(cdb)} not accepted")
        }
        val out = ByteArrayOutputStream()
        while (true) {
            val n = conn.bulkTransfer(epIn, chunk, chunk.size, timeoutMs)
            if (n <= 0) throw CameraException("no reply to ${hex(cdb)} ($n)")
            if (Protocol.endsWithCsw(chunk, n, tag)) {
                out.write(chunk, 0, n - Protocol.CSW_LEN)
                return out.toByteArray()
            }
            out.write(chunk, 0, n)
            if (out.size() > Protocol.READ_LEN) throw CameraException("reply to ${hex(cdb)} overran")
        }
        @Suppress("UNREACHABLE_CODE")
        error("unreachable")
    }

    /** Class-specific Bulk-Only Mass Storage Reset; harmless if the camera ignores it. */
    fun reset(): Boolean = synchronized(lock) {
        conn.controlTransfer(0x21, 0xff, 0, iface.id, null, 0, 2000) >= 0
    }

    override fun close() {
        synchronized(lock) {
            conn.releaseInterface(iface)
            conn.close()
        }
    }

    companion object {
        fun hex(b: ByteArray): String = b.take(3).joinToString(" ") { "%02x".format(it) }

        fun open(device: UsbDevice, conn: UsbDeviceConnection): BotTransport {
            val iface = (0 until device.interfaceCount).map(device::getInterface)
                .firstOrNull { it.interfaceClass == UsbConstants.USB_CLASS_VENDOR_SPEC }
                ?: device.getInterface(0)
            val eps = (0 until iface.endpointCount).map(iface::getEndpoint)
                .filter { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK }
            val epOut = eps.firstOrNull { it.direction == UsbConstants.USB_DIR_OUT }
            val epIn = eps.firstOrNull { it.direction == UsbConstants.USB_DIR_IN }
            if (epOut == null || epIn == null) {
                conn.close()
                throw CameraException("camera has no bulk endpoints")
            }
            if (!conn.claimInterface(iface, true)) {
                conn.close()
                throw CameraException("could not claim the camera interface")
            }
            return BotTransport(conn, iface, epOut, epIn)
        }
    }
}
