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
    private val httpClient = OkHttpClient.Builder()
        .pingInterval(30, TimeUnit.SECONDS)
        .build()

    fun clearAiHistories() {
        AutoReplyAiConversation.clear()
        XiaozhiReplyEngine.clear()
    }

    fun xiaozhiDeviceUuid(context: Context): String = XiaozhiDeviceIdentity.uuid(context)

    fun xiaozhiDeviceMac(context: Context): String = XiaozhiDeviceIdentity.mac(context)

    fun bindXiaozhiDevice(context: Context, config: AutoReplyXiaozhiConfig): String =
        XiaozhiDeviceIdentity.bind(context, config, httpClient)

    fun fetchAiModels(apiBaseUrl: String, apiKey: String): List<String> =
        AutoReplyAiConversation.fetchModels(apiBaseUrl, apiKey)

    fun testAiConnectivity(config: AutoReplyAiConfig): String =
        AutoReplyAiConversation.testConnectivity(config)


    fun handleMessage(context: Context, message: WeChatMessageObserveApi.ObservedMessage) =
        AutoReplyDispatcher.handleMessage(context, message)

    fun handleNewFriend(context: Context, wxid: String, ticket: String, scene: Int) =
        AutoReplyDispatcher.handleNewFriend(context, wxid, ticket, scene)

}

data class XiaozhiMcpStatus(
    val connected: Boolean,
    val label: String,
    val detail: String
)
