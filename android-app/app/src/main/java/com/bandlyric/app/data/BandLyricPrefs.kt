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
        val savedAllowed = prefs.getStringSet(KEY_ALLOWED_PLAYERS, null)
        return BandLyricSettings(
            sendCover = prefs.getBoolean(KEY_SEND_COVER, true),
            usePngCover = prefs.getBoolean(KEY_USE_PNG_COVER, false),
            onlineLyricsEnabled = prefs.getBoolean(KEY_ONLINE_LYRICS, true),
            onlineLyricSourceIndex = rawSource.coerceIn(BandLyricSettings.VALID_LYRIC_SOURCE_RANGE),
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
