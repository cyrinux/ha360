package dev.cyrinux.ha360

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.view.Surface
import dev.cyrinux.ha360.usb.BotTransport
import dev.cyrinux.ha360.usb.CameraException
import dev.cyrinux.ha360.usb.CameraInfo
import dev.cyrinux.ha360.usb.HaCam
import dev.cyrinux.ha360.usb.Protocol.LiveRes
import dev.cyrinux.ha360.video.VideoDecoder

/**
 * Owns the camera and the decoder on one worker thread: connect, live view,
 * resolution switches and shutdown all happen there, in order.
 * Listener callbacks arrive on the worker thread.
 */
class CameraSession(
    private val usbManager: UsbManager,
    private val device: UsbDevice,
    private val surface: Surface,
    initialRes: LiveRes,
    private val listener: Listener,
) {
    interface Listener {
        fun onStep(text: String)
        fun onLive(info: CameraInfo, res: LiveRes)
        fun onStats(fps: Int, warm: Boolean)
        fun onStopped(error: String?)
    }

    @Volatile private var running = true
    @Volatile private var wantedRes = initialRes
    @Volatile private var powerOffOnStop = false
    private val worker = Thread(::run, "ha360-camera")

    fun start() = worker.start()

    fun switchResolution(res: LiveRes) {
        wantedRes = res
    }

    fun stop(powerOff: Boolean = false) {
        powerOffOnStop = powerOff
        running = false
    }

    private fun run() {
        val error = try {
            session()
            null
        } catch (e: CameraException) {
            e.message
        } catch (e: java.io.IOException) {
            e.message ?: "USB error"
        } catch (e: IllegalStateException) {
            e.message ?: "camera error"
        } catch (e: IllegalArgumentException) {
            e.message ?: "bad reply from camera"
        }
        listener.onStopped(error)
    }

    private fun session() {
        listener.onStep("opening USB device")
        val conn = usbManager.openDevice(device) ?: throw CameraException("USB permission denied")
        HaCam(BotTransport.open(device, conn)).use { cam ->
            listener.onStep("opening camera session")
            cam.open()
            listener.onStep("reading camera info")
            val info = cam.info()
            cam.clearPictureBuffer()
            var res = wantedRes
            var decoder = startLive(cam, res)
            listener.onLive(info, res)
            try {
                val stats = FpsCounter()
                while (running) {
                    if (wantedRes != res) {
                        decoder.close()
                        cam.liveStop()
                        res = wantedRes
                        decoder = startLive(cam, res)
                        listener.onLive(info, res)
                    }
                    val f = cam.frame()
                    if (f == null) {
                        Thread.sleep(IDLE_MS)
                        continue
                    }
                    decoder.feed(f.data)
                    stats.tick()?.let { listener.onStats(it, f.thermal != 0) }
                }
            } finally {
                decoder.close()
                runCatching { cam.liveStop() }
                if (powerOffOnStop) cam.powerOff()
            }
        }
    }

    private fun startLive(cam: HaCam, res: LiveRes): VideoDecoder {
        cam.liveStart(res)
        return VideoDecoder(surface, res.width, res.height)
    }

    /** Counts frames and reports frames-per-second once a second. */
    private class FpsCounter {
        private var n = 0
        private var since = System.nanoTime()

        fun tick(): Int? {
            n += 1
            val elapsed = System.nanoTime() - since
            if (elapsed < 1_000_000_000L) return null
            val fps = (n * 1_000_000_000L / elapsed).toInt()
            n = 0
            since = System.nanoTime()
            return fps
        }
    }

    private companion object {
        const val IDLE_MS = 8L
    }
}
