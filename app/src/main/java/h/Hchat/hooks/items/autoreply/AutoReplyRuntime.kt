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

object AutoReplyRuntime {
    private const val TAG = "[Hchat:AutoReply]"
    private const val AT_ALL_WXID = "notify@all"
    private const val XIAOZHI_INPUT_SAMPLE_RATE = 16000
    private const val XIAOZHI_INPUT_CHANNELS = 1
    private const val XIAOZHI_INPUT_FRAME_DURATION_MS = 60
    private const val XIAOZHI_WAKE_TEXT_MAX_LENGTH = 10
    private const val XIAOZHI_VOICE_STOP_GRACE_MS = 800L
    private const val XIAOZHI_SOCKET_IDLE_MS = 90_000L
    private const val XIAOZHI_OPUS_PCM_SAMPLE_RATE = 48000
    private const val XIAOZHI_SILK_SAMPLE_RATE = 24000
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "Hchat-AutoReply").apply { isDaemon = true }
    }
    private val scheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "Hchat-AutoReply-Timer").apply { isDaemon = true }
    }
    private val httpClient = OkHttpClient.Builder()
        .pingInterval(30, TimeUnit.SECONDS)
        .build()
    private val replyCounts = ConcurrentHashMap<String, Int>()
    private val lastReplyTimes = ConcurrentHashMap<String, Long>()
    private val aiHistories = ConcurrentHashMap<String, MutableList<AiMessage>>()
    private const val XIAOZHI_MCP_SESSION_TTL_MS = 10 * 60 * 1000L
    private const val XIAOZHI_MCP_RECONNECT_MS = 30_000L
    private const val XIAOZHI_MAX_VOICE_SEGMENTS_BEFORE_MERGE = 3
    fun clearAiHistories() {
        aiHistories.clear()
        XiaozhiReplyEngine.clear()
    }

    fun xiaozhiDeviceUuid(context: Context): String = XiaozhiDeviceIdentity.uuid(context)

    fun xiaozhiDeviceMac(context: Context): String = XiaozhiDeviceIdentity.mac(context)

    fun bindXiaozhiDevice(context: Context, config: AutoReplyXiaozhiConfig): String =
        XiaozhiDeviceIdentity.bind(context, config, httpClient)

    fun fetchAiModels(apiBaseUrl: String, apiKey: String): List<String> {
        val urls = AutoReplyAiProtocol.candidateModelUrls(apiBaseUrl)
        for (url in urls) {
            val models = runCatching {
                val request = Request.Builder()
                    .url(url)
                    .addHeader("Content-Type", "application/json")
                    .apply {
                        if (apiKey.isNotBlank()) addHeader("Authorization", "Bearer $apiKey")
                    }
                    .get()
                    .build()
                httpClient.newCall(request).execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    if (!response.isSuccessful || text.isBlank()) return@use emptyList<String>()
                    AutoReplyAiProtocol.parseModelList(text)
                }
            }.getOrElse {
                HLog.e("$TAG 拉取模型列表失败: ${it.message}", it)
                emptyList()
            }
            if (models.isNotEmpty()) return models
        }
        return emptyList()
    }

    fun testAiConnectivity(config: AutoReplyAiConfig): String {
        if (config.apiKey.isBlank() || config.apiBaseUrl.isBlank() || config.model.isBlank()) {
            return "请先填写 API Key、API 地址和模型"
        }
        val history = listOf(
            AiMessage("system", config.systemPrompt.ifBlank { AutoReplySettings.DEFAULT_AI_SYSTEM_PROMPT }),
            AiMessage("user", "请只回复 OK")
        )
        val nonStreamOk = AutoReplyAiClient.callOnce(httpClient, config.copy(stream = false), history).orEmpty().isNotBlank()
        val streamOk = AutoReplyAiClient.callStream(httpClient, config.copy(stream = true), history).orEmpty().isNotBlank()
        return when {
            nonStreamOk && streamOk -> "流式、非流式都可用"
            nonStreamOk -> "非流式可用，流式不可用"
            streamOk -> "流式可用，非流式不可用"
            else -> "流式、非流式都不可用"
        }
    }

    fun handleMessage(context: Context, message: WeChatMessageObserveApi.ObservedMessage) {
        val settings = AutoReplySettings(context)
        if (!settings.isEnabled()) return
        if (AutoReplyRuleMatcher.shouldSkipMessage(message)) return
        val talker = message.talker.ifBlank { message.getTalker() }
        if (settings.shouldExcludeTalker(talker)) return
        executor.execute {
            runCatching {
                handleFriendAccepted(context, settings, message)
                handleAutoReply(context, settings, message)
            }.onFailure {
                HLog.e("$TAG 处理消息失败: ${it.message}", it)
            }
        }
    }

    fun handleNewFriend(context: Context, wxid: String, ticket: String, scene: Int) {
        val settings = AutoReplySettings(context)
        if (!settings.getBoolean(AutoReplySettings.KEY_AUTO_ACCEPT_ENABLE, false)) return
        executor.execute {
            runCatching {
                val verifyWxid = h.Hchat.hooks.items.script.ScriptNewFriendHook.resolveVerifyUsername(wxid, ticket, scene)
                WeChatApis.contact().verifyUser()?.verifyUser(verifyWxid, ticket, scene)
                modifyLabelIfNeeded(
                    wxid,
                    settings.getBoolean(AutoReplySettings.KEY_AUTO_ACCEPT_TAG_ENABLE, false),
                    settings.getString(AutoReplySettings.KEY_AUTO_ACCEPT_TAG_NAME, "")
                )
                applyFriendLabels(settings, wxid, autoAcceptAutomationKeys)
                applyFriendRemark(settings, wxid, autoAcceptAutomationKeys)
                val delay = settings.getLong(AutoReplySettings.KEY_AUTO_ACCEPT_DELAY_MS, 2000L).coerceAtLeast(0L)
                executeSteps(context, wxid, settings.autoAcceptSteps(), MessageContext(talker = wxid, sender = wxid), delay)
            }.onFailure {
                HLog.e("$TAG 好友申请处理失败: ${it.message}", it)
            }
        }
    }

    private fun handleFriendAccepted(
        context: Context,
        settings: AutoReplySettings,
        message: WeChatMessageObserveApi.ObservedMessage
    ) {
        if (!settings.getBoolean(AutoReplySettings.KEY_GREET_ACCEPTED_ENABLE, false)) return
        val talker = message.talker.ifBlank { message.getTalker() }
        val content = plainContent(message).trim()
        if (talker.isBlank() || message.group || talker.endsWith("@chatroom")) return
        if (content != AutoReplySettings.FRIEND_ACCEPTED_KEYWORD) return
        modifyLabelIfNeeded(
            talker,
            settings.getBoolean(AutoReplySettings.KEY_GREET_ACCEPTED_TAG_ENABLE, false),
            settings.getString(AutoReplySettings.KEY_GREET_ACCEPTED_TAG_NAME, "")
        )
        applyFriendLabels(settings, talker, greetAcceptedAutomationKeys)
        applyFriendRemark(settings, talker, greetAcceptedAutomationKeys)
        val delay = settings.getLong(AutoReplySettings.KEY_GREET_ACCEPTED_DELAY_MS, 2000L).coerceAtLeast(0L)
        executeSteps(context, talker, settings.greetAcceptedSteps(), MessageContext(talker = talker, sender = talker, content = content), delay)
    }

    private fun handleAutoReply(
        context: Context,
        settings: AutoReplySettings,
        message: WeChatMessageObserveApi.ObservedMessage
    ) {
        val talker = message.talker.ifBlank { message.getTalker() }
        if (talker.isBlank()) return
        val group = message.group || message.isGroupChat() || talker.endsWith("@chatroom") || talker.endsWith("@im.chatroom")
        val sender = resolveSender(message, talker, group)
        val content = plainContent(message)
        val isPat = message.isPat()
        val isText = message.isText()
        if (message.isSystem() && !isPat) return
        if (isText && content.isBlank() && !isPat) return

        val ctx = MessageContext(
            talker = talker,
            sender = sender,
            content = content,
            msgId = message.getMsgId(),
            group = group,
            atMe = message.isAtMe(),
            atAll = message.isNotifyAll(),
            patMe = isPat && message.getPatMsg()?.pattedUser == WeChatApis.contact().account()?.selfWxId()
        )
        for (rule in settings.rules()) {
            if (!rule.enabled || rule.steps.isEmpty()) continue
            if (!inTimeRange(rule.startTime, rule.endTime)) continue
            if (!AutoReplyRuleMatcher.targetMatches(rule, ctx, message)) continue
            if (!AutoReplyRuleMatcher.triggerMatches(rule, ctx, isPat)) continue
            if (!AutoReplyRuleMatcher.keywordMatches(rule, content, isText, isPat)) continue
            if (isReplyCoolingDown(rule, ctx.talker)) continue
            if (!countAndCheck(rule, ctx)) continue
            if (executeSteps(context, talker, rule.steps, ctx, 0L, rule.replyAsQuote)) {
                markReplyCooldown(rule, ctx.talker)
            }
        }
    }

    private fun executeSteps(
        context: Context,
        target: String,
        steps: List<AutoReplyStep>,
        message: MessageContext,
        initialDelayMs: Long = 0L,
        replyAsQuote: Boolean = false
    ): Boolean {
        if (steps.isEmpty()) return false
        if (initialDelayMs > 0) sleep(initialDelayMs)
        var sent = false
        for ((index, step) in steps.withIndex()) {
            val delay = step.delayMs + if (step.randomDelay) Random.nextLong(0L, 2001L) else 0L
            if (delay > 0) sleep(delay)
            sent = sendStep(context, target, step, message, replyAsQuote) || sent
            if (index < steps.lastIndex && step.delayMs <= 0L) sleep(300L)
        }
        return sent
    }

    private fun sendStep(
        context: Context,
        target: String,
        step: AutoReplyStep,
        message: MessageContext,
        replyAsQuote: Boolean
    ): Boolean {
        val content = format(step.content, message)
        val messageApi = WeChatApis.message().sender()
        val mediaApi = WeChatApis.media()
        return runCatching {
            when (step.mode) {
                AutoReplySettings.REPLY_TEXT -> {
                    val parts = splitReplies(content)
                    var sent = false
                    parts.forEachIndexed { index, text ->
                        val currentSent = if (replyAsQuote && message.msgId > 0 && !text.contains("[AtWx=")) {
                            messageApi?.sendQuote(target, message.msgId, text) == true
                        } else {
                            sendText(target, text)
                        }
                        sent = currentSent || sent
                        if (index < parts.lastIndex) sleep(300L)
                    }
                    sent
                }
                AutoReplySettings.REPLY_IMAGE -> sendPaths(content) { mediaApi?.sendImage(target, it) == true }
                AutoReplySettings.REPLY_VOICE -> sendPaths(content) { mediaApi?.sendVoice(target, it) == true }
                AutoReplySettings.REPLY_VOICE_RANDOM_FOLDER -> {
                    val file = randomAudioFile(content) ?: return@runCatching false
                    mediaApi?.sendVoice(target, file) == true
                }
                AutoReplySettings.REPLY_EMOJI -> sendPaths(content) { mediaApi?.sendEmoji(target, it) == true }
                AutoReplySettings.REPLY_VIDEO -> sendPaths(content) { mediaApi?.videos()?.send(target, it) == true }
                AutoReplySettings.REPLY_FILE -> sendPaths(content) { path ->
                    mediaApi?.sendFile(target, path, File(path).name) == true
                }
                AutoReplySettings.REPLY_FAVORITE -> sendFavorites(content) {
                    mediaApi?.favorites()?.send(target, it) == true
                }
                AutoReplySettings.REPLY_CARD -> splitMulti(content).any { messageApi?.sendShareCard(target, it) == true }
                AutoReplySettings.REPLY_INVITE_GROUP -> {
                    val member = if (message.group) message.sender else target
                    splitMulti(content).any { WeChatApis.contact().chatrooms()?.inviteChatroomMember(it, member) == true }
                }
                AutoReplySettings.REPLY_XML -> messageApi?.sendXml(target, ensureXml(content)) == true
                AutoReplySettings.REPLY_ZHILIA_AI -> sendZhiliaAiReply(context, target, message, replyAsQuote)
                AutoReplySettings.REPLY_XIAOZHI_AI -> sendXiaozhiAiReply(context, target, message, replyAsQuote)
                AutoReplySettings.REPLY_XIAOZHI_VOICE -> sendXiaozhiVoiceReply(context, target, message)
                else -> false
            }
        }.onFailure {
            HLog.e("$TAG 发送回复失败: ${it.message}", it)
        }.getOrDefault(false)
    }

    private fun sendZhiliaAiReply(
        context: Context,
        target: String,
        message: MessageContext,
        replyAsQuote: Boolean
    ): Boolean {
        val config = AutoReplySettings(context).aiConfig()
        if (config.apiKey.isBlank()) {
            showToast(context, "请先配置自动回复 AI Key")
            return false
        }
        val question = aiQuestion(message)
        if (question.isBlank()) return false
        val answer = requestAi(target, config, question)
        if (answer.isBlank()) return false
        val sender = WeChatApis.message().sender() ?: return false
        return if (replyAsQuote && message.msgId > 0L) {
            sender.sendQuote(target, message.msgId, answer)
        } else {
            sendText(target, answer)
        }
    }

    private fun sendXiaozhiAiReply(
        context: Context,
        target: String,
        message: MessageContext,
        replyAsQuote: Boolean
    ): Boolean {
        val question = aiQuestion(message)
        if (question.isBlank()) return false
        val reply = XiaozhiReplyEngine.reply(context, target, question)
        val answer = reply.text
        if (!reply.mergeVoiceSegments && reply.voiceSegments.isNotEmpty()) {
            val media = WeChatApis.media()
            var sentAny = false
            try {
                reply.voiceSegments.forEachIndexed { index, segment ->
                    val path = segment.file.absolutePath
                    if (isXiaozhiVoiceSendable(path) || path.endsWith(".silk", ignoreCase = true)) {
                        val sent = media?.sendVoice(target, path, segment.durationMs.coerceAtLeast(1000)) == true
                        if (sent) sentAny = true
                        if (index < reply.voiceSegments.lastIndex) sleep(300L)
                    }
                }
            } finally {
                reply.voiceSegments.forEach { segment -> runCatching { segment.file.delete() } }
            }
            if (sentAny) return true
        }
        if (reply.voicePath.isNotBlank()) {
            if (isXiaozhiVoiceSendable(reply.voicePath) || reply.voicePath.endsWith(".silk", ignoreCase = true)) {
                val sent = WeChatApis.media()?.sendVoice(target, reply.voicePath, reply.durationMs.coerceAtLeast(1000)) == true
                runCatching { File(reply.voicePath).delete() }
                if (sent) return true
            }
        }
        if (answer.isBlank()) {
            return false
        }
        val sender = WeChatApis.message().sender() ?: return false
        return if (replyAsQuote && message.msgId > 0L) {
            sender.sendQuote(target, message.msgId, answer)
        } else {
            sendText(target, answer)
        }
    }

    private fun sendXiaozhiVoiceReply(
        context: Context,
        target: String,
        message: MessageContext
    ): Boolean {
        val question = aiQuestion(message)
        if (question.isBlank()) return false
        val reply = XiaozhiReplyEngine.reply(context, target, question, forceVoice = true)
        val voiceSegments = reply.voiceSegments.ifEmpty {
            if (reply.voicePath.isNotBlank()) {
                listOf(XiaozhiVoiceSegment(File(reply.voicePath), reply.durationMs.coerceAtLeast(1000)))
            } else {
                XiaozhiAudioSynthesizer.synthesizeXiaozhiReplyVoice(context, reply.text)?.let { listOf(it) }.orEmpty()
            }
        }
        if (voiceSegments.isEmpty()) return false
        var sent = false
        return try {
            val media = WeChatApis.media() ?: return false
            voiceSegments.forEachIndexed { index, segment ->
                if (media.sendVoice(target, segment.file.absolutePath, segment.durationMs.coerceAtLeast(1000))) {
                    sent = true
                }
                if (index < voiceSegments.lastIndex) sleep(300L)
            }
            sent
        } finally {
            voiceSegments.forEach { segment ->
                runCatching { segment.file.delete() }
            }
        }
    }

    private fun aiQuestion(message: MessageContext): String =
        message.content.replace(Regex("""@[^\s]+\s+"""), "").trim()

    private fun isXiaozhiVoiceSendable(path: String): Boolean {
        val file = File(path)
        if (!file.isFile || file.length() < 512L) return false
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            !duration.isNullOrBlank() && (duration.toLongOrNull() ?: 0L) > 0L
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun requestAi(talker: String, config: AutoReplyAiConfig, question: String): String {
        val history = aiHistories.getOrPut(talker) {
            mutableListOf<AiMessage>().also {
                if (config.systemPrompt.isNotBlank()) it += AiMessage("system", config.systemPrompt)
            }
        }
        synchronized(history) {
            if (history.firstOrNull()?.role == "system" && history.first().content != config.systemPrompt) {
                if (config.systemPrompt.isBlank()) history.removeAt(0) else history[0] = AiMessage("system", config.systemPrompt)
            } else if (history.none { it.role == "system" } && config.systemPrompt.isNotBlank()) {
                history.add(0, AiMessage("system", config.systemPrompt))
            }
            history += AiMessage("user", question)
            trimHistory(history, config.contextLimit)
            val answer = if (config.stream) {
                AutoReplyAiClient.callStream(httpClient, config, history) ?: AutoReplyAiClient.callOnce(httpClient, config, history)
            } else {
                AutoReplyAiClient.callOnce(httpClient, config, history) ?: AutoReplyAiClient.callStream(httpClient, config, history)
            }.orEmpty().cleanAiText()
            if (answer.isNotBlank()) {
                history += AiMessage("assistant", answer)
                trimHistory(history, config.contextLimit)
            }
            return answer
        }
    }

    private fun countAndCheck(rule: AutoReplyRule, ctx: MessageContext): Boolean {
        if (rule.maxReplyCount <= 0) return true
        val key = "${rule.id}|${ctx.talker}|${ctx.sender}"
        val current = replyCounts[key] ?: 0
        if (current >= rule.maxReplyCount) return false
        replyCounts[key] = current + 1
        return true
    }

    private fun isReplyCoolingDown(rule: AutoReplyRule, talker: String): Boolean {
        if (rule.cooldownSeconds <= 0L) return false
        val key = replyCooldownKey(rule, talker)
        val lastReplyAt = lastReplyTimes[key] ?: return false
        val now = SystemClock.elapsedRealtime()
        if (now >= lastReplyAt && now - lastReplyAt < replyCooldownMillis(rule)) return true
        lastReplyTimes.remove(key, lastReplyAt)
        return false
    }

    private fun markReplyCooldown(rule: AutoReplyRule, talker: String) {
        if (rule.cooldownSeconds <= 0L) return
        lastReplyTimes[replyCooldownKey(rule, talker)] = SystemClock.elapsedRealtime()
    }

    private fun replyCooldownKey(rule: AutoReplyRule, talker: String): String =
        "${rule.id}|$talker"

    private fun replyCooldownMillis(rule: AutoReplyRule): Long =
        rule.cooldownSeconds.coerceAtMost(Long.MAX_VALUE / 1000L) * 1000L

    private val autoAcceptAutomationKeys = FriendAutomationKeys(
        AutoReplySettings.KEY_AUTO_ACCEPT_LABEL_NEW_FRIEND_ENABLE,
        AutoReplySettings.KEY_AUTO_ACCEPT_LABEL_DATE_ENABLE,
        AutoReplySettings.KEY_AUTO_ACCEPT_LABEL_DATE_FORMAT,
        AutoReplySettings.KEY_AUTO_ACCEPT_LABEL_EXISTING_ENABLE,
        AutoReplySettings.KEY_AUTO_ACCEPT_LABEL_SELECTED_NAMES,
        AutoReplySettings.KEY_AUTO_ACCEPT_REMARK_NEW_FRIEND_ENABLE,
        AutoReplySettings.KEY_AUTO_ACCEPT_REMARK_NICKNAME_SUFFIX_ENABLE,
        AutoReplySettings.KEY_AUTO_ACCEPT_REMARK_DATE_ENABLE,
        AutoReplySettings.KEY_AUTO_ACCEPT_REMARK_DATE_FORMAT,
        AutoReplySettings.KEY_AUTO_ACCEPT_REMARK_CUSTOM_ENABLE,
        AutoReplySettings.KEY_AUTO_ACCEPT_REMARK_CUSTOM_TEXT
    )

    private val greetAcceptedAutomationKeys = FriendAutomationKeys(
        AutoReplySettings.KEY_GREET_ACCEPTED_LABEL_NEW_FRIEND_ENABLE,
        AutoReplySettings.KEY_GREET_ACCEPTED_LABEL_DATE_ENABLE,
        AutoReplySettings.KEY_GREET_ACCEPTED_LABEL_DATE_FORMAT,
        AutoReplySettings.KEY_GREET_ACCEPTED_LABEL_EXISTING_ENABLE,
        AutoReplySettings.KEY_GREET_ACCEPTED_LABEL_SELECTED_NAMES,
        AutoReplySettings.KEY_GREET_ACCEPTED_REMARK_NEW_FRIEND_ENABLE,
        AutoReplySettings.KEY_GREET_ACCEPTED_REMARK_NICKNAME_SUFFIX_ENABLE,
        AutoReplySettings.KEY_GREET_ACCEPTED_REMARK_DATE_ENABLE,
        AutoReplySettings.KEY_GREET_ACCEPTED_REMARK_DATE_FORMAT,
        AutoReplySettings.KEY_GREET_ACCEPTED_REMARK_CUSTOM_ENABLE,
        AutoReplySettings.KEY_GREET_ACCEPTED_REMARK_CUSTOM_TEXT
    )
}

data class XiaozhiMcpStatus(
    val connected: Boolean,
    val label: String,
    val detail: String
)
