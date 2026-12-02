package h.Hchat.hooks.items.script.agent

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Base64
import h.Hchat.utils.HLog
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.UUID

internal class JsonResponseFormatUnsupportedException :
    IllegalStateException("服务端不支持 JSON 响应模式")

internal class NativeToolFormatUnsupportedException :
    IllegalStateException("服务端不支持原生工具调用")

internal class PromptCacheFormatUnsupportedException :
    IllegalStateException("服务端不支持显式提示缓存字段")

internal data class NativeToolCall(
    val id: String,
    val name: String,
    val arguments: String,
    val providerMetadata: String = ""
)

internal data class StreamCapture(
    val content: String,
    val reasoning: String,
    val nativeToolCalls: List<NativeToolCall>
)

internal data class NativeToolExecution(
    val call: ScriptPluginAgentNativeToolCall,
    val eventId: String,
    val rawResult: String,
    val stored: ScriptPluginAgentToolResultStore.StoredResult,
    val fileResult: ScriptPluginAgentLocalFiles.ReadResult? = null,
    val failed: Boolean = false
)
