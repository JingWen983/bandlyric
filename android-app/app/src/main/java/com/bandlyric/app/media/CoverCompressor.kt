package com.bandlyric.app.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.util.Base64
import java.io.ByteArrayOutputStream
import kotlin.math.min

data class CoverPayload(
    val mime: String,
    val bgColor: String,
    val sizePx: Int,
    val sizeBytes: Int,
    val chunks: List<String>
)

/**
 * Computes a vivid yet dark OLED ambient backdrop color from album art, renders crisp
 * anti-aliased rounded corners, encodes to baseline JPEG or compact quantized PNG,
 * and splits into 1024-char Base64 chunks.
 */
object CoverCompressor {

    private const val JPEG_PRIMARY_SIZE_PX = 160
    private const val JPEG_FALLBACK_SIZE_PX = 128
    private const val JPEG_MAX_BYTES = 10_000
    private const val PNG_MAX_BYTES = 24_000
    private val PNG_SIZE_LADDER = intArrayOf(112, 96, 80, 64, 48)
    private const val CHUNK_CHAR_SIZE = 1_024
    private const val DEFAULT_BG_COLOR = "#000000"

    /**
     * Fast content hash of a cover bitmap so we detect when a player updates
     * the album art asynchronously after already updating title/artist.
     */
    fun computeBitmapHash(bitmap: Bitmap): Int {
        val sample = Bitmap.createScaledBitmap(bitmap, 12, 12, true)
        var hash = 17
        for (y in 0 until sample.height) {
            for (x in 0 until sample.width) {
                // Quantize slightly so harmless re-decoding yields the same hash
                val p = sample.getPixel(x, y) and 0xF8F8F8
                hash = hash * 31 + p
            }
        }
        if (sample !== bitmap) {
            sample.recycle()
        }
        return if (hash == 0) 1 else hash
    }

    fun extractAmbientColorHex(bitmap: Bitmap): String {
        val sample = Bitmap.createScaledBitmap(bitmap, 16, 16, true)
        val hsv = FloatArray(3)
        // Score 12 hue buckets weighted by saturation & mid-brightness so the cover's
        // signature color pops instead of washing out to muddy gray.
        val bucketWeight = FloatArray(12)
        val bucketR = FloatArray(12)
        val bucketG = FloatArray(12)
        val bucketB = FloatArray(12)
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        val total = sample.width * sample.height

        for (y in 0 until sample.height) {
            for (x in 0 until sample.width) {
                val p = sample.getPixel(x, y)
                val r = Color.red(p)
                val g = Color.green(p)
                val b = Color.blue(p)
                rSum += r
                gSum += g
                bSum += b

                Color.RGBToHSV(r, g, b, hsv)
                val s = hsv[1]
                val v = hsv[2]
                if (s >= 0.16f && v >= 0.12f && v <= 0.96f) {
                    val idx = ((hsv[0] / 30f).toInt()).coerceIn(0, 11)
                    val w = s * s * (0.4f + v * 0.6f)
                    bucketWeight[idx] += w
                    bucketR[idx] += r * w
                    bucketG[idx] += g * w
                    bucketB[idx] += b * w
                }
            }
        }
        if (sample !== bitmap) {
            sample.recycle()
        }

        var bestIdx = -1
        var bestWeight = 0f
        for (i in 0 until 12) {
            if (bucketWeight[i] > bestWeight) {
                bestWeight = bucketWeight[i]
                bestIdx = i
            }
        }

        val chosenColor = if (bestIdx >= 0 && bestWeight > 0.5f) {
            val w = bucketWeight[bestIdx]
            Color.rgb(
                (bucketR[bestIdx] / w).toInt().coerceIn(0, 255),
                (bucketG[bestIdx] / w).toInt().coerceIn(0, 255),
                (bucketB[bestIdx] / w).toInt().coerceIn(0, 255)
            )
        } else {
            Color.rgb(
                (rSum / total).toInt(),
                (gSum / total).toInt(),
                (bSum / total).toInt()
            )
        }

        Color.colorToHSV(chosenColor, hsv)
        if (bestIdx >= 0 && bestWeight > 0.5f) {
            // Vivid, unmistakable hue yet deep & dark for OLED readability
            hsv[1] = (hsv[1] * 1.25f).coerceIn(0.50f, 0.85f)
            hsv[2] = 0.17f
        } else {
            // Monochrome cover: keep very dark subtle neutral
            hsv[1] = (hsv[1] * 0.6f).coerceIn(0.0f, 0.18f)
            hsv[2] = 0.09f
        }
        val toned = Color.HSVToColor(hsv)
        return String.format("#%06X", 0xFFFFFF and toned)
    }

