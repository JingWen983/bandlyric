package com.bandlyric.app.lyric

import android.util.Log
import com.bandlyric.app.data.BandLyricSettings
import com.bandlyric.app.model.LyricLine
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlin.math.abs
import kotlin.math.roundToLong

data class OnlineLyricResult(
    val source: String,
    val lines: List<LyricLine>,
    val matchedTitle: String = "",
    val matchedArtist: String = ""
)

/**
 * Multi-source online synced-lyric fetcher inspired by FrancoGiudans/Capsulyric.
 * Pure HttpURLConnection (zero extra dependencies), supports:
 *  - NetEase Cloud Music (with translation merging from tlyric)
 *  - LRCLIB (open-source synced LRC database)
 *  - LrcApi (backup synced LRC endpoint)
 *
 * Also exposes [parseLrcWithTranslation] so local MediaMetadata.LYRIC LRC can be parsed cleanly.
 */
object OnlineLyricFetcher {

    private const val TAG = "BandLyricOnline"
    private const val CONNECT_TIMEOUT_MS = 6_000
    private const val READ_TIMEOUT_MS = 6_000
    private const val MAX_CACHE_ENTRIES = 40
    private const val BROWSER_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    private val LRC_TIME_REGEX = Regex("""\[(\d{1,2}):([0-5]\d)(?:\.(\d{1,3}))?]""")
    private val BRACKET_META_REGEX = Regex("""^\[[a-zA-Z]+:.*]$""")
    private val PAREN_CLEAN_REGEX = Regex("""\s*[(\[（【][^)\]）】]*[)\]）】]""")
    private val NON_ALNUM_REGEX = Regex("""[\p{Punct}\s]+""")

