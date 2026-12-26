package com.bandlyric.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single canonical preference contract shared between the Miuix UI and [MediaMonitorService].
 */
data class BandLyricSettings(
    val sendCover: Boolean = true,
    val usePngCover: Boolean = false,
    val onlineLyricsEnabled: Boolean = true,
    val onlineLyricSourceIndex: Int = LYRIC_SOURCE_AUTO,
    val onlineLyricSourceOrder: List<String> = DEFAULT_LYRIC_SOURCE_ORDER,
    val disabledLyricSources: Set<String> = emptySet(),
    val listenAllPlayers: Boolean = true,
    val allowedPlayerPackages: Set<String> = DEFAULT_PLAYER_PACKAGES,
    val useGlass: Boolean = true,
    val colorModeIndex: Int = COLOR_MODE_SYSTEM,
    val onboardingCompleted: Boolean = false
) {
    companion object {
        const val COLOR_MODE_SYSTEM = 0
        const val COLOR_MODE_LIGHT = 1
        const val COLOR_MODE_DARK = 2
        const val COLOR_MODE_MONET_SYSTEM = 3
        val VALID_COLOR_MODE_RANGE = COLOR_MODE_SYSTEM..COLOR_MODE_MONET_SYSTEM

        const val LYRIC_SOURCE_AUTO = 0
        const val LYRIC_SOURCE_NETEASE = 1
        const val LYRIC_SOURCE_LRCLIB = 2
        const val LYRIC_SOURCE_LRCAPI = 3
        val VALID_LYRIC_SOURCE_RANGE = LYRIC_SOURCE_AUTO..LYRIC_SOURCE_LRCAPI

        const val SRC_NETEASE = "netease"
        const val SRC_QQ = "qq"
        const val SRC_KUGOU = "kugou"
        const val SRC_SODA = "soda"
        const val SRC_LRCLIB = "lrclib"
        const val SRC_LRCAPI = "lrcapi"

        val DEFAULT_LYRIC_SOURCE_ORDER: List<String> = listOf(
            SRC_NETEASE,
            SRC_QQ,
            SRC_KUGOU,
            SRC_SODA,
            SRC_LRCLIB,
            SRC_LRCAPI,
        )

        val LYRIC_SOURCE_LABELS: Map<String, String> = mapOf(
            SRC_NETEASE to "网易云音乐",
            SRC_QQ to "QQ 音乐",
            SRC_KUGOU to "酷狗音乐",
            SRC_SODA to "汽水音乐",
            SRC_LRCLIB to "LRCLIB",
            SRC_LRCAPI to "LrcApi",
        )

        val LYRIC_SOURCE_SHORT_LABELS: Map<String, String> = mapOf(
            SRC_NETEASE to "网易云",
            SRC_QQ to "QQ",
            SRC_KUGOU to "酷狗",
            SRC_SODA to "汽水",
            SRC_LRCLIB to "LRCLIB",
            SRC_LRCAPI to "LrcApi",
        )

        val LYRIC_SOURCE_DESCS: Map<String, String> = mapOf(
            SRC_NETEASE to "中文与日韩曲库全，支持翻译合并",
            SRC_QQ to "国内曲库丰富，支持翻译合并",
            SRC_KUGOU to "经典老歌与热歌覆盖广",
            SRC_SODA to "流行新歌与热歌更新快",
            SRC_LRCLIB to "开源国际歌词库，欧美/独立曲目强",
            SRC_LRCAPI to "轻量聚合备用源",
        )

        fun normalizeSourceOrder(raw: List<String>): List<String> {
            val valid = DEFAULT_LYRIC_SOURCE_ORDER.toSet()
            val out = ArrayList<String>(DEFAULT_LYRIC_SOURCE_ORDER.size)
            for (id in raw) {
                if (id in valid && id !in out) out.add(id)
            }
            for (id in DEFAULT_LYRIC_SOURCE_ORDER) {
                if (id !in out) out.add(id)
            }
            return out
        }

        val KNOWN_PLAYERS: List<Pair<String, String>> = listOf(
            "com.netease.cloudmusic" to "网易云音乐",
            "com.tencent.qqmusic" to "QQ 音乐",
            "com.kugou.android" to "酷狗音乐",
            "cn.kuwo.player" to "酷我音乐",
            "com.luna.music" to "汽水音乐",
            "com.apple.android.music" to "Apple Music",
            "com.spotify.music" to "Spotify",
            "com.salt.music" to "椒盐音乐",
        )

        val DEFAULT_PLAYER_PACKAGES: Set<String> = KNOWN_PLAYERS.map { it.first }.toSet()
    }
}

