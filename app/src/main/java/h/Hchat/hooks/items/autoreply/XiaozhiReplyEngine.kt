package h.Hchat.hooks.items.autoreply

import android.content.Context
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.api.message.WeChatMessageObserveApi
import h.Hchat.hooks.items.script.ScriptPluginRuntime
import h.Hchat.utils.HLog
import me.yun.silk.AacCodec
import me.yun.silk.SilkCodec
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.security.MessageDigest
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.regex.Pattern
import kotlin.random.Random


private const val TAG = "[Hchat:AutoReply]"
private const val XIAOZHI_VOICE_STOP_GRACE_MS = 800L
private const val XIAOZHI_WAKE_TEXT_MAX_LENGTH = 10
private const val XIAOZHI_SOCKET_IDLE_MS = 90_000L
private const val XIAOZHI_INPUT_SAMPLE_RATE = 16000
private const val XIAOZHI_INPUT_CHANNELS = 1
private const val XIAOZHI_INPUT_FRAME_DURATION_MS = 60
private const val XIAOZHI_OPUS_PCM_SAMPLE_RATE = 48000
private const val XIAOZHI_SILK_SAMPLE_RATE = 24000
private const val XIAOZHI_MAX_VOICE_SEGMENTS_BEFORE_MERGE = 3
private const val XIAOZHI_MCP_SESSION_TTL_MS = 10 * 60 * 1000L
private const val XIAOZHI_MCP_RECONNECT_MS = 30_000L

internal data class XiaozhiReply(
    val text: String = "",
    val voicePath: String = "",
    val voiceBytes: Long = 0L,
    val durationMs: Int = 0,
    val voiceSegments: List<XiaozhiVoiceSegment> = emptyList(),
    val mergeVoiceSegments: Boolean = false,
    val mergedSegmentCount: Int = 0
)

/** 小智回复编排：会话、MCP、语音分段与回复结果。 */
internal object XiaozhiReplyEngine {
    private val httpClient = OkHttpClient.Builder()
        .pingInterval(30, TimeUnit.SECONDS)
        .build()
    private val scheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "Hchat-Xiaozhi-Timer").apply { isDaemon = true }
    }
    private val xiaozhiSessions = ConcurrentHashMap<String, String>()
    private val xiaozhiSockets = ConcurrentHashMap<String, XiaozhiSocketSession>()
    private val xiaozhiMcpBridgeRef = AtomicReference<XiaozhiMcpBridge?>()
    private val xiaozhiMcpToolCallTimes = ConcurrentHashMap<String, Long>()

    fun clear() {
        xiaozhiSessions.clear()
        xiaozhiSockets.values.forEach { it.close("context cleared") }
        xiaozhiSockets.clear()
        xiaozhiMcpBridgeRef.getAndSet(null)?.close("context cleared")
    }