    private val cache = object : LinkedHashMap<String, OnlineLyricResult>(MAX_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, OnlineLyricResult>?): Boolean {
            return size > MAX_CACHE_ENTRIES
        }
    }

    fun fetch(
        title: String,
        artist: String,
        album: String = "",
        durationMs: Long = 0L,
        sourcePreference: Int = BandLyricSettings.LYRIC_SOURCE_AUTO,
        bypassCache: Boolean = false
    ): OnlineLyricResult? {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        if (cleanTitle.isBlank() || cleanTitle == "等待播放" || cleanTitle == "未知歌曲") {
            return null
        }

        val cacheKey = buildCacheKey(cleanTitle, cleanArtist, durationMs, sourcePreference)
        if (!bypassCache) {
            synchronized(cache) {
                cache[cacheKey]?.let { return it }
            }
        }

        val order = when (sourcePreference) {
            BandLyricSettings.LYRIC_SOURCE_NETEASE -> listOf(Provider.NETEASE, Provider.LRCLIB, Provider.LRCAPI)
            BandLyricSettings.LYRIC_SOURCE_LRCLIB -> listOf(Provider.LRCLIB, Provider.NETEASE, Provider.LRCAPI)
            BandLyricSettings.LYRIC_SOURCE_LRCAPI -> listOf(Provider.LRCAPI, Provider.NETEASE, Provider.LRCLIB)
            else -> listOf(Provider.NETEASE, Provider.LRCLIB, Provider.LRCAPI)
        }

        for (provider in order) {
            val result = try {
                when (provider) {
                    Provider.NETEASE -> fetchNetease(cleanTitle, cleanArtist, durationMs)
                    Provider.LRCLIB -> fetchLrclib(cleanTitle, cleanArtist, album.trim(), durationMs)
                    Provider.LRCAPI -> fetchLrcApi(cleanTitle, cleanArtist)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Provider $provider failed: ${t.message}")
                null
            }
            if (result != null && result.lines.isNotEmpty()) {
                synchronized(cache) {
                    cache[cacheKey] = result
                }
                return result
            }
        }
        return null
    }

    fun parseLrcWithTranslation(lrc: String, translationLrc: String? = null): List<LyricLine> {
        val rawMain = parseTimedLines(lrc)
        if (rawMain.isEmpty()) return emptyList()
        val rawTrans = if (!translationLrc.isNullOrBlank()) parseTimedLines(translationLrc) else emptyList()

        return rawMain.map { (timeMs, text) ->
            val matchedTrans = if (rawTrans.isNotEmpty()) {
                rawTrans
                    .minByOrNull { abs(it.first - timeMs) }
                    ?.takeIf { abs(it.first - timeMs) <= 500L && it.second.isNotBlank() && it.second != text }
                    ?.second
            } else {
                null
            }
            LyricLine(timeMs = timeMs, text = text, translation = matchedTrans)
        }
    }

    private fun parseTimedLines(lrc: String): List<Pair<Long, String>> {
        val out = mutableListOf<Pair<Long, String>>()
        for (rawLine in lrc.lineSequence()) {
            val line = rawLine.trim()
            if (line.isBlank()) continue
            val matches = LRC_TIME_REGEX.findAll(line).toList()
            if (matches.isEmpty()) continue
            var text = line.replace(LRC_TIME_REGEX, "").trim()
            if (BRACKET_META_REGEX.matches(text)) continue
            while (text.startsWith("[")) {
                val close = text.indexOf(']')
                if (close <= 0) break
                val inside = text.substring(1, close).lowercase()
                if (inside.startsWith("ti:") || inside.startsWith("ar:") || inside.startsWith("al:") ||
                    inside.startsWith("by:") || inside.startsWith("offset:")
                ) {
                    text = text.substring(close + 1).trim()
                } else {
                    break
                }
            }
            if (text.isBlank()) continue
            for (m in matches) {
                val min = m.groupValues[1].toLongOrNull() ?: continue
                val sec = m.groupValues[2].toLongOrNull() ?: continue
                val fracStr = m.groupValues[3]
                val ms = when (fracStr.length) {
                    0 -> 0L
                    1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                    else -> fracStr.take(3).toLongOrNull() ?: 0L
                }
                out.add((min * 60_000L + sec * 1_000L + ms) to text)
            }
        }
        return out.sortedBy { it.first }
    }

    // -------------------- Provider 1: NetEase Cloud Music --------------------

    private fun fetchNetease(title: String, artist: String, durationMs: Long): OnlineLyricResult? {
        val query = if (artist.isNotBlank() && artist != "未知歌手") "$title $artist" else title
        val searchUrl = "https://music.163.com/api/search/get?s=${encode(query)}&type=1&limit=10"
        val headers = mapOf(
            "User-Agent" to BROWSER_UA,
            "Referer" to "https://music.163.com/"
        )
        val searchBody = httpGet(searchUrl, headers) ?: return null
        val songs = JSONObject(searchBody).optJSONObject("result")?.optJSONArray("songs") ?: return null
        if (songs.length() == 0) return null

        val scored = mutableListOf<Pair<Int, JSONObject>>()
        for (i in 0 until songs.length()) {
            val song = songs.optJSONObject(i) ?: continue
            val candTitle = song.optString("name", "")
            val candArtists = extractNeteaseArtists(song)
            val candDur = song.optLong("duration", 0L)
            val score = scoreCandidate(title, artist, durationMs, candTitle, candArtists, candDur)
            if (score > 0) {
                scored.add(score to song)
            }
        }
        scored.sortByDescending { it.first }

        for ((_, song) in scored.take(2)) {
            val id = song.optLong("id", 0L)
            if (id <= 0L) continue
            val lyricUrl = "https://music.163.com/api/song/lyric?id=$id&lv=-1&tv=-1&rv=-1&kv=-1&yv=-1"
            val lyricBody = httpGet(lyricUrl, headers) ?: continue
            val json = JSONObject(lyricBody)
            val lrcText = json.optJSONObject("lrc")?.optString("lyric", "").orEmpty()
            val transText = json.optJSONObject("tlyric")?.optString("lyric", "").orEmpty()
            if (lrcText.isBlank()) continue
            val lines = parseLrcWithTranslation(lrcText, transText.takeIf { it.isNotBlank() })
            if (lines.isNotEmpty()) {
                return OnlineLyricResult(
                    source = "NetEase [在线]",
                    lines = lines,
                    matchedTitle = song.optString("name", title),
                    matchedArtist = extractNeteaseArtists(song)
                )
            }
        }
        return null
    }

    private fun extractNeteaseArtists(song: JSONObject): String {
        val arr = song.optJSONArray("artists") ?: return ""
        val names = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val n = arr.optJSONObject(i)?.optString("name", "").orEmpty()
            if (n.isNotBlank()) names.add(n)
        }
        return names.joinToString(" / ")
    }

    // -------------------- Provider 2: LRCLIB --------------------

    private fun fetchLrclib(title: String, artist: String, album: String, durationMs: Long): OnlineLyricResult? {
        val headers = mapOf("User-Agent" to "BandLyric/0.9.5 (Android)")
        // 1) Exact match endpoint
        val exactUrl = buildString {
            append("https://lrclib.net/api/get?track_name=").append(encode(title))
            if (artist.isNotBlank() && artist != "未知歌手") {
                append("&artist_name=").append(encode(artist))
            }
            if (album.isNotBlank()) {
                append("&album_name=").append(encode(album))
            }
            if (durationMs > 0L) {
                append("&duration=").append((durationMs / 1000.0).roundToLong())
            }
        }
        httpGet(exactUrl, headers)?.let { body ->
            val obj = JSONObject(body)
            val synced = obj.optString("syncedLyrics", "")
            if (synced.isNotBlank()) {
                val lines = parseLrcWithTranslation(synced)
                if (lines.isNotEmpty()) {
                    return OnlineLyricResult(
                        source = "LRCLIB [在线]",
                        lines = lines,
                        matchedTitle = obj.optString("trackName", title),
                        matchedArtist = obj.optString("artistName", artist)
                    )
                }
            }
        }

        // 2) Search fallback
        val searchUrl = buildString {
            append("https://lrclib.net/api/search?track_name=").append(encode(title))
            if (artist.isNotBlank() && artist != "未知歌手") {
                append("&artist_name=").append(encode(artist))
            }
        }
        val searchBody = httpGet(searchUrl, headers) ?: return null
        val arr = JSONArray(searchBody)
        val scored = mutableListOf<Pair<Int, JSONObject>>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            if (item.optString("syncedLyrics", "").isBlank()) continue
            val candTitle = item.optString("trackName", "")
            val candArtist = item.optString("artistName", "")
            val candDurMs = (item.optDouble("duration", 0.0) * 1000.0).roundToLong()
            val score = scoreCandidate(title, artist, durationMs, candTitle, candArtist, candDurMs)
            if (score > 0) {
                scored.add(score to item)
            }
        }
        scored.sortByDescending { it.first }
        val best = scored.firstOrNull()?.second ?: return null
        val lines = parseLrcWithTranslation(best.optString("syncedLyrics", ""))
        return if (lines.isNotEmpty()) {
            OnlineLyricResult(
                source = "LRCLIB [在线]",
                lines = lines,
                matchedTitle = best.optString("trackName", title),
                matchedArtist = best.optString("artistName", artist)
            )
        } else {
            null
        }
    }

    // -------------------- Provider 3: LrcApi --------------------

    private fun fetchLrcApi(title: String, artist: String): OnlineLyricResult? {
        val url = "https://api.lrc.cx/lyrics?title=${encode(title)}&artist=${encode(artist)}"
        val response = httpGet(url, mapOf("User-Agent" to BROWSER_UA)) ?: return null
        val trimmed = response.trim()
        if (trimmed.isEmpty() || trimmed.contains("Lyrics not found", ignoreCase = true)) {
            return null
        }
        if (trimmed.startsWith("{")) {
            val detail = try {
                JSONObject(trimmed).optString("detail", "")
            } catch (_: Throwable) {
                ""
            }
            if (detail.isNotBlank()) return null
        }
        val lines = parseLrcWithTranslation(trimmed)
        return if (lines.isNotEmpty()) {
            OnlineLyricResult(
                source = "LrcApi [在线]",
                lines = lines,
                matchedTitle = title,
                matchedArtist = artist
            )
        } else {
            null
        }
    }

    // -------------------- Matching & HTTP helpers --------------------

    private fun scoreCandidate(
        targetTitle: String,
        targetArtist: String,
        targetDurationMs: Long,
        candTitle: String,
        candArtist: String,
        candDurationMs: Long
    ): Int {
        val tNorm = normalize(targetTitle)
        val cNorm = normalize(candTitle)
        if (tNorm.isBlank() || cNorm.isBlank()) return 0

        var score = 0
        if (tNorm == cNorm) {
            score += 60
        } else if (cNorm.contains(tNorm) || tNorm.contains(cNorm)) {
            score += 35
        } else {
            val tBase = normalize(targetTitle.replace(PAREN_CLEAN_REGEX, ""))
            val cBase = normalize(candTitle.replace(PAREN_CLEAN_REGEX, ""))
            if (tBase.isNotBlank() && tBase == cBase) {
                score += 45
            } else {
                return 0
            }
        }

        val aNorm = normalize(targetArtist)
        val caNorm = normalize(candArtist)
        if (aNorm.isNotBlank() && targetArtist != "未知歌手" && caNorm.isNotBlank()) {
            if (caNorm == aNorm || caNorm.contains(aNorm) || aNorm.contains(caNorm)) {
                score += 30
            } else {
                score -= 10
            }
        }

        if (targetDurationMs > 0L && candDurationMs > 0L) {
            val diff = abs(targetDurationMs - candDurationMs)
            score += when {
                diff <= 2_500L -> 25
                diff <= 5_000L -> 15
                diff <= 10_000L -> 5
                diff > 30_000L -> -35
                else -> -10
            }
        }
        return score
    }

    private fun normalize(raw: String): String {
        return raw.lowercase().replace(NON_ALNUM_REGEX, "")
    }

    private fun buildCacheKey(title: String, artist: String, durationMs: Long, pref: Int): String {
        val durBucket = if (durationMs > 0L) durationMs / 5_000L else 0L
        return "${normalize(title)}|${normalize(artist)}|$durBucket|$pref"
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun httpGet(url: String, headers: Map<String, String>): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                for ((k, v) in headers) {
                    setRequestProperty(k, v)
                }
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                return null
            }
            BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8)).use { reader ->
                reader.readText()
            }
        } catch (t: Throwable) {
            Log.d(TAG, "HTTP GET failed for $url: ${t.message}")
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Throwable) {
            }
        }
    }

    private enum class Provider {
        NETEASE,
        LRCLIB,
        LRCAPI
    }
}
