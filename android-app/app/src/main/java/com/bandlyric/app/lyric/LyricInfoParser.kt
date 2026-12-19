package com.bandlyric.app.lyric

import com.bandlyric.app.model.LyricInfoPayload
import com.bandlyric.app.model.LyricLine
import org.json.JSONObject
import kotlin.math.abs

/**
 * Parses JSON written to MediaMetadata.extras.lyricInfo by limczhh/LyricInfo.
 *
 * Expected keys:
 * - Required: songName, artist, lyric, songId
 * - Optional: songMid, album, rawLyric, translation, roma
 */
object LyricInfoParser {

    private val TIME_TAG_REGEX = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")

    fun parse(jsonStr: String?): LyricInfoPayload? {
        if (jsonStr.isNullOrBlank()) return null
        return try {
            val obj = JSONObject(jsonStr)
            val songName = obj.optString("songName", "")
            val artist = obj.optString("artist", "")
            val songId = obj.optString("songId", "").ifBlank { "$songName|$artist" }
            val album = obj.optString("album", "").ifBlank { null }
            val rawLrc = obj.optString("lyric", "")
            val rawTrans = obj.optString("translation", "")

            val mainLines = parseLrc(rawLrc)
            val transLines = if (rawTrans.isNotBlank()) parseLrc(rawTrans) else emptyList()
            val merged = mergeTranslation(mainLines, transLines)

            LyricInfoPayload(
                songId = songId,
                songName = songName,
                artist = artist,
                album = album,
                lines = merged
            )
        } catch (_: Throwable) {
            null
        }
    }

    fun parseLrc(lrc: String): List<LyricLine> {
        if (lrc.isBlank()) return emptyList()
        val result = mutableListOf<LyricLine>()
        lrc.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach

            val matches = TIME_TAG_REGEX.findAll(line).toList()
            if (matches.isEmpty()) return@forEach

            val text = line.substring(matches.last().range.last + 1).trim()
            if (text.isEmpty()) return@forEach

            for (match in matches) {
                val min = match.groupValues[1].toLongOrNull() ?: 0L
                val sec = match.groupValues[2].toLongOrNull() ?: 0L
                val fracRaw = match.groupValues[3]
                val ms = when (fracRaw.length) {
                    0 -> 0L
                    1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                    else -> fracRaw.take(3).toLongOrNull() ?: 0L
                }
                result.add(LyricLine(timeMs = min * 60_000L + sec * 1_000L + ms, text = text))
            }
        }
        return result.sortedBy { it.timeMs }
    }

    private fun mergeTranslation(main: List<LyricLine>, trans: List<LyricLine>): List<LyricLine> {
        if (trans.isEmpty()) return main
        return main.map { line ->
            val nearest = trans.minByOrNull { abs(it.timeMs - line.timeMs) }
            if (nearest != null && abs(nearest.timeMs - line.timeMs) <= 450L) {
                line.copy(translation = nearest.text)
            } else {
                line
            }
        }
    }
}
