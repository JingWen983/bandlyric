package com.bandlyric.app.model

data class LyricLine(
    val timeMs: Long,
    val text: String,
    val translation: String? = null
)

data class LyricInfoPayload(
    val songId: String,
    val songName: String,
    val artist: String,
    val album: String?,
    val lines: List<LyricLine>
)

data class NowPlayingSnapshot(
    val songId: String,
    val title: String,
    val artist: String,
    val album: String,
    val playerName: String = "",
    val playerPackage: String = "",
    val durationMs: Long,
    val positionMs: Long,
    val isPlaying: Boolean,
    val isLiked: Boolean,
    val canLike: Boolean,
    val hasCover: Boolean,
    val coverSummary: String = "",
    val bgColor: String,
    val volumePct: Int,
    val lyricCount: Int,
    val lyricSource: String = "",
    val firstLyricPreview: String,
    val activeLyricLine: String = "",
    val isFetchingOnlineLyric: Boolean = false
)

data class WearStatus(
    val ready: Boolean,
    val state: String,
    val nodeId: String,
    val listenerState: String,
    val sentCount: Int,
    val okCount: Int,
    val rxCount: Int,
    val lastRx: String,
    val lastRxRaw: String,
    val lastError: String
)