    fun compressAndChunk(bitmap: Bitmap, usePng: Boolean = false): CoverPayload {
        val bgColorHex = extractAmbientColorHex(bitmap)
        val bgColorInt = Color.parseColor(bgColorHex)

        val (mime, sizePx, bytes) = if (usePng) {
            var chosenSize = PNG_SIZE_LADDER.last()
            var chosenBytes = ByteArray(0)
            for (sz in PNG_SIZE_LADDER) {
                val candidate = encodePng(bitmap, sz)
                chosenSize = sz
                chosenBytes = candidate
                if (candidate.size <= PNG_MAX_BYTES) {
                    break
                }
            }
            Triple("image/png", chosenSize, chosenBytes)
        } else {
            var chosenSize = JPEG_PRIMARY_SIZE_PX
            var jpg = encodeJpegUnderBudget(bitmap, JPEG_PRIMARY_SIZE_PX, JPEG_MAX_BYTES, bgColorInt)
            if (jpg.size > JPEG_MAX_BYTES) {
                chosenSize = JPEG_FALLBACK_SIZE_PX
                jpg = encodeJpegUnderBudget(bitmap, JPEG_FALLBACK_SIZE_PX, JPEG_MAX_BYTES, bgColorInt)
            }
            Triple("image/jpeg", chosenSize, jpg)
        }

        if (bytes.isEmpty() || bytes.size > 36_000) {
            return CoverPayload(mime = mime, bgColor = bgColorHex, sizePx = sizePx, sizeBytes = bytes.size, chunks = emptyList())
        }

        val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val chunks = mutableListOf<String>()
        var idx = 0
        while (idx < base64.length) {
            val end = min(idx + CHUNK_CHAR_SIZE, base64.length)
            chunks.add(base64.substring(idx, end))
            idx = end
        }
        return CoverPayload(mime = mime, bgColor = bgColorHex, sizePx = sizePx, sizeBytes = bytes.size, chunks = chunks)
    }

    private fun encodePng(bitmap: Bitmap, sizePx: Int): ByteArray {
        val rounded = scaleCenterCropRounded(bitmap, sizePx, bgFillColor = null)
        // Quantize RGB channels to 5-6-5 bits so Deflate shrinks photographic PNGs dramatically
        // while preserving transparent rounded corners and smooth visual appearance on OLED.
        val pixels = IntArray(sizePx * sizePx)
        rounded.getPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
        for (i in pixels.indices) {
            val p = pixels[i]
            val a = p and 0xFF000000.toInt()
            if (a != 0) {
                val r = p and 0x00F80000
                val g = p and 0x0000FC00
                val b = p and 0x000000F8
                pixels[i] = a or r or g or b
            }
        }
        rounded.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)

        val out = ByteArrayOutputStream()
        rounded.compress(Bitmap.CompressFormat.PNG, 100, out)
        rounded.recycle()
        return out.toByteArray()
    }

    private fun encodeJpegUnderBudget(
        bitmap: Bitmap,
        sizePx: Int,
        maxBytes: Int,
        bgColor: Int
    ): ByteArray {
        val rounded = scaleCenterCropRounded(bitmap, sizePx, bgFillColor = bgColor)
        var quality = 74
        var bytes: ByteArray
        do {
            val out = ByteArrayOutputStream()
            rounded.compress(Bitmap.CompressFormat.JPEG, quality, out)
            bytes = out.toByteArray()
            quality -= 10
        } while (bytes.size > maxBytes && quality >= 30)
        rounded.recycle()
        return bytes
    }

    private fun scaleCenterCropRounded(src: Bitmap, size: Int, bgFillColor: Int?): Bitmap {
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

        val result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        if (bgFillColor != null) {
            canvas.drawColor(bgFillColor)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val rect = RectF(0f, 0f, size.toFloat(), size.toFloat())
        val radius = size * 0.15f
        if (bgFillColor != null) {
            val layerId = canvas.saveLayer(rect, null)
            canvas.drawRoundRect(rect, radius, radius, paint)
            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            canvas.drawBitmap(scaled, 0f, 0f, paint)
            paint.xfermode = null
            canvas.restoreToCount(layerId)
        } else {
            canvas.drawRoundRect(rect, radius, radius, paint)
            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            canvas.drawBitmap(scaled, 0f, 0f, paint)
            paint.xfermode = null
        }
        if (scaled !== src) {
            scaled.recycle()
        }
        return result
    }

    fun defaultBgColor(): String = DEFAULT_BG_COLOR
}
