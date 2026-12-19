package com.bandlyric.app.media

import android.graphics.Bitmap
import android.util.Base64
import java.io.ByteArrayOutputStream
import kotlin.math.min

data class CoverPayload(
    val mime: String,
    val chunks: List<String>
)

/**
 * Downscales album art to match the band's rendered 72x72px cover slot 1:1
 * (zero resizing needed on the band), encodes to baseline JPEG or PNG, and
 * splits into 1024-char Base64 chunks (exact multiple of 4 for streaming decode).
 */
object CoverCompressor {

    private const val JPEG_SIZE_PX = 72
    private const val JPEG_MAX_BYTES = 4_000
    private const val PNG_PRIMARY_SIZE_PX = 64
    private const val PNG_FALLBACK_SIZE_PX = 48
    private const val PNG_MAX_BYTES = 16_000
    private const val CHUNK_CHAR_SIZE = 1_024

    fun compressAndChunk(bitmap: Bitmap, usePng: Boolean = false): CoverPayload {
        val (mime, bytes) = if (usePng) {
            var png = encodePng(bitmap, PNG_PRIMARY_SIZE_PX)
            if (png.size > PNG_MAX_BYTES) {
                png = encodePng(bitmap, PNG_FALLBACK_SIZE_PX)
            }
            if (png.size > PNG_MAX_BYTES) {
                return CoverPayload(mime = "image/png", chunks = emptyList())
            }
            "image/png" to png
        } else {
            val jpg = encodeJpegUnderBudget(bitmap, JPEG_SIZE_PX, JPEG_MAX_BYTES)
            if (jpg.size > JPEG_MAX_BYTES * 2) {
                return CoverPayload(mime = "image/jpeg", chunks = emptyList())
            }
            "image/jpeg" to jpg
        }

        val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val chunks = mutableListOf<String>()
        var idx = 0
        while (idx < base64.length) {
            val end = min(idx + CHUNK_CHAR_SIZE, base64.length)
            chunks.add(base64.substring(idx, end))
            idx = end
        }
        return CoverPayload(mime = mime, chunks = chunks)
    }

    private fun encodePng(bitmap: Bitmap, sizePx: Int): ByteArray {
        val scaled = scaleCenterCrop(bitmap, sizePx)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
        if (scaled !== bitmap) {
            scaled.recycle()
        }
        return out.toByteArray()
    }

    private fun encodeJpegUnderBudget(bitmap: Bitmap, sizePx: Int, maxBytes: Int): ByteArray {
        val scaled = scaleCenterCrop(bitmap, sizePx)
        var quality = 72
        var bytes: ByteArray
        do {
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            bytes = out.toByteArray()
            quality -= 12
        } while (bytes.size > maxBytes && quality >= 24)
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
