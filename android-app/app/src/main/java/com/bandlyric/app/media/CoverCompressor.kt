package com.bandlyric.app.media

import android.graphics.Bitmap
import android.util.Base64
import java.io.ByteArrayOutputStream
import kotlin.math.min

/**
 * Downscales and JPEG-compresses album art, then splits into Base64 chunks
 * suitable for Xiaomi Vela interconnect messages.
 */
object CoverCompressor {

    private const val DEFAULT_SIZE_PX = 180
    private const val MAX_BYTES = 18_000
    private const val CHUNK_CHAR_SIZE = 4096

    fun compressAndChunk(
        bitmap: Bitmap,
        targetSizePx: Int = DEFAULT_SIZE_PX,
        maxBytes: Int = MAX_BYTES,
        chunkCharSize: Int = CHUNK_CHAR_SIZE
    ): List<String> {
        val scaled = scaleCenterCrop(bitmap, targetSizePx)
        var quality = 78
        var bytes: ByteArray
        do {
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            bytes = out.toByteArray()
            quality -= 12
        } while (bytes.size > maxBytes && quality >= 30)

        val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val chunks = mutableListOf<String>()
        var idx = 0
        while (idx < base64.length) {
            val end = min(idx + chunkCharSize, base64.length)
            chunks.add(base64.substring(idx, end))
            idx = end
        }
        if (scaled !== bitmap) {
            scaled.recycle()
        }
        return chunks
    }

    private fun scaleCenterCrop(src: Bitmap, size: Int): Bitmap {
        val w = src.width
        val h = src.height
        val side = min(w, h)
        val x = (w - side) / 2
        val y = (h - side) / 2
        val cropped = Bitmap.createBitmap(src, x, y, side, side)
        val scaled = Bitmap.createScaledBitmap(cropped, size, size, true)
        if (cropped !== src && cropped !== scaled) {
            cropped.recycle()
        }
        return scaled
    }
}
