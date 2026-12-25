package com.bandlyric.app.wear

import android.content.Context
import android.util.Log
import com.bandlyric.app.model.LyricLine
import com.bandlyric.app.model.NowPlayingSnapshot
import com.bandlyric.app.model.WearStatus
import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.Array as JavaArray
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

interface InterconnectBridge {
    fun init(context: Context): Boolean
    fun connect(launchApp: Boolean)
    fun sendRawJson(json: String)
    fun clearPendingQueue()
    fun setCommandListener(listener: (action: String, data: JSONObject) -> Unit)
    fun setStatusListener(listener: (WearStatus) -> Unit)
    fun currentStatus(): WearStatus
}

/**
 * Reflection-based Xiaomi Wear Interconnect bridge (xms-wearable-lib).
 *
 * Connection sequence (verified in community Mi Band 9 Pro apps such as mi-band9-gaodenav):
 *   Wearable.getNodeApi / getAuthApi / getMessageApi
 *     -> nodeApi.connectedNodes
 *     -> authApi.checkPermissions(nodeId, [Permission.DEVICE_MANAGER])
 *        -> requestPermission if not granted
 *     -> nodeApi.launchWearApp(nodeId, "/pages/index")  (when launchApp = true)
 *     -> messageApi.addListener(nodeId, listener)
 *     -> messageApi.sendMessage(nodeId, jsonBytes)
 *
 * Both APK and RPK MUST share the same package name (com.bandlyric.app) and signing certificate,
 * otherwise Mi Fitness throws SignatureVerifyFailedException ("fingerprint verify failed").
 */
class XiaomiInterconnectBridge : InterconnectBridge {