fun reply(
    context: Context,
    talker: String,
    question: String,
    forceVoice: Boolean = false
): XiaozhiReply {
    val config = AutoReplySettings(context).xiaozhiConfig()
    val collectVoice = forceVoice
    val serveUrl = config.serveUrl.trim()
    if (serveUrl.isBlank()) {
        showToast(context, "请先配置小智 WebSocket 地址")
        return XiaozhiReply()
    }
    val requestStartAt = System.currentTimeMillis()
    val sessionKey = XiaozhiSessionKeys.sessionKey(config, talker)
    val sessionId = xiaozhiSessionId(sessionKey, talker)
    val actualQuestion = xiaozhiToolAwareQuestion(question, config)
    val mergeVoiceSegments = shouldMergeXiaozhiVoiceSegments(question, config)
    val mcpEnabledForRequest = config.mcpBridgeEnabled
    val mcpBridgeForRequest = if (mcpEnabledForRequest) {
        ensureXiaozhiMcpBridge(config, sessionId, talker)?.also {
            it.waitReady(config.mcpReadySeconds.coerceIn(1, 30) * 1000L)
        }
    } else {
        null
    }
    val answerRef = AtomicReference("")
    val answerBuilder = StringBuilder()
    val audioFrames = mutableListOf<ByteArray>()
    val audioSegments = mutableListOf<List<ByteArray>>()
    val latch = CountDownLatch(1)
    val socketSessionRef = AtomicReference<XiaozhiSocketSession?>()
    val finished = AtomicBoolean(false)
    val receivingAudio = AtomicBoolean(false)
    val ttsStarted = AtomicBoolean(false)
    val fallbackRef = AtomicReference<ScheduledFuture<*>?>()
    val voiceStopRef = AtomicReference<ScheduledFuture<*>?>()
    val requestRef = AtomicReference<XiaozhiSocketRequest?>()
    val textCompletedEarly = AtomicBoolean(false)
    var sampleRate = 24000
    var channels = 1
    var frameDurationMs = 60
    fun audioBytes(): Long {
        val current = synchronized(audioFrames) { audioFrames.sumOf { it.size.toLong() } }
        val segments = synchronized(audioSegments) { audioSegments.flatten().sumOf { it.size.toLong() } }
        return current + segments
    }
    fun appendAudio(bytes: ByteArray) {
        if (!collectVoice || bytes.isEmpty()) return
        synchronized(audioFrames) {
            audioFrames += bytes
        }
    }
    fun flushAudioSegment() {
        if (!collectVoice) return
        synchronized(audioFrames) {
            if (audioFrames.isEmpty()) return
            synchronized(audioSegments) {
                audioSegments += audioFrames.toList()
            }
            audioFrames.clear()
        }
    }
    fun currentAudioSegments(): List<List<ByteArray>> {
        flushAudioSegment()
        return synchronized(audioSegments) { audioSegments.toList() }
    }
    fun finish(closeSocket: Boolean = false, completeSocket: Boolean = true) {
        if (finished.compareAndSet(false, true)) {
            fallbackRef.getAndSet(null)?.cancel(false)
            voiceStopRef.getAndSet(null)?.cancel(false)
            latch.countDown()
            val request = requestRef.get()
            if (closeSocket) {
                socketSessionRef.get()?.close("reply failed")
            } else if (completeSocket && request != null) {
                socketSessionRef.get()?.complete(request)
            } else {
                socketSessionRef.get()?.touch()
            }
        }
    }
    lateinit var socketRequest: XiaozhiSocketRequest
    fun applyAudioParams(audio: JSONObject?) {
        audio?.let {
            sampleRate = it.optInt("sample_rate", sampleRate).coerceAtLeast(8000)
            channels = it.optInt("channels", channels).coerceAtLeast(1)
            frameDurationMs = it.optInt("frame_duration", frameDurationMs).coerceAtLeast(20)
        }
    }
    socketRequest = XiaozhiSocketRequest(
        onReady = { webSocket, audio ->
            mcpBridgeForRequest?.touch()
            applyAudioParams(audio)
            sendXiaozhiQuestionInput(
                context,
                webSocket,
                sessionId,
                actualQuestion,
                config,
                ttsStarted,
                finished,
                fallbackRef
            )
        },
        onText = { webSocket, obj ->
            mcpBridgeForRequest?.touch()
            if (obj.optString("type") == "alert") {
                finish(closeSocket = true)
            } else {
                when (obj.optString("type")) {
                    "mcp" -> {
                        val payload = obj.optJSONObject("payload")
                        val bridge = xiaozhiMcpBridgeRef.get()
                        val responsePayload = bridge?.handleMcpPayload(payload, "main-ws")
                        if (responsePayload != null) {
                            val replySessionId = obj.optString("session_id").ifBlank { sessionId }
                            webSocket.send(JSONObject().apply {
                                put("session_id", replySessionId)
                                put("type", "mcp")
                                put("payload", responsePayload)
                            }.toString())
                        }
                    }
                    "tts" -> {
                        val state = obj.optString("state")
                        when (state) {
                            "start" -> {
                                ttsStarted.set(true)
                                fallbackRef.getAndSet(null)?.cancel(false)
                                voiceStopRef.getAndSet(null)?.cancel(false)
                                receivingAudio.set(true)
                            }
                            "sentence_start" -> {
                                ttsStarted.set(true)
                                fallbackRef.getAndSet(null)?.cancel(false)
                                voiceStopRef.getAndSet(null)?.cancel(false)
                                flushAudioSegment()
                                obj.optString("text").cleanAiText().takeIf { it.isNotBlank() }?.let {
                                    synchronized(answerBuilder) {
                                        if (answerBuilder.isNotEmpty()) answerBuilder.append('\n')
                                        answerBuilder.append(it)
                                        answerRef.set(answerBuilder.toString())
                                    }
                                    if (!collectVoice) {
                                        textCompletedEarly.set(true)
                                        finish(completeSocket = false)
                                        scheduler.schedule({
                                            if (textCompletedEarly.get()) {
                                                socketSessionRef.get()?.complete(socketRequest)
                                            }
                                        }, 10, TimeUnit.SECONDS)
                                    }
                                }
                            }
                            "sentence_end" -> {
                                flushAudioSegment()
                            }
                            "stop" -> {
                                receivingAudio.set(false)
                                flushAudioSegment()
                                if (collectVoice) {
                                    voiceStopRef.getAndSet(null)?.cancel(false)
                                    voiceStopRef.set(scheduler.schedule({
                                        finish()
                                    }, XIAOZHI_VOICE_STOP_GRACE_MS, TimeUnit.MILLISECONDS))
                                } else {
                                    if (textCompletedEarly.get() && finished.get()) {
                                        socketSessionRef.get()?.complete(socketRequest)
                                    } else {
                                        finish()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        onBytes = { bytes ->
            mcpBridgeForRequest?.touch()
            if (receivingAudio.get()) appendAudio(bytes.toByteArray())
        },
        onFailure = { t, response ->
            val responseText = response?.let { " code=${it.code} msg=${it.message}" }.orEmpty()
            HLog.e("$TAG 小智AI WebSocket 失败: ${t.javaClass.simpleName} ${t.message}$responseText", t)
            finish(closeSocket = true)
        },
        onClosed = {
            if (!finished.get()) finish(closeSocket = true)
        },
        onCancel = {
            finish()
        }
    )
    requestRef.set(socketRequest)
    return runCatching {
        val socketSession = xiaozhiSocketSession(context, sessionKey, serveUrl, config, mcpEnabledForRequest)
        socketSessionRef.set(socketSession)
        socketSession.submit(socketRequest)
        if (!latch.await(60, TimeUnit.SECONDS)) {
            finish(closeSocket = true)
        }
        if (!textCompletedEarly.get()) {
            socketSession.complete(socketRequest)
        }
        val rawSegments = if (collectVoice) currentAudioSegments() else emptyList()
        var segmentConvertFailed = false
        val voiceSegments = rawSegments.mapNotNull { frames ->
            val file = writeXiaozhiVoiceFile(context, frames, sampleRate, channels, frameDurationMs)
            if (file == null) {
                segmentConvertFailed = true
                null
            } else {
                XiaozhiVoiceSegment(file, frames.size * frameDurationMs)
            }
        }
        val fallbackFrames = rawSegments.flatten()
        val mergeBySegmentCount = voiceSegments.size >= XIAOZHI_MAX_VOICE_SEGMENTS_BEFORE_MERGE
        val finalMergeVoiceSegments = mergeVoiceSegments || mergeBySegmentCount || segmentConvertFailed
        val file = if (collectVoice && (finalMergeVoiceSegments || voiceSegments.isEmpty() || segmentConvertFailed) && fallbackFrames.isNotEmpty()) {
            if (segmentConvertFailed) voiceSegments.forEach { segment -> runCatching { segment.file.delete() } }
            writeXiaozhiVoiceFile(context, fallbackFrames, sampleRate, channels, frameDurationMs)
        } else {
            null
        }
        if (finalMergeVoiceSegments && file != null) {
            voiceSegments.forEach { segment -> runCatching { segment.file.delete() } }
        }
        val durationMs = fallbackFrames.size * frameDurationMs
        maybeFallbackKugouTool(config, talker, question, requestStartAt)
        XiaozhiReply(
            text = answerRef.get(),
            voicePath = file?.takeIf { it.isFile && it.length() > 0L }?.absolutePath.orEmpty(),
            voiceBytes = file?.length() ?: audioBytes(),
            durationMs = durationMs,
            voiceSegments = if (segmentConvertFailed || finalMergeVoiceSegments) emptyList() else voiceSegments,
            mergeVoiceSegments = finalMergeVoiceSegments,
            mergedSegmentCount = if (finalMergeVoiceSegments) voiceSegments.size else 0
        )
    }.getOrElse {
        HLog.e("$TAG 小智AI 请求失败: ${it.message}", it)
        XiaozhiReply()
    }
}

private fun xiaozhiSessionId(sessionKey: String, talker: String): String {
    return xiaozhiSessions.getOrPut(sessionKey) { XiaozhiSessionKeys.newSessionId(talker) }
}

private fun xiaozhiSocketSession(
    context: Context,
    sessionKey: String,
    serveUrl: String,
    config: AutoReplyXiaozhiConfig,
    mcpEnabledForRequest: Boolean
): XiaozhiSocketSession {
    val signature = XiaozhiSessionKeys.socketSignature(config, mcpEnabledForRequest)
    while (true) {
        val current = xiaozhiSockets[sessionKey]
        if (current != null && !current.isClosed() && !current.isBusy() && current.signature == signature) {
            current.touch()
            return current
        }
        val request = Request.Builder()
            .url(serveUrl)
            .addHeader("Authorization", "Bearer test-token")
            .addHeader("Device-Id", XiaozhiDeviceIdentity.mac(context))
            .addHeader("Client-Id", XiaozhiDeviceIdentity.uuid(context))
            .addHeader("Protocol-Version", "1")
            .build()
        val next = XiaozhiSocketSession(
            sessionKey,
            signature,
            config,
            mcpEnabledForRequest,
            httpClient,
            scheduler,
            XIAOZHI_SOCKET_IDLE_MS,
            XiaozhiPayloads.hello(config, mcpEnabledForRequest)
        ) { closedSession -> xiaozhiSockets.remove(sessionKey, closedSession) }
        val installed = if (current == null) {
            xiaozhiSockets.putIfAbsent(sessionKey, next) == null
        } else {
            xiaozhiSockets.replace(sessionKey, current, next)
        }
        if (installed) {
            current?.close("replaced")
            next.connect(request)
            return next
        }
    }
}

private fun sendXiaozhiQuestionInput(
    context: Context,
    webSocket: WebSocket,
    sessionId: String,
    question: String,
    config: AutoReplyXiaozhiConfig,
    ttsStarted: AtomicBoolean,
    finished: AtomicBoolean,
    fallbackRef: AtomicReference<ScheduledFuture<*>?>
) {
    fallbackRef.getAndSet(null)?.cancel(false)
    if (finished.get() || ttsStarted.get()) return
    if (question.length <= XIAOZHI_WAKE_TEXT_MAX_LENGTH) {
        webSocket.send(XiaozhiPayloads.detect(sessionId, question, config).toString())
        return
    }
    val future = scheduler.schedule({
        if (finished.get() || ttsStarted.get()) return@schedule
        val frames = XiaozhiAudioSynthesizer.synthesizeQuestionOpusFrames(context, question)
        if (frames.isEmpty()) {
            HLog.e("$TAG 小智AI长文本输入音频为空: questionLen=${question.length}")
            return@schedule
        }
        webSocket.send(XiaozhiPayloads.listenState(sessionId, "start", config).toString())
        frames.forEach { frame -> webSocket.send(ByteString.of(*frame)) }
        webSocket.send(XiaozhiPayloads.listenState(sessionId, "stop", config).toString())
    }, 0L, TimeUnit.MILLISECONDS)
    fallbackRef.set(future)
}

private fun maybeFallbackKugouTool(
    config: AutoReplyXiaozhiConfig,
    talker: String,
    question: String,
    requestStartAt: Long
) {
    if (!config.mcpKugouEnabled || config.mcpKugouPluginId.trim().isBlank()) return
    val functionName = xiaozhiKugouFunctionName(config)
    val keyword = extractMusicKeyword(question)
    if (keyword.isBlank()) return
    val lastCallAt = xiaozhiMcpToolCallTimes[talker] ?: 0L
    if (lastCallAt >= requestStartAt) return
    ScriptPluginRuntime.callPluginFunction(
        config.mcpKugouPluginId.trim(),
        functionName,
        talker,
        keyword
    )
}

private fun xiaozhiKugouFunctionName(config: AutoReplyXiaozhiConfig): String =
    config.mcpKugouFunctionName.trim().ifBlank { AutoReplySettings.DEFAULT_XIAOZHI_MCP_KUGOU_FUNCTION }

private fun xiaozhiToolAwareQuestion(question: String, config: AutoReplyXiaozhiConfig): String {
    val keyword = extractMusicKeyword(question)
    if (keyword.isBlank() || (!config.musicMcpEnabled && !config.mcpKugouEnabled)) return question
    val tools = buildList {
        if (config.musicMcpEnabled) add("官方 Music MCP")
        if (config.mcpKugouEnabled && config.mcpKugouPluginId.trim().isNotBlank()) add("Hchat 点歌工具")
    }.joinToString(" 或 ")
    if (tools.isBlank()) return question
    return "用户想听歌，关键词是「$keyword」。请优先调用${tools}播放或发送音乐卡片；不要先说你不能播放、没有找到或需要用户自己打开播放器。原始请求：$question"
}

private fun shouldMergeXiaozhiVoiceSegments(question: String, config: AutoReplyXiaozhiConfig): Boolean {
    return config.musicMcpEnabled && isOfficialXiaozhiSkillQuestion(question)
}

private fun isOfficialXiaozhiSkillQuestion(text: String): Boolean {
    val raw = text.trim()
    if (raw.isBlank()) return false
    if (extractMusicKeyword(raw).isNotBlank()) return true
    val skillKeywords = listOf(
        "笑话", "段子", "讲个笑话", "讲笑话",
        "新闻", "资讯", "热点", "头条",
        "天气", "气温", "下雨", "下雪", "空气质量",
        "知识库", "知识", "资料", "百科", "查询", "查一下", "搜索"
    )
    return skillKeywords.any { raw.contains(it) }
}

private fun extractMusicKeyword(text: String): String {
    val raw = text.trim()
    if (raw.isBlank()) return ""
    val musicIntent = listOf("点歌", "放首", "放一首", "播放", "听歌", "听首", "来首", "来一首", "音乐")
        .any { raw.contains(it) }
    if (!musicIntent) return ""
    var value = raw
        .replace("帮我", "")
        .replace("给我", "")
        .replace("一下", "")
        .replace("吧", "")
        .replace("可以", "")
        .trim()
    val prefixes = listOf("点歌", "放一首", "放首", "播放一下", "播放", "听一首", "听首", "听歌", "来一首", "来首")
    prefixes.forEach { prefix ->
        if (value.startsWith(prefix)) value = value.removePrefix(prefix).trim()
    }
    val suffixes = listOf("这首歌", "这首", "音乐", "歌曲", "歌")
    suffixes.forEach { suffix ->
        if (value.endsWith(suffix) && value.length > suffix.length) value = value.removeSuffix(suffix).trim()
    }
    return value.take(80)
}

private fun writeXiaozhiVoiceFile(
    context: Context,
    frames: List<ByteArray>,
    sampleRate: Int,
    channels: Int,
    frameDurationMs: Int
): File? {
    return runCatching {
        val dir = File(context.cacheDir, "hchat_xiaozhi_voice").apply { mkdirs() }
        val oggFile = File.createTempFile("xiaozhi_", ".ogg", dir)
        val pcmFile = File.createTempFile("xiaozhi_", ".pcm", dir)
        val silkFile = File.createTempFile("xiaozhi_", ".silk", dir)
        val oggData = XiaozhiOggWriter.build(frames, sampleRate, channels, frameDurationMs)
        oggFile.writeBytes(oggData)
        val decodeResult = AacCodec.decodeAacFile(oggFile.absolutePath, pcmFile.absolutePath, null)
        if (decodeResult != 0 || !pcmFile.isFile || pcmFile.length() <= 0L) {
            HLog.e("$TAG 小智语音解码失败: code=$decodeResult oggLen=${oggFile.length()}")
            runCatching { pcmFile.delete() }
            runCatching { silkFile.delete() }
            return@runCatching null
        }
        val convertResult = SilkCodec().pcmToSilk(
            pcmFile.absolutePath,
            silkFile.absolutePath,
            XIAOZHI_SILK_SAMPLE_RATE,
            XIAOZHI_OPUS_PCM_SAMPLE_RATE,
            1
        )
        runCatching { oggFile.delete() }
        runCatching { pcmFile.delete() }
        if (convertResult == 0 && silkFile.isFile && silkFile.length() > 0L) {
            silkFile
        } else {
            HLog.e("$TAG 小智语音转Silk失败: code=$convertResult silkLen=${silkFile.length()}")
            runCatching { silkFile.delete() }
            null
        }
    }.getOrElse {
        HLog.e("$TAG 生成小智语音文件失败: ${it.message}", it)
        null
    }
}

private fun ensureXiaozhiMcpBridge(config: AutoReplyXiaozhiConfig, sessionId: String, target: String): XiaozhiMcpBridge? {
    val endpoint = config.mcpEndpointUrl.trim()
    if (!config.mcpBridgeEnabled) {
        xiaozhiMcpBridgeRef.getAndSet(null)?.close("disabled")
        return null
    }
    val current = xiaozhiMcpBridgeRef.get()
    val kugouEnabled = config.mcpKugouEnabled
    val kugouPluginId = config.mcpKugouPluginId.trim()
    val kugouFunctionName = xiaozhiKugouFunctionName(config)
    val idleCloseMs = config.mcpIdleSeconds.coerceIn(10, 600) * 1000L
    if (current != null &&
        !current.isClosed() &&
        current.endpoint == endpoint &&
        current.kugouEnabled == kugouEnabled &&
        current.kugouPluginId == kugouPluginId &&
        current.kugouFunctionName == kugouFunctionName &&
        current.idleCloseMs == idleCloseMs
    ) {
        current.target.set(target)
        current.registerSession(sessionId, target)
        return current
    }
    current?.close("endpoint changed")
    val bridge = XiaozhiMcpBridge(
        endpoint, target, kugouEnabled, kugouPluginId, kugouFunctionName, idleCloseMs,
        httpClient, xiaozhiMcpToolCallTimes, ::sendText
    ) { expired -> xiaozhiMcpBridgeRef.compareAndSet(expired, null) }
    bridge.registerSession(sessionId, target)
    if (xiaozhiMcpBridgeRef.compareAndSet(current, bridge)) {
        bridge.connect()
        return bridge
    } else {
        bridge.close("replaced")
        return xiaozhiMcpBridgeRef.get()
    }
}
}
