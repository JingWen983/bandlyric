package com.bandlyric.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.Rating
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationCompat
import com.bandlyric.app.MainActivity
import com.bandlyric.app.R
import com.bandlyric.app.data.BandLyricPrefs
import com.bandlyric.app.lyric.LyricInfoParser
import com.bandlyric.app.lyric.OnlineLyricFetcher
import com.bandlyric.app.media.CoverCompressor
import com.bandlyric.app.model.LyricInfoPayload
import com.bandlyric.app.model.LyricLine
import com.bandlyric.app.model.NowPlayingSnapshot
import com.bandlyric.app.model.WearStatus
import com.bandlyric.app.wear.InterconnectBridge
import com.bandlyric.app.wear.ProtocolEncoder
import com.bandlyric.app.wear.XiaomiInterconnectBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class MediaMonitorService : NotificationListenerService() {

    private val handler = Handler(Looper.getMainLooper())
    private val wearBridge: InterconnectBridge = XiaomiInterconnectBridge()
    private val lyricExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "BandLyric-OnlineLyric").apply { isDaemon = true }
    }
    private val onlineFetchSeq = AtomicInteger(0)

    private var sessionManager: MediaSessionManager? = null
    private var sessionObserverRegistered: Boolean = false
    private var activeController: MediaController? = null
    private var lastSyncedSongId: String? = null
    private var lastSyncedCoverHash: Int = 0
    private var lastSyncedCoverSongId: String? = null
    private var lastSyncedCoverUsePng: Boolean = false
    private var lastCoverSummary: String = "无"
    private var lastSentLyricKey: String? = null
    private var lastFullSyncElapsedMs: Long = 0L
    private var lastSnapshot: NowPlayingSnapshot? = null
    private var currentLyricLines: List<LyricLine> = emptyList()
    private var activeOnlineSongId: String? = null
    private var activeOnlineSource: String = ""
    private var activeOnlineLines: List<LyricLine> = emptyList()
    private var forceOnlineOverrideSongId: String? = null
    private var fetchingOnlineSongId: String? = null

    private var foregroundStarted: Boolean = false
    private var lastNotificationKey: String = ""
    private var lastWearReconnectElapsedMs: Long = 0L

    private val pendingMetadataSync = Runnable {
        syncAll(forceFull = false)
    }

    private val sessionsChangedListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            pickController(controllers)
        }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            // Coalesce players' rapid multi-step metadata updates (title -> lyric -> cover)
            handler.removeCallbacks(pendingMetadataSync)
            handler.postDelayed(pendingMetadataSync, METADATA_DEBOUNCE_MS)
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            // Re-check whether another player just started playing when this one pauses
            val cur = activeController
            if (cur != null && !isPlaying(state)) {
                reselectActiveSession()
            }
            syncPlaybackStateOnly()
        }

        override fun onSessionDestroyed() {
            detachController()
            reselectActiveSession()
            if (activeController == null) {
                resetToIdle()
            }
        }
    }

    private val periodicCalibration = object : Runnable {
        override fun run() {
            val ctrl = activeController
            if (!wearBridge.currentStatus().ready) {
                val now = SystemClock.elapsedRealtime()
                if (now - lastWearReconnectElapsedMs >= WEAR_RECONNECT_INTERVAL_MS) {
                    lastWearReconnectElapsedMs = now
                    wearBridge.connect(launchApp = false)
                }
            }
            if (ctrl != null && isPlaying(ctrl.playbackState)) {
                syncPlaybackStateOnly()
            }
            handler.postDelayed(this, CALIBRATION_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        _serviceAlive.value = true
        wearBridge.setCommandListener { action, data ->
            handler.post { handleRemoteCommand(action, data) }
        }
        wearBridge.setStatusListener { status ->
            _wearStatus.value = status
            if (foregroundStarted) {
                updateForegroundNotification()
            }
        }
        wearBridge.init(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForegroundService()
        return START_STICKY
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        Log.i(TAG, "NotificationListener connected")
        _listenerBound.value = true
        ensureForegroundService()
        ensureSessionObserver(refreshSessions = true)
        handler.removeCallbacks(periodicCalibration)
        handler.post(periodicCalibration)
        wearBridge.connect(launchApp = false)
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        Log.w(TAG, "NotificationListener disconnected")
        _listenerBound.value = false
        handler.removeCallbacks(periodicCalibration)
        handler.removeCallbacks(pendingMetadataSync)
        removeSessionObserverQuietly()
        detachController()
        stopForegroundQuietly()
    }

    override fun onDestroy() {
        handler.removeCallbacks(periodicCalibration)
        handler.removeCallbacks(pendingMetadataSync)
        removeSessionObserverQuietly()
        detachController()
        stopForegroundQuietly()
        wearBridge.release()
        try {
            lyricExecutor.shutdownNow()
        } catch (_: Throwable) {
        }
        if (instance === this) {
            instance = null
            _serviceAlive.value = false
            _listenerBound.value = false
        }
        super.onDestroy()
    }

    private fun ensureSessionObserver(refreshSessions: Boolean = true) {
        val sm = sessionManager
            ?: (getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager)?.also {
                sessionManager = it
            }
            ?: return
        val component = ComponentName(this, MediaMonitorService::class.java)
        if (!sessionObserverRegistered) {
            try {
                sm.addOnActiveSessionsChangedListener(sessionsChangedListener, component)
                sessionObserverRegistered = true
            } catch (e: SecurityException) {
                Log.e(TAG, "Missing notification listener permission", e)
                return
            } catch (t: Throwable) {
                Log.w(TAG, "addOnActiveSessionsChangedListener failed", t)
            }
        }
        if (refreshSessions) {
            try {
                pickController(sm.getActiveSessions(component))
            } catch (e: SecurityException) {
                Log.e(TAG, "getActiveSessions denied", e)
            } catch (t: Throwable) {
                Log.w(TAG, "getActiveSessions failed", t)
            }
        }
    }

    private fun removeSessionObserverQuietly() {
        if (!sessionObserverRegistered && sessionManager == null) return
        try {
            sessionManager?.removeOnActiveSessionsChangedListener(sessionsChangedListener)
        } catch (_: Throwable) {
        } finally {
            sessionObserverRegistered = false
        }
    }

    fun hasActiveController(): Boolean = activeController != null

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(FGS_CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            FGS_CHANNEL_ID,
            getString(R.string.fgs_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.fgs_channel_desc)
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildForegroundNotification(title: String, text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val contentIntent = PendingIntent.getActivity(this, 0, openIntent, piFlags)
        return NotificationCompat.Builder(this, FGS_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun ensureForegroundService() {
        try {
            ensureNotificationChannel()
            val (title, text) = currentNotificationContent()
            val notif = buildForegroundNotification(title, text)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    FGS_NOTIFICATION_ID,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                )
            } else {
                startForeground(FGS_NOTIFICATION_ID, notif)
            }
            foregroundStarted = true
            lastNotificationKey = "$title|$text"
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to enter foreground service mode", t)
        }
    }

    private fun updateForegroundNotification() {
        if (!foregroundStarted) return
        try {
            val (title, text) = currentNotificationContent()
            val key = "$title|$text"
            if (key == lastNotificationKey) return
            lastNotificationKey = key
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.notify(FGS_NOTIFICATION_ID, buildForegroundNotification(title, text))
        } catch (_: Throwable) {
        }
    }

    private fun stopForegroundQuietly() {
        if (!foregroundStarted) return
        foregroundStarted = false
        lastNotificationKey = ""
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Throwable) {
        }
    }

    private fun currentNotificationContent(): Pair<String, String> {
        val snap = lastSnapshot
        val wearText = if (_wearStatus.value.ready) "已连接手环" else "等待手环连接"
        return if (snap != null && snap.songId.isNotBlank()) {
            val stateLabel = if (snap.isPlaying) "播放中" else "已暂停"
            snap.title to "${snap.artist} · $stateLabel · $wearText"
        } else {
            getString(R.string.fgs_title_idle) to "等待音乐播放 · $wearText"
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        val ctrl = activeController
        if (ctrl != null && pkg == ctrl.packageName) {
            val meta = ctrl.metadata
            if (isSendCoverEnabled() && lastSyncedCoverHash == 0 && meta != null) {
                val bmp = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                    ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART)
                if (bmp != null) {
                    handler.removeCallbacks(pendingMetadataSync)
                    handler.postDelayed(pendingMetadataSync, METADATA_DEBOUNCE_MS)
                    return
                }
            }
            syncPlaybackStateOnly()
        }
    }

    fun getLatestSnapshot(): NowPlayingSnapshot? = lastSnapshot

    fun getWearStatus(): WearStatus = wearBridge.currentStatus()

    fun connectBand(launchApp: Boolean) {
        wearBridge.init(applicationContext)
        wearBridge.connect(launchApp = launchApp)
    }

    fun isSendCoverEnabled(): Boolean = BandLyricPrefs.read(this).sendCover

    fun setSendCoverEnabled(enabled: Boolean) {
        BandLyricPrefs.setSendCover(this, enabled)
    }

    fun isUsePngCover(): Boolean = BandLyricPrefs.read(this).usePngCover

    fun setUsePngCover(enabled: Boolean) {
        BandLyricPrefs.setUsePngCover(this, enabled)
    }

    fun resendCurrentSong() {
        handler.removeCallbacks(pendingMetadataSync)
        wearBridge.clearPendingQueue()
        lastSentLyricKey = null
        lastSyncedCoverHash = 0
        lastSyncedCoverSongId = null
        syncAll(forceFull = true)
    }

    fun rematchOnlineLyrics(onDone: (source: String?, lineCount: Int) -> Unit) {
        val snap = lastSnapshot
        if (snap == null || snap.songId.isBlank()) {
            onDone(null, 0)
            return
        }
        fetchOnlineLyricsAsync(
            songId = snap.songId,
            title = snap.title,
            artist = snap.artist,
            album = snap.album,
            durationMs = snap.durationMs,
            bypassCache = true,
            forceOverride = true,
            onDone = onDone
        )
    }

    fun handleRemoteCommand(action: String, data: JSONObject = JSONObject()) {
        val ctrl = activeController
        when (action) {
            "request_sync" -> {
                val fromWatch = data.optBoolean("_fromWatch", false)
                val currentSongId = lastSnapshot?.songId.orEmpty()
                if (currentSongId.isNotBlank() && wearBridge.isSendingCoverFor(currentSongId)) {
                    Log.i(TAG, "Keeping active cover transfer for $currentSongId on request_sync")
                    return
                }
                val now = SystemClock.elapsedRealtime()
                if (!fromWatch && now - lastFullSyncElapsedMs < 1_500L) return
                lastFullSyncElapsedMs = now
                if (activeController == null && _listenerBound.value) {
                    reselectActiveSession()
                }
                resendCurrentSong()
            }
            "play_pause" -> {
                if (ctrl == null) return
                if (isPlaying(ctrl.playbackState)) {
                    ctrl.transportControls.pause()
                } else {
                    ctrl.transportControls.play()
                }
                handler.postDelayed({ syncPlaybackStateOnly() }, 400L)
            }
            "prev" -> ctrl?.transportControls?.skipToPrevious()
            "next" -> ctrl?.transportControls?.skipToNext()
            "toggle_like" -> toggleLike()
            "seek_rel" -> {
                if (ctrl == null) return
                val deltaMs = data.optLong("deltaMs", 0L)
                if (deltaMs == 0L) return
                val durationMs = ctrl.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L)
                    ?: (lastSnapshot?.durationMs ?: 0L)
                val currentPos = estimatePositionMs(ctrl.playbackState, durationMs)
                val targetPos = (currentPos + deltaMs).coerceAtLeast(0L).let {
                    if (durationMs > 0L) it.coerceAtMost(durationMs) else it
                }
                ctrl.transportControls.seekTo(targetPos)
                handler.postDelayed({ syncPlaybackStateOnly() }, 300L)
            }
            "volume_up" -> adjustMusicVolume(AudioManager.ADJUST_RAISE)
            "volume_down" -> adjustMusicVolume(AudioManager.ADJUST_LOWER)
        }
    }

    private fun adjustMusicVolume(direction: Int) {
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
            val pct = readMusicVolumePct()
            lastSnapshot = lastSnapshot?.copy(volumePct = pct)
            wearBridge.sendRawJson(ProtocolEncoder.volumeResult(pct))
        } catch (t: Throwable) {
            Log.w(TAG, "Adjust volume failed", t)
        }
    }

    private fun readMusicVolumePct(): Int {
        return try {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, max)
            ((cur * 100f) / max).toInt()
        } catch (_: Throwable) {
            -1
        }
    }

    fun reselectActiveSession() {
        ensureSessionObserver(refreshSessions = true)
    }

    fun buildDiagnosticReport(): String {
        val sb = StringBuilder()
        val ctrl = activeController
        if (ctrl == null) {
            sb.appendLine("Active controller: null (未检测到正在活跃的媒体会话)")
            return sb.toString()
        }
        sb.appendLine("Package: ${ctrl.packageName} (${resolveAppName(ctrl.packageName)})")

        val state = ctrl.playbackState
        if (state == null) {
            sb.appendLine("PlaybackState: null")
        } else {
            sb.appendLine("PlaybackState: state=${state.state}, actions=0x${state.actions.toString(16)}")
            val custom = state.customActions
            if (custom.isNullOrEmpty()) {
                sb.appendLine("CustomActions: (empty)")
            } else {
                sb.appendLine("CustomActions (${custom.size}):")
                custom.forEachIndexed { idx, act ->
                    val extraKeys = act.extras?.keySet()?.joinToString(",") ?: "none"
                    sb.appendLine("  [$idx] action='${act.action}', name='${act.name}', extras=[$extraKeys]")
                }
            }
        }

        val metadata = ctrl.metadata
        if (metadata == null) {
            sb.appendLine("MediaMetadata: null")
        } else {
            val keys = metadata.keySet().sorted()
            sb.appendLine("Metadata keys (${keys.size}): ${keys.joinToString(", ")}")
            val userRating = metadata.getRating(MediaMetadata.METADATA_KEY_USER_RATING)
            val rating = metadata.getRating(MediaMetadata.METADATA_KEY_RATING)
            sb.appendLine("USER_RATING: $userRating | RATING: $rating")
            val lyricLen = extractLyricInfoJson(metadata)?.length ?: 0
            sb.appendLine("lyricInfo len: $lyricLen")
        }

        val sbn = findActivePlayerNotification()
        if (sbn == null) {
            sb.appendLine("Notification: null")
        } else {
            val actions = sbn.notification.actions
            if (actions.isNullOrEmpty()) {
                sb.appendLine("Notif actions: (empty)")
            } else {
                sb.appendLine("Notif actions (${actions.size}):")
                actions.forEachIndexed { idx, act ->
                    sb.appendLine("  [$idx] title='${act.title}', hasIntent=${act.actionIntent != null}")
                }
            }
            val extras = sbn.notification.extras
            val eKeys = extras?.keySet()?.sorted()?.joinToString(", ") ?: "none"
            sb.appendLine("Notif extras keys: $eKeys")
            val hasCustomView = sbn.notification.contentView != null || sbn.notification.bigContentView != null
            sb.appendLine("Notif custom RemoteViews: $hasCustomView")
        }
        return sb.toString().trim()
    }

    private fun pickController(controllers: List<MediaController>?) {
        val settings = BandLyricPrefs.read(this)
        val allowed = if (settings.listenAllPlayers || settings.allowedPlayerPackages.isEmpty()) {
            null
        } else {
            settings.allowedPlayerPackages
        }
        val candidates = controllers.orEmpty().filter { ctrl ->
            ctrl.packageName != packageName && (allowed == null || allowed.contains(ctrl.packageName))
        }
        if (candidates.isEmpty()) {
            if (activeController != null) {
                detachController()
                resetToIdle()
            }
            return
        }

        val current = activeController
        val currentInCandidates = current?.let { cur ->
            candidates.firstOrNull { it.sessionToken == cur.sessionToken }
        }
        // Keep the currently playing session so paused background players cannot hijack it
        val chosen = when {
            currentInCandidates != null && isPlaying(currentInCandidates.playbackState) -> currentInCandidates
            else -> candidates.firstOrNull { isPlaying(it.playbackState) }
                ?: currentInCandidates
                ?: candidates.first()
        }

        if (chosen.sessionToken == activeController?.sessionToken) {
            return
        }
        detachController()
        activeController = chosen
        chosen.registerCallback(controllerCallback, handler)
        Log.i(TAG, "Attached to player session: ${chosen.packageName} (${resolveAppName(chosen.packageName)})")
        syncAll(forceFull = true)
    }

    private fun resolveAppName(pkg: String): String {
        if (pkg.isBlank()) return ""
        return try {
            val ai = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(ai).toString()
        } catch (_: Throwable) {
            pkg
        }
    }

    private fun detachController() {
        activeController?.unregisterCallback(controllerCallback)
        activeController = null
    }

    private fun resetToIdle() {
        handler.removeCallbacks(pendingMetadataSync)
        onlineFetchSeq.incrementAndGet()
        lastSyncedSongId = null
        lastSyncedCoverHash = 0
        lastSyncedCoverSongId = null
        lastCoverSummary = "无"
        lastSentLyricKey = null
        currentLyricLines = emptyList()
        activeOnlineSongId = null
        activeOnlineSource = ""
        activeOnlineLines = emptyList()
        forceOnlineOverrideSongId = null
        fetchingOnlineSongId = null
        val idle = NowPlayingSnapshot(
            songId = "",
            title = "等待音乐播放",
            artist = "打开音乐播放器",
            album = "",
            playerName = "",
            playerPackage = "",
            durationMs = 0L,
            positionMs = 0L,
            isPlaying = false,
            isLiked = false,
            canLike = false,
            hasCover = false,
            bgColor = CoverCompressor.defaultBgColor(),
            volumePct = readMusicVolumePct(),
            lyricCount = 0,
            lyricSource = "",
            firstLyricPreview = "",
            activeLyricLine = "",
            isFetchingOnlineLyric = false
        )
        lastSnapshot = idle
        _coverPreview.value = null
        _snapshot.value = idle
        updateForegroundNotification()
        wearBridge.clearPendingQueue()
        wearBridge.sendRawJson(ProtocolEncoder.songMeta(idle))
    }

    private fun syncAll(forceFull: Boolean) {
        val ctrl = activeController ?: return
        val metadata = ctrl.metadata ?: return
        val state = ctrl.playbackState

        val rawLyricInfo = extractLyricInfoJson(metadata)
        val parsedLyric: LyricInfoPayload? = LyricInfoParser.parse(rawLyricInfo)
        val rawMetadataLrc = extractMetadataLrc(metadata)

        val title = parsedLyric?.songName?.ifBlank { null }
            ?: metadata.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: "未知歌曲"
        val artist = parsedLyric?.artist?.ifBlank { null }
            ?: metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: "未知歌手"
        val album = parsedLyric?.album?.ifBlank { null }
            ?: metadata.getString(MediaMetadata.METADATA_KEY_ALBUM)
            ?: ""
        val songId = parsedLyric?.songId?.ifBlank { null } ?: "$title|$artist"
        val durationMs = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0L)
        val positionMs = estimatePositionMs(state, durationMs)
        val playing = isPlaying(state)
        val likeInfo = detectLikeState(state, metadata)
        val bitmap: Bitmap? = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
        val settings = BandLyricPrefs.read(this)
        val coverEnabled = settings.sendCover
        val usePng = settings.usePngCover
        val coverHash = if (bitmap != null) CoverCompressor.computeBitmapHash(bitmap) else 0
        val songChanged = forceFull || songId != lastSyncedSongId

        if (songId != activeOnlineSongId) {
            activeOnlineSongId = null
            activeOnlineSource = ""
            activeOnlineLines = emptyList()
            if (songId != forceOnlineOverrideSongId) {
                forceOnlineOverrideSongId = null
            }
        }

        // Resolve lyrics: forced online override -> LyricInfo -> MediaMetadata LRC -> cached online -> async online fetch
        val metadataLrcLines = if (
            !rawMetadataLrc.isNullOrBlank() &&
            (parsedLyric == null || parsedLyric.lines.isEmpty()) &&
            forceOnlineOverrideSongId != songId
        ) {
            OnlineLyricFetcher.parseLrcWithTranslation(rawMetadataLrc)
        } else {
            emptyList()
        }

        val resolvedLines: List<LyricLine>
        val resolvedSource: String
        val resolvedLyricKey: String
        when {
            forceOnlineOverrideSongId == songId && activeOnlineSongId == songId && activeOnlineLines.isNotEmpty() -> {
                resolvedLines = activeOnlineLines
                resolvedSource = activeOnlineSource
                resolvedLyricKey = "online:$songId:$activeOnlineSource:${activeOnlineLines.size}"
            }
            parsedLyric != null && parsedLyric.lines.isNotEmpty() -> {
                resolvedLines = parsedLyric.lines
                resolvedSource = "LyricInfo [本地]"
                resolvedLyricKey = "lyricInfo:$songId:${rawLyricInfo?.length ?: 0}:${rawLyricInfo.hashCode()}"
            }
            metadataLrcLines.isNotEmpty() -> {
                resolvedLines = metadataLrcLines
                resolvedSource = "Metadata [本地]"
                resolvedLyricKey = "metaLrc:$songId:${rawMetadataLrc?.length ?: 0}:${rawMetadataLrc.hashCode()}"
            }
            activeOnlineSongId == songId && activeOnlineLines.isNotEmpty() -> {
                resolvedLines = activeOnlineLines
                resolvedSource = activeOnlineSource
                resolvedLyricKey = "online:$songId:$activeOnlineSource:${activeOnlineLines.size}"
            }
            else -> {
                resolvedLines = emptyList()
                resolvedSource = ""
                resolvedLyricKey = ""
            }
        }
        currentLyricLines = resolvedLines

        val isFetchingOnline = fetchingOnlineSongId == songId && resolvedLines.isEmpty()

        // Detect late-arriving or swapped cover art even when songId didn't change
        val coverChanged = coverEnabled && bitmap != null && (
            songChanged ||
                coverHash != lastSyncedCoverHash ||
                lastSyncedCoverSongId != songId ||
                usePng != lastSyncedCoverUsePng
            )
        val coverPayload = if (coverChanged && bitmap != null) {
            CoverCompressor.compressAndChunk(bitmap, usePng = usePng)
        } else {
            null
        }
        val bgColor = coverPayload?.bgColor
            ?: if (bitmap != null) CoverCompressor.extractAmbientColorHex(bitmap)
            else CoverCompressor.defaultBgColor()

        if (coverPayload != null) {
            val fmt = if (coverPayload.mime == "image/png") "PNG" else "JPG"
            val kb = String.format("%.1f", coverPayload.sizeBytes / 1024f)
            lastCoverSummary = if (coverPayload.chunks.isNotEmpty()) {
                "$fmt ${coverPayload.sizePx}×${coverPayload.sizePx} · ${kb}KB (${coverPayload.chunks.size}片)"
            } else {
                "$fmt 过大已跳过 (${kb}KB)"
            }
        } else if (!coverEnabled) {
            lastCoverSummary = "已关闭封面发送"
        } else if (bitmap == null) {
            lastCoverSummary = "等待封面"
        }

        val activeLineText = findActiveLyricLine(resolvedLines, positionMs)
        val playerPkg = ctrl.packageName.orEmpty()
        val snapshot = NowPlayingSnapshot(
            songId = songId,
            title = title,
            artist = artist,
            album = album,
            playerName = resolveAppName(playerPkg),
            playerPackage = playerPkg,
            durationMs = durationMs,
            positionMs = positionMs,
            isPlaying = playing,
            isLiked = likeInfo.isLiked,
            canLike = likeInfo.canLike,
            hasCover = coverEnabled && bitmap != null,
            coverSummary = lastCoverSummary,
            bgColor = bgColor,
            volumePct = readMusicVolumePct(),
            lyricCount = resolvedLines.size,
            lyricSource = resolvedSource,
            firstLyricPreview = resolvedLines.firstOrNull()?.text ?: "",
            activeLyricLine = activeLineText,
            isFetchingOnlineLyric = isFetchingOnline
        )
        lastSnapshot = snapshot
        if (bitmap == null) {
            _coverPreview.value = null
        } else if (songChanged || coverChanged || _coverPreview.value == null) {
            _coverPreview.value = try {
                Bitmap.createScaledBitmap(bitmap, 144, 144, true)
            } catch (_: Throwable) {
                null
            }
        }
        _snapshot.value = snapshot
        ensureForegroundService()
        updateForegroundNotification()

        if (songChanged || coverChanged) {
            lastFullSyncElapsedMs = SystemClock.elapsedRealtime()
            lastSyncedSongId = songId
            // Clear any stale queued chunks from the previous track/cover before pushing fresh art
            if (coverChanged) {
                wearBridge.clearPendingQueue()
            }
            val metaSnapshot = snapshot.copy(
                hasCover = coverEnabled && bitmap != null && (coverPayload == null || coverPayload.chunks.isNotEmpty())
            )
            wearBridge.sendRawJson(ProtocolEncoder.songMeta(metaSnapshot))

            if (coverPayload != null && coverPayload.chunks.isNotEmpty()) {
                lastSyncedCoverHash = coverHash
                lastSyncedCoverSongId = songId
                lastSyncedCoverUsePng = usePng
                wearBridge.markCoverTransfer(songId)
                coverPayload.chunks.forEachIndexed { index, chunk ->
                    wearBridge.sendRawJson(
                        ProtocolEncoder.coverChunk(
                            songId = songId,
                            mime = coverPayload.mime,
                            index = index,
                            total = coverPayload.chunks.size,
                            chunk = chunk
                        )
                    )
                }
            } else if (songChanged) {
                lastSyncedCoverHash = 0
                lastSyncedCoverSongId = null
            }
        } else {
            wearBridge.sendRawJson(ProtocolEncoder.playbackState(snapshot))
        }

        if (resolvedLines.isNotEmpty() && (songChanged || coverChanged || resolvedLyricKey != lastSentLyricKey)) {
            lastSentLyricKey = resolvedLyricKey
            ProtocolEncoder.lyricDataChunks(songId, resolvedLines).forEach { frame ->
                wearBridge.sendRawJson(frame)
            }
        }

        // Trigger async online fallback when no local/cached lyrics exist and online fallback is enabled
        if (resolvedLines.isEmpty() && settings.onlineLyricsEnabled && fetchingOnlineSongId != songId) {
            fetchOnlineLyricsAsync(
                songId = songId,
                title = title,
                artist = artist,
                album = album,
                durationMs = durationMs,
                bypassCache = false,
                forceOverride = false,
                onDone = null
            )
        }
    }

    private fun fetchOnlineLyricsAsync(
        songId: String,
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        bypassCache: Boolean,
        forceOverride: Boolean,
        onDone: ((source: String?, lineCount: Int) -> Unit)?
    ) {
        val seq = onlineFetchSeq.incrementAndGet()
        val prefs = BandLyricPrefs.read(this)
        fetchingOnlineSongId = songId
        lastSnapshot = lastSnapshot?.takeIf { it.songId == songId }?.copy(isFetchingOnlineLyric = true)
        lastSnapshot?.let { _snapshot.value = it }

        lyricExecutor.execute {
            val result = OnlineLyricFetcher.fetch(
                title = title,
                artist = artist,
                album = album,
                durationMs = durationMs,
                sourceOrder = prefs.onlineLyricSourceOrder,
                disabledSources = prefs.disabledLyricSources,
                bypassCache = bypassCache
            )
            handler.post {
                if (seq != onlineFetchSeq.get()) {
                    return@post
                }
                if (fetchingOnlineSongId == songId) {
                    fetchingOnlineSongId = null
                }
                val currentSongId = lastSnapshot?.songId
                if (currentSongId != songId) {
                    onDone?.invoke(null, 0)
                    return@post
                }
                if (result != null && result.lines.isNotEmpty()) {
                    activeOnlineSongId = songId
                    activeOnlineSource = result.source
                    activeOnlineLines = result.lines
                    if (forceOverride) {
                        forceOnlineOverrideSongId = songId
                    }
                    currentLyricLines = result.lines
                    val posMs = estimatePositionMs(activeController?.playbackState, lastSnapshot?.durationMs ?: durationMs)
                    val updated = lastSnapshot!!.copy(
                        positionMs = posMs,
                        lyricCount = result.lines.size,
                        lyricSource = result.source,
                        firstLyricPreview = result.lines.firstOrNull()?.text.orEmpty(),
                        activeLyricLine = findActiveLyricLine(result.lines, posMs),
                        isFetchingOnlineLyric = false
                    )
                    lastSnapshot = updated
                    _snapshot.value = updated
                    lastSentLyricKey = "online:$songId:${result.source}:${result.lines.size}:$seq"
                    ProtocolEncoder.lyricDataChunks(songId, result.lines).forEach { frame ->
                        wearBridge.sendRawJson(frame)
                    }
                    onDone?.invoke(result.source, result.lines.size)
                } else {
                    lastSnapshot = lastSnapshot?.copy(isFetchingOnlineLyric = false)
                    lastSnapshot?.let { _snapshot.value = it }
                    onDone?.invoke(null, 0)
                }
            }
        }
    }

    private fun extractMetadataLrc(metadata: MediaMetadata): String? {
        return try {
            val raw = metadata.getString(KEY_METADATA_LYRIC)
                ?: metadata.getText(KEY_METADATA_LYRIC)?.toString()
            raw?.takeIf { it.contains('[') && it.contains(':') && it.contains(']') }
        } catch (_: Throwable) {
            null
        }
    }

    private fun findActiveLyricLine(lines: List<LyricLine>, positionMs: Long): String {
        if (lines.isEmpty()) return ""
        var active = lines.first().text
        for (line in lines) {
            if (line.timeMs <= positionMs + 250L) {
                if (line.text.isNotBlank()) active = line.text
            } else {
                break
            }
        }
        return active
    }

    private fun extractLyricInfoJson(metadata: MediaMetadata): String? {
        return try {
            metadata.getString(KEY_LYRIC_INFO)
                ?: metadata.getText(KEY_LYRIC_INFO)?.toString()
                ?: metadata.description.extras?.getString(KEY_LYRIC_INFO)
        } catch (_: Throwable) {
            null
        }
    }

    private fun syncPlaybackStateOnly() {
        val ctrl = activeController ?: return
        val current = lastSnapshot ?: run {
            syncAll(forceFull = true)
            return
        }
        val state = ctrl.playbackState
        val positionMs = estimatePositionMs(state, current.durationMs)
        val likeInfo = detectLikeState(state, ctrl.metadata)
        val updated = current.copy(
            positionMs = positionMs,
            isPlaying = isPlaying(state),
            isLiked = likeInfo.isLiked,
            canLike = likeInfo.canLike,
            volumePct = readMusicVolumePct(),
            activeLyricLine = findActiveLyricLine(currentLyricLines, positionMs)
        )
        lastSnapshot = updated
        _snapshot.value = updated
        updateForegroundNotification()
        wearBridge.sendRawJson(ProtocolEncoder.playbackState(updated))
    }

    private fun toggleLike() {
        val ctrl = activeController
        val songId = lastSnapshot?.songId ?: ""
        if (ctrl == null) {
            wearBridge.sendRawJson(ProtocolEncoder.likeResult(songId, false, false, "未检测到播放器"))
            return
        }

        // Strategy 1: MediaSession PlaybackState.CustomAction
        val customAction = findLikeCustomAction(ctrl.playbackState)
        if (customAction != null) {
            try {
                ctrl.transportControls.sendCustomAction(customAction, null)
                val nextLiked = !(lastSnapshot?.isLiked ?: false)
                wearBridge.sendRawJson(
                    ProtocolEncoder.likeResult(
                        songId,
                        true,
                        nextLiked,
                        if (nextLiked) "已收藏" else "已取消收藏"
                    )
                )
                handler.postDelayed({ syncPlaybackStateOnly() }, 600L)
                return
            } catch (e: Throwable) {
                Log.w(TAG, "CustomAction like failed", e)
            }
        }

        // Strategy 2: Notification Action button PendingIntent
        val notifAction = findLikeNotificationAction()
        if (notifAction?.actionIntent != null) {
            try {
                notifAction.actionIntent.send()
                val nextLiked = !(lastSnapshot?.isLiked ?: false)
                wearBridge.sendRawJson(
                    ProtocolEncoder.likeResult(
                        songId,
                        true,
                        nextLiked,
                        if (nextLiked) "已收藏" else "已取消收藏"
                    )
                )
                handler.postDelayed({ syncPlaybackStateOnly() }, 600L)
                return
            } catch (e: Throwable) {
                Log.w(TAG, "Notification action like failed", e)
            }
        }

        wearBridge.sendRawJson(
            ProtocolEncoder.likeResult(songId, false, lastSnapshot?.isLiked ?: false, "当前播放器不支持收藏")
        )
    }

    private data class LikeInfo(val canLike: Boolean, val isLiked: Boolean)

    private fun detectLikeState(state: PlaybackState?, metadata: MediaMetadata?): LikeInfo {
        // Priority 1: METADATA_KEY_USER_RATING (NetEase Cloud Music reports Rating:style=1 rating=1.0 when liked)
        val userRating = try {
            metadata?.getRating(MediaMetadata.METADATA_KEY_USER_RATING)
        } catch (_: Throwable) {
            null
        }
        val canTrigger = findLikeCustomAction(state) != null || findLikeNotificationAction() != null
        if (userRating != null && userRating.ratingStyle == Rating.RATING_HEART) {
            return LikeInfo(canLike = canTrigger, isLiked = userRating.hasHeart())
        }
        // Priority 2: Fallback to label inspection when rating is absent
        val custom = findLikeCustomAction(state)
        if (custom != null) {
            val label = "${custom.action} ${custom.name}"
            return LikeInfo(canLike = true, isLiked = isLikedLabel(label))
        }
        val notifAction = findLikeNotificationAction()
        if (notifAction != null) {
            val label = notifAction.title?.toString().orEmpty()
            return LikeInfo(canLike = true, isLiked = isLikedLabel(label))
        }
        return LikeInfo(canLike = false, isLiked = false)
    }

    private fun findLikeCustomAction(state: PlaybackState?): PlaybackState.CustomAction? {
        val actions = state?.customActions ?: return null
        // Prefer NetEase's native STAR action first, then generic COLLECT/like keywords
        return actions.firstOrNull { it.action.equals(NETEASE_STAR_ACTION, ignoreCase = true) }
            ?: actions.firstOrNull { it.action.equals(UCAR_COLLECT_ACTION, ignoreCase = true) }
            ?: actions.firstOrNull { action ->
                val key = "${action.action} ${action.name}".lowercase()
                LIKE_KEYWORDS.any { key.contains(it) }
            }
    }

    private fun findActivePlayerNotification(): StatusBarNotification? {
        val pkg = activeController?.packageName ?: return null
        return try {
            activeNotifications?.firstOrNull { it.packageName == pkg }
        } catch (_: Throwable) {
            null
        }
    }

    private fun findLikeNotificationAction(): Notification.Action? {
        val sbn = findActivePlayerNotification() ?: return null
        return sbn.notification.actions?.firstOrNull { action ->
            val title = action.title?.toString()?.lowercase().orEmpty()
            LIKE_KEYWORDS.any { title.contains(it) }
        }
    }

    private fun isLikedLabel(label: String): Boolean {
        val lower = label.lowercase()
        return lower.contains("取消") ||
            lower.contains("已收藏") ||
            lower.contains("已喜欢") ||
            lower.contains("unlike") ||
            lower.contains("disfavor")
    }

    private fun isPlaying(state: PlaybackState?): Boolean {
        return state?.state == PlaybackState.STATE_PLAYING
    }

    private fun estimatePositionMs(state: PlaybackState?, durationMs: Long): Long {
        if (state == null) return 0L
        var pos = state.position.coerceAtLeast(0L)
        if (state.state == PlaybackState.STATE_PLAYING && state.lastPositionUpdateTime > 0L) {
            val delta = (SystemClock.elapsedRealtime() - state.lastPositionUpdateTime).coerceAtLeast(0L)
            pos += (delta * state.playbackSpeed).toLong()
        }
        return if (durationMs > 0L) pos.coerceAtMost(durationMs) else pos
    }

    companion object {
        private const val TAG = "BandLyricService"
        private const val NETEASE_STAR_ACTION = "com.netease.cloudmusic.STAR"
        private const val UCAR_COLLECT_ACTION = "ucar.media.action.COLLECT"
        private const val KEY_LYRIC_INFO = "lyricInfo"
        private const val KEY_METADATA_LYRIC = "android.media.metadata.LYRIC"
        private const val METADATA_DEBOUNCE_MS = 300L
        private const val CALIBRATION_INTERVAL_MS = 5000L
        private const val WEAR_RECONNECT_INTERVAL_MS = 10_000L
        private const val FGS_CHANNEL_ID = "bandlyric_bg_sync"
        private const val FGS_NOTIFICATION_ID = 1001

        private val LIKE_KEYWORDS = listOf(
            "收藏", "喜欢", "红心", "like", "love", "heart", "favor"
        )

        private val _serviceAlive = MutableStateFlow(false)
        val serviceAlive: StateFlow<Boolean> = _serviceAlive.asStateFlow()

        private val _listenerBound = MutableStateFlow(false)
        val listenerBound: StateFlow<Boolean> = _listenerBound.asStateFlow()

        val serviceConnected: StateFlow<Boolean>
            get() = listenerBound

        private val _snapshot = MutableStateFlow<NowPlayingSnapshot?>(null)
        val snapshotFlow: StateFlow<NowPlayingSnapshot?> = _snapshot.asStateFlow()

        private val _coverPreview = MutableStateFlow<Bitmap?>(null)
        val coverPreviewFlow: StateFlow<Bitmap?> = _coverPreview.asStateFlow()

        private val _wearStatus = MutableStateFlow(
            WearStatus(
                ready = false,
                state = "等待监听服务启动",
                nodeId = "",
                listenerState = "未注册",
                sentCount = 0,
                okCount = 0,
                rxCount = 0,
                lastRx = "",
                lastRxRaw = "",
                lastError = ""
            )
        )
        val wearStatusFlow: StateFlow<WearStatus> = _wearStatus.asStateFlow()

        @Volatile
        var instance: MediaMonitorService? = null
            private set
    }
}
