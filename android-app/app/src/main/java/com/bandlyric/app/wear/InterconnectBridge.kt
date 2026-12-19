package com.bandlyric.app.wear

import android.util.Log
import com.bandlyric.app.model.LyricLine
import com.bandlyric.app.model.NowPlayingSnapshot
import org.json.JSONArray
import org.json.JSONObject

/**
 * Abstraction layer for Xiaomi Wear Interconnect SDK.
 *
 * Replace [LoggingInterconnectBridge] with a real Xiaomi Wear / Mi Fitness
 * Interconnect client once you add the SDK AAR/dependency and matching
 * app signature registered in Xiaomi Developer Platform.
 */
interface InterconnectBridge {
    fun sendRawJson(json: String)
    fun setCommandListener(listener: (action: String, songId: String) -> Unit)
}

class LoggingInterconnectBridge : InterconnectBridge {
    private var commandListener: ((String, String) -> Unit)? = null

    override fun sendRawJson(json: String) {
        Log.d(TAG, "TX (${json.length} chars): ${json.take(240)}")
    }

    override fun setCommandListener(listener: (action: String, songId: String) -> Unit) {
        commandListener = listener
    }

    companion object {
        private const val TAG = "BandLyricWear"
    }
}

object ProtocolEncoder {

    fun songMeta(snapshot: NowPlayingSnapshot): String {
        val data = JSONObject().apply {
            put("songId", snapshot.songId)
            put("title", snapshot.title)
            put("artist", snapshot.artist)
            put("album", snapshot.album)
            put("durationMs", snapshot.durationMs)
            put("isPlaying", snapshot.isPlaying)
            put("positionMs", snapshot.positionMs)
            put("isLiked", snapshot.isLiked)
            put("canLike", snapshot.canLike)
            put("hasCover", snapshot.hasCover)
        }
        return wrap("song_meta", data)
    }

    fun coverChunk(songId: String, index: Int, total: Int, chunk: String): String {
        val data = JSONObject().apply {
            put("songId", songId)
            put("mime", "image/jpeg")
            put("index", index)
            put("total", total)
            put("chunk", chunk)
        }
        return wrap("cover_data", data)
    }

    fun lyricData(songId: String, lines: List<LyricLine>): String {
        val arr = JSONArray()
        for (line in lines) {
            arr.put(JSONObject().apply {
                put("t", line.timeMs)
                put("text", line.text)
                if (!line.translation.isNullOrBlank()) {
                    put("tr", line.translation)
                }
            })
        }
        val data = JSONObject().apply {
            put("songId", songId)
            put("lines", arr)
        }
        return wrap("lyric_data", data)
    }

    fun playbackState(snapshot: NowPlayingSnapshot): String {
        val data = JSONObject().apply {
            put("songId", snapshot.songId)
            put("isPlaying", snapshot.isPlaying)
            put("positionMs", snapshot.positionMs)
            put("durationMs", snapshot.durationMs)
            put("isLiked", snapshot.isLiked)
            put("canLike", snapshot.canLike)
        }
        return wrap("playback_state", data)
    }

    fun likeResult(songId: String, ok: Boolean, isLiked: Boolean, message: String): String {
        val data = JSONObject().apply {
            put("songId", songId)
            put("ok", ok)
            put("isLiked", isLiked)
            put("message", message)
        }
        return wrap("like_result", data)
    }

    private fun wrap(type: String, data: JSONObject): String {
        return JSONObject().apply {
            put("type", type)
            put("ts", System.currentTimeMillis())
            put("data", data)
        }.toString()
    }
}
