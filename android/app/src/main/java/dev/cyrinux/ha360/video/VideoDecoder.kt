package dev.cyrinux.ha360.video

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.view.Surface

/**
 * Hardware H.264 decoder rendering straight into [surface].
 * Waits for the first key frame, then decodes; drops frames instead of lagging.
 * Not thread-safe: feed it from a single thread.
 */
class VideoDecoder(private val surface: Surface, private val width: Int, private val height: Int) : AutoCloseable {

    private var codec: MediaCodec? = null
    private var pts = 0L
    private val info = MediaCodec.BufferInfo()

    fun feed(au: ByteArray) {
        val c = codec ?: if (H264.isKeyFrame(au)) start() else return
        val idx = c.dequeueInputBuffer(INPUT_WAIT_US)
        if (idx >= 0) {
            val buf = c.getInputBuffer(idx)
            if (buf != null && au.size <= buf.capacity()) {
                buf.clear()
                buf.put(au)
                c.queueInputBuffer(idx, 0, au.size, pts, 0)
                pts += FRAME_US
            } else {
                c.queueInputBuffer(idx, 0, 0, pts, 0)
            }
        }
        drain(c)
    }

    private fun start(): MediaCodec {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, MAX_INPUT)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
        }
        return MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).also {
            it.configure(format, surface, null, 0)
            it.start()
            codec = it
        }
    }

    private fun drain(c: MediaCodec) {
        while (true) {
            val idx = c.dequeueOutputBuffer(info, 0)
            when {
                idx >= 0 -> c.releaseOutputBuffer(idx, true)
                idx == MediaCodec.INFO_TRY_AGAIN_LATER -> return
                else -> Unit // format or buffers changed: keep draining
            }
        }
    }

    override fun close() {
        codec?.let {
            runCatching { it.stop() }
            it.release()
        }
        codec = null
    }

    private companion object {
        const val INPUT_WAIT_US = 20_000L
        const val FRAME_US = 40_000L
        const val MAX_INPUT = 4 * 1024 * 1024
    }
}
