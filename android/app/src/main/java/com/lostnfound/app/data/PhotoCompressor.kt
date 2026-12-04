package com.lostnfound.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.inject.Inject
import kotlin.math.max

/** Turns a picked photo into a small, upright JPEG with no metadata (decision 0012). */
interface PhotoCompressor {
    /** [uri] is the content:// address from the photo picker, as a string so ViewModels stay testable. */
    suspend fun compress(uri: String): ByteArray
}

class AndroidPhotoCompressor @Inject constructor(
    @ApplicationContext private val context: Context,
) : PhotoCompressor {

    override suspend fun compress(uri: String): ByteArray = withContext(Dispatchers.IO) {
        val source = uri.toUri()
        val resolver = context.contentResolver
        fun open() = resolver.openInputStream(source) ?: throw IOException("Couldn't open that photo.")

        // 1. Read only the size, then decode at a reduced scale: a 12 MP photo decoded in full
        //    takes ~48 MB of memory; decoding at 1/2 or 1/4 scale takes a fraction of that.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("That file isn't a photo the app can read.")
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        val decoded = open().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            ?: throw IOException("That file isn't a photo the app can read.")

        // 2. Phones often store photos sideways plus an "orientation" tag. The new JPEG won't carry
        //    the tag, so turn the pixels upright now.
        val orientation = open().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }

        // 3. Shrink to fit 1600 px and rotate in one step.
        val scale = minOf(1f, MAX_SIDE.toFloat() / max(decoded.width, decoded.height))
        val matrix = Matrix().apply {
            postScale(scale, scale)
            applyOrientation(orientation)
        }
        val upright = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)

        // 4. A fresh JPEG has no EXIF, so GPS and other metadata stay on the phone.
        val out = ByteArrayOutputStream()
        upright.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
        if (upright !== decoded) upright.recycle()
        decoded.recycle()
        out.toByteArray()
    }

    private fun Matrix.applyOrientation(orientation: Int) {
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(270f); postScale(-1f, 1f) }
        }
    }

    companion object {
        const val MAX_SIDE = 1600
        const val QUALITY = 85
    }
}

/** Shrinks each picked photo and uploads it. Returns how many failed. Shared by the report and detail screens. */
class PhotoUploader @Inject constructor(
    private val compressor: PhotoCompressor,
    private val repo: ItemRepository,
) {
    suspend fun upload(itemId: String, uris: List<String>, onProgress: (done: Int) -> Unit = {}): Int {
        var failed = 0
        uris.forEachIndexed { i, uri ->
            onProgress(i)
            try {
                repo.addPhoto(itemId, compressor.compress(uri))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                failed++
            }
        }
        return failed
    }
}