object BandLyricPrefs {
    private const val PREFS_NAME = "bandlyric_prefs"
    private const val KEY_SEND_COVER = "send_cover"
    private const val KEY_USE_PNG_COVER = "use_png_cover"
    private const val KEY_ONLINE_LYRICS = "online_lyrics_enabled"
    private const val KEY_ONLINE_LYRIC_SOURCE = "online_lyric_source_index"
    private const val KEY_ONLINE_LYRIC_SOURCE_ORDER = "online_lyric_source_order"
    private const val KEY_DISABLED_LYRIC_SOURCES = "disabled_lyric_sources"
    private const val KEY_LISTEN_ALL_PLAYERS = "listen_all_players"
    private const val KEY_ALLOWED_PLAYERS = "allowed_player_packages"
    private const val KEY_USE_GLASS = "use_glass"
    private const val KEY_COLOR_MODE = "color_mode_index"
    private const val KEY_ONBOARDING_COMPLETED = "onboarding_completed"

    @Volatile
    private var stateFlow: MutableStateFlow<BandLyricSettings>? = null

    fun observe(context: Context): StateFlow<BandLyricSettings> {
        val existing = stateFlow
        if (existing != null) return existing.asStateFlow()
        return synchronized(this) {
            stateFlow ?: MutableStateFlow(read(context.applicationContext)).also {
                stateFlow = it
            }
        }.asStateFlow()
    }

    fun read(context: Context): BandLyricSettings {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rawMode = prefs.getInt(KEY_COLOR_MODE, BandLyricSettings.COLOR_MODE_SYSTEM)
        val rawSource = prefs.getInt(KEY_ONLINE_LYRIC_SOURCE, BandLyricSettings.LYRIC_SOURCE_AUTO)
        val safeSource = rawSource.coerceIn(BandLyricSettings.VALID_LYRIC_SOURCE_RANGE)
        val rawOrderStr = prefs.getString(KEY_ONLINE_LYRIC_SOURCE_ORDER, null)
        val sourceOrder = if (!rawOrderStr.isNullOrBlank()) {
            BandLyricSettings.normalizeSourceOrder(rawOrderStr.split(',').map { it.trim() })
        } else {
            // Migrate legacy single preferred source index into the new order list
            when (safeSource) {
                BandLyricSettings.LYRIC_SOURCE_LRCLIB ->
                    BandLyricSettings.normalizeSourceOrder(listOf(BandLyricSettings.SRC_LRCLIB))
                BandLyricSettings.LYRIC_SOURCE_LRCAPI ->
                    BandLyricSettings.normalizeSourceOrder(listOf(BandLyricSettings.SRC_LRCAPI))
                else -> BandLyricSettings.DEFAULT_LYRIC_SOURCE_ORDER
            }
        }
        val disabledSources = prefs.getStringSet(KEY_DISABLED_LYRIC_SOURCES, null)
            ?.filter { it in BandLyricSettings.DEFAULT_LYRIC_SOURCE_ORDER }
            ?.toSet()
            ?: emptySet()
        val savedAllowed = prefs.getStringSet(KEY_ALLOWED_PLAYERS, null)
        return BandLyricSettings(
            sendCover = prefs.getBoolean(KEY_SEND_COVER, true),
            usePngCover = prefs.getBoolean(KEY_USE_PNG_COVER, false),
            onlineLyricsEnabled = prefs.getBoolean(KEY_ONLINE_LYRICS, true),
            onlineLyricSourceIndex = safeSource,
            onlineLyricSourceOrder = sourceOrder,
            disabledLyricSources = disabledSources,
            listenAllPlayers = prefs.getBoolean(KEY_LISTEN_ALL_PLAYERS, true),
            allowedPlayerPackages = savedAllowed?.toSet() ?: BandLyricSettings.DEFAULT_PLAYER_PACKAGES,
            useGlass = prefs.getBoolean(KEY_USE_GLASS, true),
            colorModeIndex = rawMode.coerceIn(BandLyricSettings.VALID_COLOR_MODE_RANGE),
            onboardingCompleted = prefs.getBoolean(KEY_ONBOARDING_COMPLETED, false)
        )
    }

