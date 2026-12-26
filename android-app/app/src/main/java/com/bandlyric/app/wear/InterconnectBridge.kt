package com.bandlyric.app.wear

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.bandlyric.app.model.LyricLine
import com.bandlyric.app.model.NowPlayingSnapshot
import com.bandlyric.app.model.WearStatus
import com.xiaomi.xms.wearable.Wearable
import com.xiaomi.xms.wearable.auth.AuthApi
import com.xiaomi.xms.wearable.auth.Permission
import com.xiaomi.xms.wearable.exception.SignatureVerifyFailedException
import com.xiaomi.xms.wearable.message.MessageApi
import com.xiaomi.xms.wearable.message.OnMessageReceivedListener
import com.xiaomi.xms.wearable.node.NodeApi
import com.xiaomi.xms.wearable.service.OnServiceConnectionListener
import com.xiaomi.xms.wearable.service.ServiceApi
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

interface InterconnectBridge {
    fun init(context: Context): Boolean
    fun connect(launchApp: Boolean)
    fun sendRawJson(json: String)
    fun clearPendingQueue()
    fun markCoverTransfer(songId: String)
    fun isSendingCoverFor(songId: String): Boolean
    fun release()
    fun setCommandListener(listener: (action: String, data: JSONObject) -> Unit)
    fun setStatusListener(listener: (WearStatus) -> Unit)
    fun currentStatus(): WearStatus
}

/**
 * Strongly-typed Xiaomi Wear Interconnect bridge built directly against
 * xms-wearable-lib_1.4_release.aar (zero reflection / zero Proxy indirection).
 * Holds a timed PARTIAL_WAKE_LOCK while draining queued frames and auto-reconnects
 * in the background after transient disconnects.
 */
