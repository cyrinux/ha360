package dev.cyrinux.ha360.video

/** Small, pure helpers over H.264 Annex-B access units. */
object H264 {
    private const val NAL_IDR = 5
    private const val NAL_SPS = 7

    /** NAL unit types present in an Annex-B buffer, in order. */
    fun nalTypes(au: ByteArray): List<Int> =
        (0 until au.size - 3)
            .filter { au[it].toInt() == 0 && au[it + 1].toInt() == 0 && au[it + 2].toInt() == 1 }
            .map { au[it + 3].toInt() and 0x1f }

    /** True for an IDR picture or a buffer carrying an SPS (decoder entry point). */
    fun isKeyFrame(au: ByteArray): Boolean = nalTypes(au).any { it == NAL_IDR || it == NAL_SPS }
}
