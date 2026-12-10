package dev.cyrinux.ha360.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Environment
import android.provider.MediaStore
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Saves 360° stills to Pictures/HA360 through MediaStore (no storage permission needed). */
object Gallery {
    private const val QUALITY = 95

    /** [bottomUp] is a GL read-back (rows bottom first). Returns the saved file name. */
    fun savePano(context: Context, bottomUp: Bitmap): String {
        val upright = Bitmap.createBitmap(bottomUp, 0, 0, bottomUp.width, bottomUp.height,
            Matrix().apply { preScale(1f, -1f) }, false)
        val jpeg = ByteArrayOutputStream().use { out ->
            upright.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
            out.toByteArray()
        }
        val tagged = PhotoSphere.tag(jpeg, upright.width, upright.height)
        upright.recycle()
        val name = "HA360_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/HA360")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("could not create $name in the gallery")
        try {
            resolver.openOutputStream(uri)?.use { it.write(tagged) } ?: throw IOException("could not write $name")
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        } catch (e: IOException) {
            resolver.delete(uri, null, null)
            throw e
        }
        return name
    }
}
