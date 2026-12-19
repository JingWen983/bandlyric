package com.bandlyric.app.media

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import android.util.Base64
import kotlin.math.min

/**
 * Downscales and JPEG-compresses album art to a band-safe budget, then splits
 * into small Base64 chunks suitable for Xiaomi Smart Band 9 Pro (Vela).
 *
 * The band UI renders cover art at 72x72px, so 96x96 (fallback 72x72) keeps it
 * crisp while staying well below Vela QuickJS / BLE memory limits.
 */
object CoverCompressor {

    private const val PRIMARY_SIZE_PX = 96
    private const val FALLBACK_SIZE_PX = 72
    private const val MAX_BYTES = 4_500
    private const val CHUNK_CHAR_SIZE = 1_024

    fun compressAndChunk(
        bitmap: Bitmap,
        targetSizePx: Int = PRIMARY_SIZE_PX,
        maxBytes: Int = MAX_BYTES,
        chunkCharSize: Int = CHUNK_CHAR_SIZE
    ): List<String> {
        var bytes = encodeUnderBudget(bitmap, targetSizePx, maxBytes)
        if (bytes.size > maxBytes && targetSizePx > FALLBACK_SIZE_PX) {
            bytes = encodeUnderBudget(bitmap, FALLBACK_SIZE_PX, maxBytes)
        }
        if (bytes.size > maxBytes * 2) {
            // Hard safety cap so an oversized cover can never crash/reboot the band
            return emptyList()
        }

        val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val chunks = mutableListOf<String>()
        var idx = 0
        while (idx < base64.length) {
            val end = min(idx + chunkCharSize, base64.length)
            chunks.add(base64.substring(idx, end))
            idx = end
        }
        return chunks
    }

    private fun encodeUnderBudget(bitmap: Bitmap, sizePx: Int, maxBytes: Int): ByteArray {
        val scaled = scaleCenterCrop(bitmap, sizePx)
        var quality = 62
        var bytes: ByteArray
        do {
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            bytes = out.toByteArray()
            quality -= 12
        } while (bytes.size > maxBytes && quality >= 22)
        if (scaled !== bitmap) {
            scaled.recycle()
        }
        return bytes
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
