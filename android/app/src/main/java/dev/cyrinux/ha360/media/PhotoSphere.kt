package dev.cyrinux.ha360.media

/** Tags a JPEG as an equirectangular photo sphere (Google GPano XMP) so galleries show it in 360°. */
object PhotoSphere {
    private const val XMP_NS = "http://ns.adobe.com/xap/1.0/\u0000"
    private const val MAX_SEGMENT = 0xffff
    private const val BOM = "\uFEFF"

    fun xmp(w: Int, h: Int): String = """<?xpacket begin="$BOM" id="W5M0MpCehiHzreSzNTczkc9d"?>
<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
<rdf:Description rdf:about="" xmlns:GPano="http://ns.google.com/photos/1.0/panorama/"
 GPano:ProjectionType="equirectangular" GPano:UsePanoramaViewer="True"
 GPano:FullPanoWidthPixels="$w" GPano:FullPanoHeightPixels="$h"
 GPano:CroppedAreaImageWidthPixels="$w" GPano:CroppedAreaImageHeightPixels="$h"
 GPano:CroppedAreaLeftPixels="0" GPano:CroppedAreaTopPixels="0"/>
</rdf:RDF></x:xmpmeta><?xpacket end="w"?>"""

    /** Insert an APP1/XMP segment right after the JPEG SOI marker; returns a new array. */
    fun tag(jpeg: ByteArray, w: Int, h: Int): ByteArray {
        require(jpeg.size >= 2 && jpeg[0] == 0xff.toByte() && jpeg[1] == 0xd8.toByte()) { "not a JPEG" }
        val payload = (XMP_NS + xmp(w, h)).toByteArray(Charsets.UTF_8)
        val segLen = payload.size + 2
        require(segLen <= MAX_SEGMENT) { "XMP too large" }
        val header = byteArrayOf(0xff.toByte(), 0xe1.toByte(), (segLen shr 8).toByte(), segLen.toByte())
        return jpeg.copyOfRange(0, 2) + header + payload + jpeg.copyOfRange(2, jpeg.size)
    }
}