    private val sendExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "BandLyric-WearTX").apply { isDaemon = true }
    }
    private val sendQueue = java.util.concurrent.LinkedBlockingQueue<String>()
    private val queueDraining = java.util.concurrent.atomic.AtomicBoolean(false)

    private var appContext: Context? = null
    private var nodeApi: Any? = null
    private var authApi: Any? = null
    private var messageApi: Any? = null
    private var deviceManagerPermission: Any? = null

    @Volatile
    private var nodeId: String? = null

    @Volatile
    private var ready: Boolean = false

    @Volatile
    private var connecting: Boolean = false

    @Volatile
    private var stateText: String = "未初始化"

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
    private var registeredNodeId: String? = null

    // Strong reference so the dynamic proxy is never garbage-collected
    private var activeMessageListener: Any? = null

    private var commandListener: ((String, JSONObject) -> Unit)? = null
    private var statusListener: ((WearStatus) -> Unit)? = null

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
        sentCount = sentCount,
        okCount = okCount,
        rxCount = rxCount,
        lastRx = lastRx,
        lastError = lastError
    )

    @Synchronized
    override fun init(context: Context): Boolean {
        if (appContext == null) {
            appContext = context.applicationContext ?: context
        }
        val ctx = appContext ?: return false
        if (nodeApi != null && messageApi != null) {
            return true
        }
        return try {
            val wearableClass = Class.forName("com.xiaomi.xms.wearable.Wearable")
            nodeApi = callStaticOrInstance(wearableClass, "getNodeApi", ctx)
            authApi = callStaticOrInstance(wearableClass, "getAuthApi", ctx)
            messageApi = callStaticOrInstance(wearableClass, "getMessageApi", ctx)
            deviceManagerPermission = resolveDeviceManagerPermission()

            val ok = nodeApi != null && messageApi != null
            stateText = if (ok) "SDK 已就绪（待连接）" else "SDK 初始化不完整"
            lastError = if (ok) "" else "nodeApi=${nodeApi != null}, messageApi=${messageApi != null}"
            emitStatus()
            ok
        } catch (t: Throwable) {
            stateText = "未加载 xms-wearable-lib"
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
        val api = nodeApi
        if (api == null) {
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

        try {
            val method = findMethod(api.javaClass, "connectedNodes", 0)
                ?: findMethod(api.javaClass, "getConnectedNodes", 0)
                ?: run {
                    failConnect("找不到 connectedNodes API")
                    return
                }
            val task = method.invoke(api)
            attachTaskCallback(task) { result, error ->
                if (error != null) {
                    failConnect("connectedNodes 失败: ${shortError(error)}")
                    return@attachTaskCallback
                }
                val nodes = toList(result)
                if (nodes.isEmpty()) {
                    stateText = "未发现手环（请先在小米运动健康中连接手环）"
                    lastError = ""
                    connecting = false
                    emitStatus()
                    return@attachTaskCallback
                }
                val id = extractNodeId(nodes.first())
                if (id.isNullOrBlank()) {
                    failConnect("手环节点 ID 为空")
                    return@attachTaskCallback
                }
                nodeId = id
                stateText = "已发现手环，校验授权…"
                emitStatus()
                authorize(id, launchApp)
            }
        } catch (t: Throwable) {
            failConnect("查找节点异常: ${shortError(t)}")
        }
    }

    private fun authorize(id: String, launchApp: Boolean) {
        val api = authApi
        val perm = deviceManagerPermission
        if (api == null || perm == null) {
            openWearApp(id, launchApp)
            return
        }
        try {
            val permArray = JavaArray.newInstance(perm.javaClass, 1)
            JavaArray.set(permArray, 0, perm)
            val check = findMethod(api.javaClass, "checkPermissions", 2)
                ?: run {
                    openWearApp(id, launchApp)
                    return
                }
            val task = check.invoke(api, id, permArray)
            attachTaskCallback(task) { result, error ->
                if (error != null) {
                    if (isSignatureError(error)) {
                        failSignature("checkPermissions", error)
                        return@attachTaskCallback
                    }
                    Log.w(TAG, "checkPermissions failed, continuing: ${shortError(error)}")
                    openWearApp(id, launchApp)
                    return@attachTaskCallback
                }
                val granted = firstBoolean(result, defaultValue = true)
                if (granted) {
                    openWearApp(id, launchApp)
                } else {
                    requestPermission(api, id, perm, launchApp)
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "authorize exception, continuing: ${shortError(t)}")
            openWearApp(id, launchApp)
        }
    }

    private fun requestPermission(api: Any, id: String, perm: Any, launchApp: Boolean) {
        try {
            val req = findMethod(api.javaClass, "requestPermission", 2)
                ?: run {
                    openWearApp(id, launchApp)
                    return
                }
            val arg2: Any = if (req.isVarArgs) {
                val comp = req.parameterTypes[1].componentType ?: perm.javaClass
                val arr = JavaArray.newInstance(comp, 1)
                JavaArray.set(arr, 0, perm)
                arr
            } else {
                perm
            }
            val task = req.invoke(api, id, arg2)
            attachTaskCallback(task) { _, error ->
                if (error != null) {
                    lastError = "请求设备管理授权失败: ${shortError(error)}"
                    Log.w(TAG, lastError)
                } else {
                    stateText = "请在小米运动健康中允许授权"
                    emitStatus()
                }
                openWearApp(id, launchApp)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "requestPermission exception: ${shortError(t)}")
            openWearApp(id, launchApp)
        }
    }

    private fun openWearApp(id: String, launchApp: Boolean) {
        if (!launchApp) {
            registerListener(id)
            return
        }
        val api = nodeApi
        if (api == null) {
            registerListener(id)
            return
        }
        try {
            val launch = findMethod(api.javaClass, "launchWearApp", 2)
            if (launch == null) {
                registerListener(id)
                return
            }
            val task = launch.invoke(api, id, WEAR_ENTRY_ROUTE)
            attachTaskCallback(task) { _, error ->
                if (error != null) {
                    lastError = "拉起手环端失败（确认已安装同包名/同签名 rpk）: ${shortError(error)}"
                    Log.w(TAG, lastError)
                }
                registerListener(id)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "launchWearApp exception: ${shortError(t)}")
            registerListener(id)
        }
    }

    private fun registerListener(id: String) {
        val api = messageApi ?: run {
            failConnect("messageApi 为空")
            return
        }
        try {
            val add = findMethod(api.javaClass, "addListener", 2) { p ->
                p[0] == String::class.java && p[1].isInterface
            } ?: run {
                failConnect("找不到 addListener API")
                return
            }
            // Idempotent cleanup before re-registering (matches BandQQ pattern so callbacks never duplicate)
            if (registeredNodeId == id) {
                try {
                    findMethod(api.javaClass, "removeListener", 1) { p ->
                        p[0] == String::class.java
                    }?.invoke(api, id)
                } catch (_: Throwable) {
                }
                registeredNodeId = null
            }
            val listenerIface = add.parameterTypes[1]
            val listenerProxy = createMessageListenerProxy(listenerIface)
                ?: run {
                    failConnect("无法创建消息监听代理")
                    return
                }
            activeMessageListener = listenerProxy
            val task = add.invoke(api, id, listenerProxy)
            attachTaskCallback(task) { _, error ->
                if (error != null) {
                    val lower = error.toString().lowercase()
                    if (lower.contains("already registered") || lower.contains("you have registered") || lower.contains("已注册")) {
                        registeredNodeId = id
                        markReady()
                    } else if (isSignatureError(error)) {
                        failSignature("addListener", error)
                    } else {
                        failConnect("注册监听失败: ${shortError(error)}")
                    }
                    return@attachTaskCallback
                }
                registeredNodeId = id
                markReady()
            }
        } catch (t: Throwable) {
            failConnect("registerListener 异常: ${shortError(t)}")
        }
    }

    private fun markReady() {
        ready = true
        connecting = false
        stateText = "已连接手环"
        lastError = ""
        emitStatus()
        // Ask service to push fresh song metadata/cover/lyrics upon connection
        commandListener?.invoke("request_sync", JSONObject())
    }

    private fun failConnect(reason: String) {
        ready = false
        connecting = false
        stateText = "连接失败"
        lastError = reason
        Log.w(TAG, reason)
        emitStatus()
    }

    private fun failSignature(where: String, error: Throwable) {
        ready = false
        connecting = false
        stateText = "签名不一致（APK 与 RPK 需同一证书）"
        lastError = "[$where] ${shortError(error)}"
        Log.e(TAG, "$stateText $lastError", error)
        emitStatus()
    }

    override fun clearPendingQueue() {
        sendQueue.clear()
    }

    override fun sendRawJson(json: String) {
        if (messageApi == null || nodeId == null) return
        // Bound queue size to prevent flooding BLE/wearable daemon on rapid clicks
        if (sendQueue.size >= MAX_QUEUE_SIZE) {
            sendQueue.poll()
        }
        sendQueue.offer(json)
        if (queueDraining.compareAndSet(false, true)) {
            sendExecutor.execute { drainSendQueue() }
        }
    }

    private fun drainSendQueue() {
        try {
            while (true) {
                val json = sendQueue.poll() ?: break
                val api = messageApi ?: break
                val id = nodeId ?: break
                val bytes = json.toByteArray(StandardCharsets.UTF_8)
                if (bytes.size > MAX_SINGLE_MESSAGE_BYTES) {
                    Log.w(TAG, "Dropping oversized frame (${bytes.size} bytes)")
                    continue
                }
                val send = findMethod(api.javaClass, "sendMessage", 2) { p ->
                    p[0] == String::class.java &&
                        (p[1] == ByteArray::class.java || p[1] == String::class.java)
                }
                if (send == null) {
                    lastError = "找不到 sendMessage API"
                    emitStatus()
                    continue
                }
                val payload: Any = if (send.parameterTypes[1] == String::class.java) json else bytes
                sentCount++
                val latch = java.util.concurrent.CountDownLatch(1)
                try {
                    val task = send.invoke(api, id, payload)
                    attachTaskCallback(task) { _, error ->
                        try {
                            if (error != null) {
                                if (isSignatureError(error)) {
                                    failSignature("sendMessage", error)
                                    sendQueue.clear()
                                } else {
                                    lastError = "发送失败: ${shortError(error)}"
                                    Log.w(TAG, lastError)
                                    emitStatus()
                                }
                            } else {
                                okCount++
                                ready = true
                                stateText = "已连接手环"
                                emitStatus()
                            }
                        } finally {
                            latch.countDown()
                        }
                    }
                    latch.await(SEND_ACK_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
                } catch (t: Throwable) {
                    lastError = "sendMessage 异常: ${shortError(t)}"
                    Log.w(TAG, lastError, t)
                    emitStatus()
                }
                // Gentle pacing so Xiaomi Band 9 Pro BLE/Vela heap never spikes
                try {
                    Thread.sleep(SEND_PACE_MS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
        } finally {
            queueDraining.set(false)
            if (sendQueue.isNotEmpty() && queueDraining.compareAndSet(false, true)) {
                sendExecutor.execute { drainSendQueue() }
            }
        }
    }

    private fun createMessageListenerProxy(iface: Class<*>): Any? {
        if (!iface.isInterface) return null
        return try {
            Proxy.newProxyInstance(
                javaClass.classLoader,
                arrayOf(iface)
            ) { proxy, method, args ->
                when (method.name) {
                    "toString" -> "BandLyricMessageListener"
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args?.firstOrNull()
                    else -> {
                        try {
                            // CRITICAL: args[0] is nodeId (String) and args[1] is payload (ByteArray).
                            // Always prefer ByteArray first so nodeId is never mistaken for the message body!
                            val raw = args?.firstOrNull { it is ByteArray }
                                ?: args?.lastOrNull { it is String && it.trimStart().let { s -> s.startsWith("{") || s.startsWith("\"") } }
                            val text = when (raw) {
                                is ByteArray -> String(raw, StandardCharsets.UTF_8)
                                is String -> raw
                                else -> null
                            }
                            if (!text.isNullOrBlank()) {
                                handleIncomingMessage(text)
                            }
                        } catch (t: Throwable) {
                            lastError = "解析上行异常: ${shortError(t)}"
                            Log.w(TAG, "Handle band message failed", t)
                            emitStatus()
                        }
                        defaultPrimitiveValue(method.returnType)
                    }
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Create message listener proxy failed", t)
            null
        }
    }

    private fun handleIncomingMessage(rawJson: String) {
        Log.d(TAG, "RX: $rawJson")
        val trimmed = rawJson.trim()
        val obj = try {
            val first = JSONObject(trimmed)
            first
        } catch (_: Throwable) {
            // Unwrap possible double-encoded JSON string from Vela interconnect.send()
            try {
                val unwrapped = org.json.JSONTokener(trimmed).nextValue()
                when (unwrapped) {
                    is JSONObject -> unwrapped
                    is String -> JSONObject(unwrapped)
                    else -> return
                }
            } catch (t: Throwable) {
                lastError = "解析指令失败: ${trimmed.take(40)}"
                Log.w(TAG, "Failed to parse band message: $trimmed", t)
                emitStatus()
                return
            }
        }
        rxCount++
        if (obj.optString("type") == "command") {
            val data = obj.optJSONObject("data") ?: JSONObject()
            val action = data.optString("action", "")
            if (action.isNotBlank()) {
                lastRx = action
                emitStatus()
                commandListener?.invoke(action, data)
                return
            }
        }
        lastRx = obj.optString("type", "unknown").take(32)
        emitStatus()
    }

    private fun attachTaskCallback(task: Any?, callback: (Any?, Throwable?) -> Unit) {
        if (task == null) {
            callback(null, IllegalStateException("SDK returned null Task"))
            return
        }
        var attached = false
        try {
            val succ = findMethod(task.javaClass, "addOnSuccessListener", 1)
            if (succ != null) {
                val proxy = createTaskListenerProxy(succ.parameterTypes[0], callback, isFailure = false)
                if (proxy != null) {
                    succ.invoke(task, proxy)
                    attached = true
                }
            }
            val fail = findMethod(task.javaClass, "addOnFailureListener", 1)
            if (fail != null) {
                val proxy = createTaskListenerProxy(fail.parameterTypes[0], callback, isFailure = true)
                if (proxy != null) {
                    fail.invoke(task, proxy)
                    attached = true
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Attach Task listener failed: ${shortError(t)}")
        }
        if (!attached) {
            if (task is Collection<*> || task is Iterable<*> || task.javaClass.isArray) {
                callback(task, null)
            } else {
                callback(null, IllegalStateException("Unsupported Task type: ${task.javaClass.name}"))
            }
        }
    }

    private fun createTaskListenerProxy(
        iface: Class<*>,
        callback: (Any?, Throwable?) -> Unit,
        isFailure: Boolean
    ): Any? {
        if (!iface.isInterface) return null
        return Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(iface)
        ) { proxy, method, args ->
            when (method.name) {
                "toString" -> "BandLyricTaskListener"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                else -> {
                    val arg = args?.firstOrNull()
                    if (isFailure) {
                        val err = arg as? Throwable ?: IllegalStateException(arg.toString())
                        callback(null, err)
                    } else {
                        callback(arg, null)
                    }
                    defaultPrimitiveValue(method.returnType)
                }
            }
        }
    }

    private fun callStaticOrInstance(cls: Class<*>, name: String, ctx: Context): Any? {
        val m = cls.getMethod(name, Context::class.java)
        return if (java.lang.reflect.Modifier.isStatic(m.modifiers)) {
            m.invoke(null, ctx)
        } else {
            val instance = cls.getField("INSTANCE").get(null)
            m.invoke(instance, ctx)
        }
    }

    private fun resolveDeviceManagerPermission(): Any? = try {
        val p = Class.forName("com.xiaomi.xms.wearable.auth.Permission")
        p.getField("DEVICE_MANAGER").get(null)
    } catch (_: Throwable) {
        null
    }

    private fun findMethod(
        cls: Class<*>,
        name: String,
        argc: Int,
        predicate: ((Array<Class<*>>) -> Boolean)? = null
    ): Method? = cls.methods.firstOrNull { m ->
        m.name == name &&
            m.parameterTypes.size == argc &&
            (predicate == null || predicate(m.parameterTypes))
    }

    private fun toList(value: Any?): List<Any> = when (value) {
        null -> emptyList()
        is List<*> -> value.filterNotNull()
        is Collection<*> -> value.filterNotNull()
        else -> if (value.javaClass.isArray) {
            (0 until JavaArray.getLength(value)).mapNotNull { JavaArray.get(value, it) }
        } else {
            listOf(value)
        }
    }

    private fun extractNodeId(node: Any?): String? {
        if (node == null) return null
        return try {
            findMethod(node.javaClass, "getId", 0)?.invoke(node)?.toString()
        } catch (_: Throwable) {
            null
        } ?: try {
            node.javaClass.getField("id").get(node)?.toString()
        } catch (_: Throwable) {
            null
        }
    }

    private fun firstBoolean(result: Any?, defaultValue: Boolean): Boolean {
        if (result is Boolean) return result
        val first = when {
            result == null -> return defaultValue
            result.javaClass.isArray -> if (JavaArray.getLength(result) > 0) JavaArray.get(result, 0) else return defaultValue
            result is List<*> -> result.firstOrNull() ?: return defaultValue
            else -> return defaultValue
        }
        return first as? Boolean ?: defaultValue
    }

    private fun isSignatureError(t: Throwable): Boolean {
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

    private fun defaultPrimitiveValue(type: Class<*>?): Any? = when (type) {
        java.lang.Boolean.TYPE -> false
        java.lang.Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Byte.TYPE -> 0.toByte()
        java.lang.Short.TYPE -> 0.toShort()
        java.lang.Float.TYPE -> 0f
        java.lang.Double.TYPE -> 0.0
        java.lang.Character.TYPE -> '\u0000'
        else -> null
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
