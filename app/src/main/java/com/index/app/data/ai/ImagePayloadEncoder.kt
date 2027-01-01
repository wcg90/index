package com.index.app.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.Base64
import kotlin.math.max
import kotlin.math.roundToInt

data class EncodedImagePayload(
    val base64: String,
    val mimeType: String = "image/jpeg",
    val width: Int,
    val height: Int,
    val byteSize: Int,
)

object ImagePayloadEncoder {
    const val MAX_EDGE_PX = 1600
    const val INITIAL_JPEG_QUALITY = 82
    const val FALLBACK_JPEG_QUALITY = 70
    const val MAX_TARGET_BYTES = 3 * 1024 * 1024

    /**
     * Pure helper that computes target width/height capping the longest dimension to [maxEdge]
     * while preserving aspect ratio and never upscaling smaller images.
     */
    internal fun computeScaledDimensions(
        width: Int,
        height: Int,
        maxEdge: Int = MAX_EDGE_PX,
    ): Pair<Int, Int> {
        if (width <= 0 || height <= 0 || maxEdge <= 0) return 0 to 0
        val longest = max(width, height)
        if (longest <= maxEdge) return width to height
        val scale = maxEdge.toDouble() / longest.toDouble()
        val targetW = (width * scale).roundToInt().coerceAtLeast(1)
        val targetH = (height * scale).roundToInt().coerceAtLeast(1)
        return targetW to targetH
    }

    suspend fun encodeUri(
        context: Context,
        uri: Uri,
        maxEdgePx: Int = MAX_EDGE_PX,
    ): Result<EncodedImagePayload> = withContext(Dispatchers.IO) {
        runCatching {
            val appContext = context.applicationContext
            val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                decodeWithImageDecoder(appContext, uri, maxEdgePx)
            } else {
                decodeWithBitmapFactory(appContext, uri, maxEdgePx)
            } ?: error("Unable to read image.")

            val finalBitmap = try {
                val (tw, th) = computeScaledDimensions(bitmap.width, bitmap.height, maxEdgePx)
                if (tw != bitmap.width || th != bitmap.height) {
                    val scaled = Bitmap.createScaledBitmap(bitmap, tw, th, true)
                    if (scaled !== bitmap) bitmap.recycle()
                    scaled
                } else {
                    bitmap
                }
            } catch (t: Throwable) {
                if (!bitmap.isRecycled) bitmap.recycle()
                throw t
            }

            try {
                var bytes = compressJpeg(finalBitmap, INITIAL_JPEG_QUALITY)
                if (bytes.size > MAX_TARGET_BYTES) {
                    bytes = compressJpeg(finalBitmap, FALLBACK_JPEG_QUALITY)
                }
                val base64 = Base64.getEncoder().encodeToString(bytes)
                EncodedImagePayload(
                    base64 = base64,
                    mimeType = "image/jpeg",
                    width = finalBitmap.width,
                    height = finalBitmap.height,
                    byteSize = bytes.size,
                )
            } finally {
                if (!finalBitmap.isRecycled) finalBitmap.recycle()
            }
        }
    }

    private fun decodeWithImageDecoder(
        context: Context,
        uri: Uri,
        maxEdgePx: Int,
    ): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = false
            val (tw, th) = computeScaledDimensions(info.size.width, info.size.height, maxEdgePx)
            if (tw > 0 && th > 0) {
                decoder.setTargetSize(tw, th)
            }
        }
    }

    private fun decodeWithBitmapFactory(
        context: Context,
        uri: Uri,
        maxEdgePx: Int,
    ): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, boundsOpts)
        }
        val origW = boundsOpts.outWidth
        val origH = boundsOpts.outHeight
        if (origW <= 0 || origH <= 0) return null

        var inSampleSize = 1
        while (max(origW / inSampleSize, origH / inSampleSize) > maxEdgePx * 2) {
            inSampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
        }
        return context.contentResolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, decodeOpts)
        }
    }

    private fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray =
        ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            out.toByteArray()
        }
}