    fun setListenAllPlayers(context: Context, enabled: Boolean) {
        update(context) { prefs ->
            prefs.edit().putBoolean(KEY_LISTEN_ALL_PLAYERS, enabled).apply()
        }
    }

    fun setAllowedPlayerPackages(context: Context, packages: Set<String>) {
        update(context) { prefs ->
            prefs.edit().putStringSet(KEY_ALLOWED_PLAYERS, packages.toSet()).apply()
        }
    }

    fun setSendCover(context: Context, enabled: Boolean) {
        update(context) { prefs ->
            prefs.edit().putBoolean(KEY_SEND_COVER, enabled).apply()
        }
    }

    fun setUsePngCover(context: Context, enabled: Boolean) {
        update(context) { prefs ->
            prefs.edit().putBoolean(KEY_USE_PNG_COVER, enabled).apply()
        }
    }

    fun setOnlineLyricsEnabled(context: Context, enabled: Boolean) {
        update(context) { prefs ->
            prefs.edit().putBoolean(KEY_ONLINE_LYRICS, enabled).apply()
        }
    }

    fun setOnlineLyricSourceIndex(context: Context, index: Int) {
        val safe = index.coerceIn(BandLyricSettings.VALID_LYRIC_SOURCE_RANGE)
        update(context) { prefs ->
            prefs.edit().putInt(KEY_ONLINE_LYRIC_SOURCE, safe).apply()
        }
    }

    fun setOnlineLyricSourceOrder(context: Context, order: List<String>) {
        val normalized = BandLyricSettings.normalizeSourceOrder(order)
        update(context) { prefs ->
            prefs.edit().putString(KEY_ONLINE_LYRIC_SOURCE_ORDER, normalized.joinToString(",")).apply()
        }
    }

    fun setDisabledLyricSources(context: Context, disabled: Set<String>) {
        val filtered = disabled.filter { it in BandLyricSettings.DEFAULT_LYRIC_SOURCE_ORDER }.toSet()
        update(context) { prefs ->
            prefs.edit().putStringSet(KEY_DISABLED_LYRIC_SOURCES, filtered).apply()
        }
    }

    fun setUseGlass(context: Context, enabled: Boolean) {
        update(context) { prefs ->
            prefs.edit().putBoolean(KEY_USE_GLASS, enabled).apply()
        }
    }

    fun setColorModeIndex(context: Context, index: Int) {
        val safe = index.coerceIn(BandLyricSettings.VALID_COLOR_MODE_RANGE)
        update(context) { prefs ->
            prefs.edit().putInt(KEY_COLOR_MODE, safe).apply()
        }
    }

    fun setOnboardingCompleted(context: Context, completed: Boolean) {
        update(context) { prefs ->
            prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETED, completed).apply()
        }
    }

    private fun update(context: Context, block: (android.content.SharedPreferences) -> Unit) {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        block(prefs)
        val fresh = read(appCtx)
        stateFlow?.value = fresh
    }
}
