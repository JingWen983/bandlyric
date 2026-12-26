package com.bandlyric.app.lyric

import android.util.Base64
import android.util.Log
import com.bandlyric.app.data.BandLyricSettings
import com.bandlyric.app.model.LyricLine
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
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
 * Pure HttpURLConnection (zero extra dependencies), supports custom priority ordering across:
 *  - NetEase Cloud Music (with translation merging from tlyric)
 *  - QQ Music (with translation merging from trans)
 *  - Kugou Music (plain LRC download via fmt=lrc)
 *  - SodaMusic / 汽水音乐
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
    private val MS_LINE_REGEX = Regex("""^\[(\d+),\s*(\d+)](.*)$""")
    private val WORD_TAG_REGEX = Regex("""[<(]\d+,\s*\d+(?:,\s*\d+)?[>)]""")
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
        sourceOrder: List<String> = BandLyricSettings.DEFAULT_LYRIC_SOURCE_ORDER,
        disabledSources: Set<String> = emptySet(),
        bypassCache: Boolean = false
    ): OnlineLyricResult? {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        if (cleanTitle.isBlank() || cleanTitle == "等待播放" || cleanTitle == "未知歌曲") {
            return null
        }

        val activeOrder = BandLyricSettings.normalizeSourceOrder(sourceOrder)
            .filter { it !in disabledSources }
        if (activeOrder.isEmpty()) {
            return null
        }

        val orderKey = activeOrder.joinToString(",")
        val cacheKey = buildCacheKey(cleanTitle, cleanArtist, durationMs, orderKey)
        if (!bypassCache) {
            synchronized(cache) {
                cache[cacheKey]?.let { return it }
            }
        }

        for (sourceId in activeOrder) {
            val result = try {
                when (sourceId) {
                    BandLyricSettings.SRC_NETEASE -> fetchNetease(cleanTitle, cleanArtist, durationMs)
                    BandLyricSettings.SRC_QQ -> fetchQqMusic(cleanTitle, cleanArtist, durationMs)
                    BandLyricSettings.SRC_KUGOU -> fetchKugou(cleanTitle, cleanArtist, durationMs)
                    BandLyricSettings.SRC_SODA -> fetchSodaMusic(cleanTitle, cleanArtist, durationMs)
                    BandLyricSettings.SRC_LRCLIB -> fetchLrclib(cleanTitle, cleanArtist, album.trim(), durationMs)
                    BandLyricSettings.SRC_LRCAPI -> fetchLrcApi(cleanTitle, cleanArtist)
                    else -> null
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Provider $sourceId failed: ${t.message}")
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
            if (matches.isNotEmpty()) {
                var text = line.replace(LRC_TIME_REGEX, "").replace(WORD_TAG_REGEX, "").trim()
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
                continue
            }

            // Support millisecond [startMs,durMs] word-timed lines (e.g. SodaMusic / QRC-style plain)
            val msMatch = MS_LINE_REGEX.matchEntire(line)
            if (msMatch != null) {
                val startMs = msMatch.groupValues[1].toLongOrNull() ?: continue
                val cleanText = msMatch.groupValues[3].replace(WORD_TAG_REGEX, "").trim()
                if (cleanText.isNotBlank()) {
                    out.add(startMs to cleanText)
                }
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
            if (score > 0) scored.add(score to song)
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

    // -------------------- Provider 2: QQ Music --------------------

    private fun fetchQqMusic(title: String, artist: String, durationMs: Long): OnlineLyricResult? {
        val keyword = if (artist.isNotBlank() && artist != "未知歌手") "$title $artist" else title
        val payload = JSONObject()
            .put(
                "comm",
                JSONObject()
                    .put("ct", "24")
                    .put("cv", "0")
                    .put("tmeLoginType", "0")
                    .put("tmeLoginMethod", "0")
            )
            .put(
                "req_1",
                JSONObject()
                    .put("module", "music.search.SearchCgiService")
                    .put("method", "DoSearchForQQMusicDesktop")
                    .put(
                        "param",
                        JSONObject()
                            .put("query", keyword)
                            .put("page_num", 1)
                            .put("num_per_page", 15)
                            .put("search_type", 0)
                    )
            )
        val searchHeaders = mapOf(
            "User-Agent" to BROWSER_UA,
            "Referer" to "https://c.y.qq.com/"
        )
        val searchBody = httpPostJson(
            "https://u6.y.qq.com/cgi-bin/musicu.fcg",
            payload.toString(),
            searchHeaders
        ) ?: return null

        val songs = JSONObject(searchBody)
            .optJSONObject("req_1")
            ?.optJSONObject("data")
            ?.optJSONObject("body")
            ?.optJSONObject("song")
            ?.optJSONArray("list")
            ?: return null

        val scored = mutableListOf<Pair<Int, JSONObject>>()
        for (i in 0 until songs.length()) {
            val song = songs.optJSONObject(i) ?: continue
            val mid = song.optString("mid").ifBlank { song.optString("songmid") }
            if (mid.isBlank()) continue
            val candTitle = stripHighlight(song.optString("name").ifBlank { song.optString("songname") })
            val candArtists = extractQqArtists(song)
            val candDur = song.optLong("interval", 0L) * 1_000L
            val score = scoreCandidate(title, artist, durationMs, candTitle, candArtists, candDur)
            if (score > 0) scored.add(score to song)
        }
        scored.sortByDescending { it.first }

        val lyricHeaders = mapOf(
            "User-Agent" to BROWSER_UA,
            "Referer" to "https://y.qq.com/"
        )
        for ((_, song) in scored.take(2)) {
            val mid = song.optString("mid").ifBlank { song.optString("songmid") }
            if (mid.isBlank()) continue
            val lyricUrl = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg" +
                "?songmid=${encode(mid)}&format=json&nobase64=0&g_tk=5381&loginUin=0&hostUin=0" +
                "&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0"
            val lyricBody = httpGet(lyricUrl, lyricHeaders) ?: continue
            val json = JSONObject(lyricBody)
            val lrcText = decodeBase64Utf8(json.optString("lyric", ""))
            val transText = decodeBase64Utf8(json.optString("trans", ""))
            if (lrcText.isBlank()) continue
            val lines = parseLrcWithTranslation(lrcText, transText.takeIf { it.isNotBlank() })
            if (lines.isNotEmpty()) {
                return OnlineLyricResult(
                    source = "QQ 音乐 [在线]",
                    lines = lines,
                    matchedTitle = stripHighlight(song.optString("name", title)),
                    matchedArtist = extractQqArtists(song)
                )
            }
        }
        return null
    }

    private fun extractQqArtists(song: JSONObject): String {
        val singers = song.optJSONArray("singer")
        if (singers != null && singers.length() > 0) {
            val names = mutableListOf<String>()
            for (i in 0 until singers.length()) {
                val n = stripHighlight(singers.optJSONObject(i)?.optString("name", "").orEmpty())
                if (n.isNotBlank()) names.add(n)
            }
            if (names.isNotEmpty()) return names.joinToString(" / ")
        }
        return stripHighlight(song.optString("singername", ""))
    }

    private fun stripHighlight(raw: String): String {
        return raw.replace("<em>", "").replace("</em>", "").trim()
    }

    // -------------------- Provider 3: Kugou Music --------------------

    private fun fetchKugou(title: String, artist: String, durationMs: Long): OnlineLyricResult? {
        val keyword = if (artist.isNotBlank() && artist != "未知歌手") "$title $artist" else title
        val searchUrl = "https://mobilecdn.kugou.com/api/v3/search/song?format=json&keyword=${encode(keyword)}&page=1&pagesize=15&showtype=1"
        val headers = mapOf("User-Agent" to BROWSER_UA)
        val searchBody = httpGet(searchUrl, headers) ?: return null
        val infoArr = JSONObject(searchBody).optJSONObject("data")?.optJSONArray("info") ?: return null
        if (infoArr.length() == 0) return null

        val scored = mutableListOf<Pair<Int, JSONObject>>()
        for (i in 0 until infoArr.length()) {
            val song = infoArr.optJSONObject(i) ?: continue
            val hash = song.optString("hash", "")
            if (hash.isBlank()) continue
            val candTitle = song.optString("songname", "")
            val candArtist = song.optString("singername", "")
            val candDur = song.optLong("duration", 0L) * 1_000L
            val score = scoreCandidate(title, artist, durationMs, candTitle, candArtist, candDur)
            if (score > 0) scored.add(score to song)
        }
        scored.sortByDescending { it.first }

        for ((_, song) in scored.take(2)) {
            val hash = song.optString("hash", "")
            val candDur = song.optLong("duration", 0L) * 1_000L
            val searchLrcUrl = "https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&keyword=&duration=&hash=${encode(hash)}"
            val lrcListBody = httpGet(searchLrcUrl, headers) ?: continue
            val candidates = JSONObject(lrcListBody).optJSONArray("candidates") ?: continue
            if (candidates.length() == 0) continue

            val ranked = mutableListOf<JSONObject>()
            for (j in 0 until candidates.length()) {
                candidates.optJSONObject(j)?.let { ranked.add(it) }
            }
            ranked.sortWith(
                compareByDescending<JSONObject> { it.optInt("score", 0) }
                    .thenBy {
                        val d = it.optLong("duration", 0L)
                        if (candDur > 0L && d > 0L) abs(candDur - d) else Long.MAX_VALUE / 2
                    }
            )

            for (cand in ranked.take(2)) {
                val id = cand.optString("id", "")
                val accessKey = cand.optString("accesskey", "")
                if (id.isBlank() || accessKey.isBlank()) continue
                val dlUrl = "https://lyrics.kugou.com/download?ver=1&client=pc&id=${encode(id)}&accesskey=${encode(accessKey)}&fmt=lrc&charset=utf8"
                val dlBody = httpGet(dlUrl, headers) ?: continue
                val encoded = JSONObject(dlBody).optString("content", "")
                val lrcText = decodeBase64Utf8(encoded)
                if (lrcText.isBlank()) continue
                val lines = parseLrcWithTranslation(lrcText)
                if (lines.isNotEmpty()) {
                    return OnlineLyricResult(
                        source = "酷狗 [在线]",
                        lines = lines,
                        matchedTitle = song.optString("songname", title),
                        matchedArtist = song.optString("singername", artist)
                    )
                }
            }
        }
        return null
    }

    // -------------------- Provider 4: SodaMusic (汽水音乐) --------------------

    private fun fetchSodaMusic(title: String, artist: String, durationMs: Long): OnlineLyricResult? {
        val keyword = if (artist.isNotBlank() && artist != "未知歌手") "$title $artist" else title
        val searchUrl = "https://api.qishui.com/luna/pc/search/track?aid=386088&app_name=&region=&geo_region=" +
            "&os_region=&sim_region=&device_id=&cdid=&iid=&version_name=&version_code=&channel=&build_mode=" +
            "&network_carrier=&ac=&tz_name=&resolution=&device_platform=&device_type=&os_version=&fp=" +
            "&q=${encode(keyword)}&cursor=&search_id=&search_method=input&debug_params=&from_search_id=&search_scene="
        val pcHeaders = mapOf(
            "User-Agent" to "LunaPC/2.6.5(197449790)",
            "Referer" to "https://api.qishui.com/"
        )
        val searchBody = httpGet(searchUrl, pcHeaders) ?: return null
        val groups = JSONObject(searchBody).optJSONArray("result_groups") ?: return null

        val scored = mutableListOf<Pair<Int, JSONObject>>()
        for (g in 0 until groups.length()) {
            val dataArr = groups.optJSONObject(g)?.optJSONArray("data") ?: continue
            for (i in 0 until dataArr.length()) {
                val item = dataArr.optJSONObject(i) ?: continue
                if (item.optJSONObject("meta")?.optString("item_type") != "track") continue
                val track = item.optJSONObject("entity")?.optJSONObject("track") ?: continue
                val id = track.optString("id", "")
                if (id.isBlank()) continue
                val candTitle = track.optString("name", "")
                val candArtists = extractSodaArtists(track)
                val candDur = track.optLong("duration_ms", 0L)
                    .takeIf { it > 0L }
                    ?: (track.optLong("duration", 0L) * 1_000L)
                val score = scoreCandidate(title, artist, durationMs, candTitle, candArtists, candDur)
                if (score > 0) scored.add(score to track)
            }
        }
        scored.sortByDescending { it.first }

        val webHeaders = mapOf(
            "User-Agent" to BROWSER_UA,
            "Accept" to "application/json",
            "Referer" to "https://api.qishui.com/"
        )
        for ((_, track) in scored.take(2)) {
            val id = track.optString("id", "")
            if (id.isBlank()) continue
            val detailUrl = "https://beta-luna.douyin.com/luna/h5/seo_track?track_id=${encode(id)}&device_platform=web"
            val detailBody = httpGet(detailUrl, webHeaders) ?: continue
            val json = JSONObject(detailBody)
            val seoTrack = json.optJSONObject("seo_track")
            val detailTrack = json.optJSONObject("track") ?: seoTrack?.optJSONObject("track")
            if ((detailTrack?.optInt("vocal", 0) ?: track.optInt("vocal", 0)) == 2) continue
            val lyricObj = json.optJSONObject("lyric")
                ?: json.optJSONObject("track_player")?.optJSONObject("lyric")
                ?: seoTrack?.optJSONObject("track_player")?.optJSONObject("lyric")
            val content = lyricObj?.optString("content", "").orEmpty()
            if (content.isBlank()) continue
            val lines = parseLrcWithTranslation(content)
            if (lines.isNotEmpty()) {
                return OnlineLyricResult(
                    source = "汽水 [在线]",
                    lines = lines,
                    matchedTitle = track.optString("name", title),
                    matchedArtist = extractSodaArtists(track)
                )
            }
        }
        return null
    }

    private fun extractSodaArtists(track: JSONObject): String {
        val arr = track.optJSONArray("artists") ?: return ""
        val names = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val n = arr.optJSONObject(i)?.optString("name", "").orEmpty()
            if (n.isNotBlank()) names.add(n)
        }
        return names.joinToString(" / ")
    }

    // -------------------- Provider 5: LRCLIB --------------------

    private fun fetchLrclib(title: String, artist: String, album: String, durationMs: Long): OnlineLyricResult? {
        val headers = mapOf("User-Agent" to "BandLyric/1.2.0 (Android)")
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
            if (score > 0) scored.add(score to item)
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

    // -------------------- Provider 6: LrcApi --------------------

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

    private fun buildCacheKey(title: String, artist: String, durationMs: Long, orderKey: String): String {
        val durBucket = if (durationMs > 0L) durationMs / 5_000L else 0L
        return "${normalize(title)}|${normalize(artist)}|$durBucket|$orderKey"
    }

    private fun decodeBase64Utf8(encoded: String): String {
        if (encoded.isBlank()) return ""
        return try {
            val bytes = Base64.decode(encoded, Base64.DEFAULT)
            String(bytes, StandardCharsets.UTF_8)
        } catch (_: Throwable) {
            ""
        }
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
            if (conn.responseCode !in 200..299) return null
            BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8)).use { it.readText() }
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

    private fun httpPostJson(url: String, body: String, headers: Map<String, String>): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                for ((k, v) in headers) {
                    setRequestProperty(k, v)
                }
            }
            OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { writer ->
                writer.write(body)
                writer.flush()
            }
            if (conn.responseCode !in 200..299) return null
            BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8)).use { it.readText() }
        } catch (t: Throwable) {
            Log.d(TAG, "HTTP POST failed for $url: ${t.message}")
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Throwable) {
            }
        }
    }
}
