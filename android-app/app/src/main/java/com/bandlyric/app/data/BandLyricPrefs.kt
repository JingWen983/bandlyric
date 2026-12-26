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
    val useGlass: Boolean = true,
    val colorModeIndex: Int = COLOR_MODE_SYSTEM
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
    }
}

object BandLyricPrefs {
    private const val PREFS_NAME = "bandlyric_prefs"
    private const val KEY_SEND_COVER = "send_cover"
    private const val KEY_USE_PNG_COVER = "use_png_cover"
    private const val KEY_ONLINE_LYRICS = "online_lyrics_enabled"
    private const val KEY_ONLINE_LYRIC_SOURCE = "online_lyric_source_index"
    private const val KEY_USE_GLASS = "use_glass"
    private const val KEY_COLOR_MODE = "color_mode_index"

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
        return BandLyricSettings(
            sendCover = prefs.getBoolean(KEY_SEND_COVER, true),
            usePngCover = prefs.getBoolean(KEY_USE_PNG_COVER, false),
            onlineLyricsEnabled = prefs.getBoolean(KEY_ONLINE_LYRICS, true),
            onlineLyricSourceIndex = rawSource.coerceIn(BandLyricSettings.VALID_LYRIC_SOURCE_RANGE),
            useGlass = prefs.getBoolean(KEY_USE_GLASS, true),
            colorModeIndex = rawMode.coerceIn(BandLyricSettings.VALID_COLOR_MODE_RANGE)
        )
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

    private fun update(context: Context, block: (android.content.SharedPreferences) -> Unit) {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        block(prefs)
        val fresh = read(appCtx)
        stateFlow?.value = fresh
    }
}