class XiaomiInterconnectBridge : InterconnectBridge {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val sendExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "BandLyric-WearTX").apply { isDaemon = false }
    }
    private val sendQueue = LinkedBlockingQueue<String>()
    private val queueDraining = AtomicBoolean(false)

    private var appContext: Context? = null
    private var txWakeLock: PowerManager.WakeLock? = null
    private var serviceApi: ServiceApi? = null
    private var nodeApi: NodeApi? = null
    private var authApi: AuthApi? = null
    private var messageApi: MessageApi? = null

    @Volatile
    private var released: Boolean = false

    @Volatile
    private var lastAutoConnectElapsedMs: Long = 0L

    @Volatile
    private var reconnectBackoffMs: Long = RECONNECT_BASE_MS

    private val reconnectRunnable = Runnable {
        if (!released && !ready && !connecting) {
            Log.i(TAG, "Auto-reconnecting to wearable service...")
            connect(launchApp = false)
        }
    }

    @Volatile
    private var nodeId: String? = null

    @Volatile
    private var registeredNodeId: String? = null

    @Volatile
    private var ready: Boolean = false

    @Volatile
    private var connecting: Boolean = false

    @Volatile
    private var stateText: String = "未初始化"

    @Volatile
    private var listenerState: String = "未注册"

    @Volatile
    private var lastError: String = ""

    @Volatile
    private var sentCount: Int = 0

    @Volatile
    private var okCount: Int = 0

    @Volatile
    private var rxCount: Int = 0

    @Volatile
    private var lastRx: String = ""

    @Volatile
    private var lastRxRaw: String = ""

    @Volatile
    private var activeCoverSongId: String? = null

    private var commandListener: ((String, JSONObject) -> Unit)? = null
    private var statusListener: ((WearStatus) -> Unit)? = null

    private val serviceConnectionListener = object : OnServiceConnectionListener {
        override fun onServiceConnected() {
            Log.i(TAG, "Wearable service connected")
            stateText = if (ready) "已连接手环" else "穿戴服务已就绪"
            emitStatus()
            if (!ready && !connecting) {
                connect(launchApp = false)
            }
        }

        override fun onServiceDisconnected() {
            Log.w(TAG, "Wearable service disconnected")
            ready = false
            registeredNodeId = null
            listenerState = "服务断开"
            stateText = "穿戴服务已断开，正在重连…"
            emitStatus()
            scheduleReconnect()
        }
    }

    private val messageListener = OnMessageReceivedListener { fromNodeId, data ->
        try {
            val text = String(data, StandardCharsets.UTF_8)
            Log.i(TAG, "RX from=$fromNodeId (${data.size}B): $text")
            lastRxRaw = text.take(100)
            handleIncomingMessage(text)
        } catch (t: Throwable) {
            lastError = "RX异常: ${shortError(t)}"
            Log.e(TAG, lastError, t)
            emitStatus()
        }
    }

    override fun setCommandListener(listener: (action: String, data: JSONObject) -> Unit) {
        commandListener = listener
    }

    override fun setStatusListener(listener: (WearStatus) -> Unit) {
        statusListener = listener
        listener(currentStatus())
    }

    override fun currentStatus(): WearStatus = WearStatus(
        ready = ready,
        state = stateText,
        nodeId = nodeId.orEmpty(),
        listenerState = listenerState,
        sentCount = sentCount,
        okCount = okCount,
        rxCount = rxCount,
        lastRx = lastRx,
        lastRxRaw = lastRxRaw,
        lastError = lastError
    )

    @Synchronized
    override fun init(context: Context): Boolean {
        released = false
        if (appContext == null) {
            appContext = context.applicationContext ?: context
        }
        val ctx = appContext ?: return false
        if (txWakeLock == null) {
            try {
                val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
                txWakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BandLyric:WearTX")?.apply {
                    setReferenceCounted(false)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Create WakeLock failed", t)
            }
        }
        if (nodeApi != null && messageApi != null) {
            return true
        }
        return try {
            serviceApi = Wearable.getServiceApi(ctx).also {
                it.registerServiceConnectionListener(serviceConnectionListener)
            }
            nodeApi = Wearable.getNodeApi(ctx)
            authApi = Wearable.getAuthApi(ctx)
            messageApi = Wearable.getMessageApi(ctx)
            stateText = "SDK 已就绪（待连接）"
            lastError = ""
            emitStatus()
            true
        } catch (t: Throwable) {
            stateText = "SDK 初始化失败"
            lastError = shortError(t)
            Log.e(TAG, "Init Xiaomi wearable SDK failed", t)
            emitStatus()
            false
        }
    }

    override fun connect(launchApp: Boolean) {
        val ctx = appContext
        if (nodeApi == null && ctx != null) {
            init(ctx)
        }
        val nApi = nodeApi ?: run {
            stateText = "SDK 未初始化"
            emitStatus()
            return
        }
        synchronized(this) {
            if (connecting) return
            connecting = true
        }
        stateText = "正在查找手环节点…"
        lastError = ""
        emitStatus()

        if (ctx != null && !isMiFitnessInstalled(ctx)) {
            ready = false
            connecting = false
            stateText = "未安装小米运动健康"
            lastError = "请先安装「小米运动健康」并连接小米手环 9 Pro"
            emitStatus()
            return
        }

        try {
            nApi.connectedNodes
                .addOnSuccessListener { nodes ->
                    if (nodes.isNullOrEmpty()) {
                        ready = false
                        connecting = false
                        stateText = "未发现已连接手环"
                        lastError = "请确认小米手环 9 Pro 已在「小米运动健康」中保持连接"
                        emitStatus()
                        return@addOnSuccessListener
                    }
                    val id = nodes.first().id
                    if (id.isNullOrBlank()) {
                        failConnect("手环节点 ID 为空")
                        return@addOnSuccessListener
                    }
                    nodeId = id
                    stateText = "已发现手环，校验授权…"
                    emitStatus()
                    authorize(id, launchApp)
                }
                .addOnFailureListener { error ->
                    val detail = shortError(error)
                    if (isSignatureError(error)) {
                        failSignature("connectedNodes", error)
                    } else if (isWearAppMissingError(error)) {
                        failWearAppMissing("connectedNodes", error)
                    } else {
                        failConnect("connectedNodes 失败: $detail")
                    }
                }
        } catch (t: Throwable) {
            failConnect("查找节点异常: ${shortError(t)}")
        }
    }

    private fun authorize(id: String, launchApp: Boolean) {
        val aApi = authApi ?: run {
            openWearApp(id, launchApp)
            return
        }
        try {
            aApi.checkPermissions(id, arrayOf(Permission.DEVICE_MANAGER))
                .addOnSuccessListener { granted ->
                    val ok = granted != null && granted.isNotEmpty() && granted[0]
                    if (ok) {
                        openWearApp(id, launchApp)
                    } else {
                        requestPermission(aApi, id, launchApp)
                    }
                }
                .addOnFailureListener { error ->
                    if (isSignatureError(error)) {
                        failSignature("checkPermissions", error)
                        return@addOnFailureListener
                    }
                    Log.w(TAG, "checkPermissions failed, continuing: ${shortError(error)}")
                    openWearApp(id, launchApp)
                }
        } catch (t: Throwable) {
            Log.w(TAG, "authorize exception, continuing: ${shortError(t)}")
            openWearApp(id, launchApp)
        }
    }

    private fun requestPermission(aApi: AuthApi, id: String, launchApp: Boolean) {
        try {
            aApi.requestPermission(id, Permission.DEVICE_MANAGER)
                .addOnSuccessListener {
                    stateText = "请在小米运动健康中允许授权"
                    emitStatus()
                    openWearApp(id, launchApp)
                }
                .addOnFailureListener { error ->
                    lastError = "请求授权失败: ${shortError(error)}"
                    Log.w(TAG, lastError)
                    emitStatus()
                    openWearApp(id, launchApp)
                }
        } catch (t: Throwable) {
            Log.w(TAG, "requestPermission exception: ${shortError(t)}")
            openWearApp(id, launchApp)
        }
    }

    private fun openWearApp(id: String, launchApp: Boolean) {
        if (!launchApp) {
            reRegisterListener(id)
            return
        }
        val nApi = nodeApi ?: run {
            reRegisterListener(id)
            return
        }
        try {
            nApi.launchWearApp(id, WEAR_ENTRY_ROUTE)
                .addOnSuccessListener {
                    Log.i(TAG, "Launched wear app $WEAR_ENTRY_ROUTE")
                    reRegisterListener(id)
                }
                .addOnFailureListener { error ->
                    if (isSignatureError(error)) {
                        failSignature("launchWearApp", error)
                        return@addOnFailureListener
                    }
                    if (isWearAppMissingError(error)) {
                        failWearAppMissing("launchWearApp", error)
                        return@addOnFailureListener
                    }
                    lastError = "拉起手环端失败: ${shortError(error)}"
                    Log.w(TAG, lastError)
                    emitStatus()
                    reRegisterListener(id)
                }
        } catch (t: Throwable) {
            Log.w(TAG, "launchWearApp exception: ${shortError(t)}")
            reRegisterListener(id)
        }
    }

    /**
     * Sequentially removes any prior listener (waiting for its Task callback) before
     * registering [messageListener], eliminating the remove/add race in Mi Fitness.
     */
    private fun reRegisterListener(id: String) {
        val mApi = messageApi ?: run {
            failConnect("messageApi 为空")
            return
        }
        listenerState = "注册中…"
        emitStatus()

        if (registeredNodeId == id) {
            try {
                mApi.removeListener(id)
                    .addOnSuccessListener {
                        registeredNodeId = null
                        doAddListener(mApi, id)
                    }
                    .addOnFailureListener {
                        registeredNodeId = null
                        doAddListener(mApi, id)
                    }
                return
            } catch (t: Throwable) {
                Log.w(TAG, "removeListener exception: ${shortError(t)}")
                registeredNodeId = null
            }
        }
        doAddListener(mApi, id)
    }

    private fun doAddListener(mApi: MessageApi, id: String) {
        try {
            mApi.addListener(id, messageListener)
                .addOnSuccessListener {
                    registeredNodeId = id
                    listenerState = "已注册"
                    markReady()
                }
                .addOnFailureListener { error ->
                    val msg = error.message.orEmpty().lowercase()
                    if (msg.contains("you have registered") || msg.contains("already registered")) {
                        // Force clean re-registration so our listener instance is definitely attached
                        listenerState = "已存在，尝试重绑…"
                        emitStatus()
                        mApi.removeListener(id)
                            .addOnSuccessListener {
                                mApi.addListener(id, messageListener)
                                    .addOnSuccessListener {
                                        registeredNodeId = id
                                        listenerState = "已重绑"
                                        markReady()
                                    }
                                    .addOnFailureListener { err2 ->
                                        listenerState = "重绑失败"
                                        failConnect("重绑监听失败: ${shortError(err2)}")
                                    }
                            }
                            .addOnFailureListener {
                                registeredNodeId = id
                                listenerState = "已注册(旧)"
                                markReady()
                            }
                    } else if (isSignatureError(error)) {
                        listenerState = "签名校验失败"
                        failSignature("addListener", error)
                    } else if (isWearAppMissingError(error)) {
                        listenerState = "未安装手环端"
                        failWearAppMissing("addListener", error)
                    } else {
                        listenerState = "注册失败"
                        failConnect("addListener 失败: ${shortError(error)}")
                    }
                }
        } catch (t: Throwable) {
            listenerState = "注册异常"
            failConnect("addListener 异常: ${shortError(t)}")
        }
    }

    private fun markReady() {
        mainHandler.removeCallbacks(reconnectRunnable)
        reconnectBackoffMs = RECONNECT_BASE_MS
        ready = true
        connecting = false
        stateText = "已连接手环"
        lastError = ""
        emitStatus()
        commandListener?.invoke("request_sync", JSONObject())
    }

    private fun failConnect(reason: String) {
        ready = false
        connecting = false
        stateText = "连接失败"
        lastError = reason
        Log.w(TAG, reason)
        emitStatus()
        scheduleReconnect()
    }

    private fun failSignature(where: String, error: Throwable) {
        ready = false
        connecting = false
        stateText = "签名不一致（请使用官方原包且勿重签名）"
        lastError = "[$where] APK 与手环端 RPK 必须为同一固定签名原包：${shortError(error)}"
        Log.e(TAG, "$stateText $lastError", error)
        emitStatus()
    }

    private fun failWearAppMissing(where: String, error: Throwable) {
        ready = false
        connecting = false
        stateText = "未安装手环端 RPK"
        lastError = "[$where] 请先通过 AstroBox 安装同版本 BandLyric 手环端（com.bandlyric.app）：${shortError(error)}"
        Log.w(TAG, "$stateText $lastError")
        emitStatus()
    }

    private fun isMiFitnessInstalled(context: Context): Boolean {
        val pm = context.packageManager
        return listOf("com.xiaomi.wearable", "com.mi.health").any { pkg ->
            try {
                pm.getPackageInfo(pkg, 0)
                true
            } catch (_: Throwable) {
                false
            }
        }
    }

    private fun isWearAppMissingError(t: Throwable): Boolean {
        var cur: Throwable? = t
        repeat(8) {
            val c = cur ?: return false
            val msg = c.message.orEmpty().lowercase()
            if (msg.contains("1001") ||
                msg.contains("app not installed") ||
                msg.contains("not install") ||
                msg.contains("package not found") ||
                msg.contains("未安装")
            ) {
                return true
            }
            cur = c.cause
        }
        return false
    }

    private fun scheduleReconnect() {
        if (released) return
        mainHandler.removeCallbacks(reconnectRunnable)
        val delay = reconnectBackoffMs
        reconnectBackoffMs = (reconnectBackoffMs * 2L).coerceAtMost(RECONNECT_MAX_MS)
        mainHandler.postDelayed(reconnectRunnable, delay)
    }

    private fun triggerThrottledAutoConnect() {
        if (released || connecting) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastAutoConnectElapsedMs < AUTO_CONNECT_THROTTLE_MS) return
        lastAutoConnectElapsedMs = now
        mainHandler.post {
            if (!released && !connecting) {
                connect(launchApp = false)
            }
        }
    }

    private fun acquireTxWakeLock() {
        try {
            val wl = txWakeLock ?: return
            if (!wl.isHeld) {
                wl.acquire(TX_WAKE_LOCK_TIMEOUT_MS)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "WakeLock acquire failed", t)
        }
    }

    private fun releaseTxWakeLock() {
        try {
            val wl = txWakeLock ?: return
            if (wl.isHeld) {
                wl.release()
            }
        } catch (_: Throwable) {
        }
    }

    override fun release() {
        released = true
        mainHandler.removeCallbacks(reconnectRunnable)
        sendQueue.clear()
        activeCoverSongId = null
        releaseTxWakeLock()
        try {
            sendExecutor.shutdownNow()
        } catch (_: Throwable) {
        }
    }

    override fun clearPendingQueue() {
        sendQueue.clear()
        activeCoverSongId = null
    }

    override fun markCoverTransfer(songId: String) {
        activeCoverSongId = songId.takeIf { it.isNotBlank() }
    }

    override fun isSendingCoverFor(songId: String): Boolean {
        if (songId.isBlank()) return false
        return activeCoverSongId == songId && (queueDraining.get() || sendQueue.isNotEmpty())
    }

    override fun sendRawJson(json: String) {
        if (released) return
        if (messageApi == null || nodeId == null) {
            triggerThrottledAutoConnect()
            return
        }
        if (sendQueue.size >= MAX_QUEUE_SIZE) {
            sendQueue.poll()
        }
        sendQueue.offer(json)
        if (queueDraining.compareAndSet(false, true)) {
            sendExecutor.execute { drainSendQueue() }
        }
    }

    private fun sendSingleFrame(mApi: MessageApi, id: String, bytes: ByteArray): Boolean {
        repeat(MAX_SEND_ATTEMPTS) { attempt ->
            if (released) return false
            val latch = CountDownLatch(1)
            val ok = AtomicBoolean(false)
            val sigFail = AtomicBoolean(false)
            try {
                mApi.sendMessage(id, bytes)
                    .addOnSuccessListener {
                        okCount++
                        ready = true
                        stateText = "已连接手环"
                        emitStatus()
                        ok.set(true)
                        latch.countDown()
                    }
                    .addOnFailureListener { error ->
                        if (isSignatureError(error)) {
                            failSignature("sendMessage", error)
                            sendQueue.clear()
                            sigFail.set(true)
                        } else if (isWearAppMissingError(error)) {
                            failWearAppMissing("sendMessage", error)
                            sendQueue.clear()
                            sigFail.set(true)
                        } else {
                            lastError = "发送失败(${attempt + 1}/$MAX_SEND_ATTEMPTS): ${shortError(error)}"
                            Log.w(TAG, lastError)
                            emitStatus()
                        }
                        latch.countDown()
                    }
                latch.await(SEND_ACK_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            } catch (t: Throwable) {
                lastError = "sendMessage 异常: ${shortError(t)}"
                Log.w(TAG, lastError, t)
                emitStatus()
            }
            if (ok.get()) return true
            if (sigFail.get()) return false
            if (attempt < MAX_SEND_ATTEMPTS - 1) {
                try {
                    Thread.sleep(RETRY_BACKOFF_MS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return false
                }
            }
        }
        return false
    }

    private fun drainSendQueue() {
        acquireTxWakeLock()
        try {
            while (!released) {
                val json = sendQueue.poll() ?: break
                val mApi = messageApi ?: run {
                    triggerThrottledAutoConnect()
                    break
                }
                val id = nodeId ?: run {
                    triggerThrottledAutoConnect()
                    break
                }
                val bytes = json.toByteArray(StandardCharsets.UTF_8)
                if (bytes.size > MAX_SINGLE_MESSAGE_BYTES) {
                    Log.w(TAG, "Dropping oversized frame (${bytes.size} bytes)")
                    continue
                }
                // Renew wake lock timeout on long cover+lyric transfers
                acquireTxWakeLock()
                sentCount++
                val sentOk = sendSingleFrame(mApi, id, bytes)
                if (!sentOk && !released) {
                    ready = false
                    sendQueue.clear()
                    activeCoverSongId = null
                    triggerThrottledAutoConnect()
                    break
                }
                try {
                    Thread.sleep(SEND_PACE_MS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
        } finally {
            queueDraining.set(false)
            if (!released && sendQueue.isNotEmpty() && queueDraining.compareAndSet(false, true)) {
                sendExecutor.execute { drainSendQueue() }
            } else {
                activeCoverSongId = null
                releaseTxWakeLock()
            }
        }
    }

    private fun handleIncomingMessage(rawJson: String) {
        val trimmed = rawJson.trim()
        rxCount++
        val obj = try {
            JSONObject(trimmed)
        } catch (_: Throwable) {
            try {
                when (val unwrapped = JSONTokener(trimmed).nextValue()) {
                    is JSONObject -> unwrapped
                    is String -> JSONObject(unwrapped)
                    else -> {
                        lastRx = "非JSON(${trimmed.take(20)})"
                        emitStatus()
                        return
                    }
                }
            } catch (t: Throwable) {
                lastRx = "解析失败"
                lastError = "解析指令失败: ${trimmed.take(40)}"
                Log.w(TAG, lastError, t)
                emitStatus()
                return
            }
        }

        if (obj.optString("type") == "command") {
            val data = obj.optJSONObject("data") ?: JSONObject()
            val action = data.optString("action", "")
            if (action.isNotBlank()) {
                lastRx = action
                emitStatus()
                if (action == "request_sync") {
                    data.put("_fromWatch", true)
                }
                commandListener?.invoke(action, data)
                return
            }
        }
        lastRx = obj.optString("type", "unknown").take(32)
        emitStatus()
    }

    private fun isSignatureError(t: Throwable): Boolean {
        if (t is SignatureVerifyFailedException) return true
        var cur: Throwable? = t
        repeat(8) {
            val c = cur ?: return false
            val msg = c.message.orEmpty().lowercase()
            if (c.javaClass.name.contains("SignatureVerifyFailed") ||
                msg.contains("fingerprint verify failed") ||
                msg.contains("签名") ||
                msg.contains("证书")
            ) {
                return true
            }
            cur = c.cause
        }
        return false
    }

    private fun shortError(t: Throwable): String {
        val base = "${t.javaClass.simpleName}: ${t.message.orEmpty()}"
        return if (base.length > 260) base.take(260) + "…" else base
    }

    private fun emitStatus() {
        statusListener?.invoke(currentStatus())
    }

    companion object {
        private const val TAG = "BandLyricWear"
        const val WEAR_ENTRY_ROUTE = "/pages/index"
        private const val MAX_QUEUE_SIZE = 72
        private const val MAX_SINGLE_MESSAGE_BYTES = 2_048
        private const val SEND_ACK_TIMEOUT_MS = 2_500L
        private const val SEND_PACE_MS = 180L
        private const val MAX_SEND_ATTEMPTS = 2
        private const val RETRY_BACKOFF_MS = 250L
        private const val RECONNECT_BASE_MS = 3_000L
        private const val RECONNECT_MAX_MS = 15_000L
        private const val AUTO_CONNECT_THROTTLE_MS = 8_000L
        private const val TX_WAKE_LOCK_TIMEOUT_MS = 30_000L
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
            put("bgColor", snapshot.bgColor)
            put("volumePct", snapshot.volumePct)
        }
        return wrap("song_meta", data)
    }

    fun coverChunk(songId: String, mime: String, index: Int, total: Int, chunk: String): String {
        val data = JSONObject().apply {
            put("songId", songId)
            put("mime", mime)
            put("index", index)
            put("total", total)
            put("chunk", chunk)
        }
        return wrap("cover_data", data)
    }

    fun lyricDataChunks(songId: String, lines: List<LyricLine>, maxFrameBytes: Int = 1_400): List<String> {
        if (lines.isEmpty()) return emptyList()
        val limited = lines.take(160)
        val batches = mutableListOf<List<LyricLine>>()
        var current = mutableListOf<LyricLine>()
        var estBytes = 120
        for (line in limited) {
            val itemBytes = 32 + line.text.toByteArray(StandardCharsets.UTF_8).size +
                (line.translation?.toByteArray(StandardCharsets.UTF_8)?.size ?: 0)
            if (current.isNotEmpty() && estBytes + itemBytes > maxFrameBytes) {
                batches.add(current)
                current = mutableListOf()
                estBytes = 120
            }
            current.add(line)
            estBytes += itemBytes
        }
        if (current.isNotEmpty()) {
            batches.add(current)
        }
        return batches.mapIndexed { index, batch ->
            val arr = JSONArray()
            for (line in batch) {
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
                put("index", index)
                put("total", batches.size)
                put("lines", arr)
            }
            wrap("lyric_data", data)
        }
    }

    fun playbackState(snapshot: NowPlayingSnapshot): String {
        val data = JSONObject().apply {
            put("songId", snapshot.songId)
            put("isPlaying", snapshot.isPlaying)
            put("positionMs", snapshot.positionMs)
            put("durationMs", snapshot.durationMs)
            put("isLiked", snapshot.isLiked)
            put("canLike", snapshot.canLike)
            put("volumePct", snapshot.volumePct)
        }
        return wrap("playback_state", data)
    }

    fun volumeResult(volumePct: Int): String {
        val data = JSONObject().apply {
            put("volumePct", volumePct)
        }
        return wrap("volume_result", data)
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
