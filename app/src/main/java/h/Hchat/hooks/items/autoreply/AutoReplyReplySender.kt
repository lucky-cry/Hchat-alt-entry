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

/** 自动回复各模式的消息发送。 */
internal object AutoReplyReplySender {
fun sendStep(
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
    val question = AutoReplyAiConversation.question(message)
    if (question.isBlank()) return false
    val answer = AutoReplyAiConversation.request(target, config, question)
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
    val question = AutoReplyAiConversation.question(message)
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
    val question = AutoReplyAiConversation.question(message)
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
}
