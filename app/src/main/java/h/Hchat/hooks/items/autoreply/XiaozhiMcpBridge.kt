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
private const val XIAOZHI_MCP_SESSION_TTL_MS = 10 * 60 * 1000L
private const val XIAOZHI_MCP_RECONNECT_MS = 30_000L

internal class XiaozhiMcpBridge(
    val endpoint: String,
    initialTarget: String,
    val kugouEnabled: Boolean,
    val kugouPluginId: String,
    val kugouFunctionName: String,
    val idleCloseMs: Long,
    private val client: OkHttpClient,
    private val toolCallTimes: ConcurrentHashMap<String, Long>,
    private val sendText: (String, String) -> Boolean,
    private val onIdleClose: (XiaozhiMcpBridge) -> Boolean
) {
    private data class SessionTarget(
        val target: String,
        val timestamp: Long
    )

    val target = AtomicReference(initialTarget)
    private val socketRef = AtomicReference<WebSocket?>()
    private val sessionTargets = ConcurrentHashMap<String, SessionTarget>()
    private val closed = AtomicBoolean(false)
    private val reconnecting = AtomicBoolean(false)
    private val idleClosing = AtomicBoolean(false)
    private val lastActiveAt = AtomicLong(System.currentTimeMillis())
    private val readyLatch = CountDownLatch(if (endpoint.isBlank()) 0 else 1)

    fun registerSession(sessionId: String, target: String) {
        val now = System.currentTimeMillis()
        lastActiveAt.set(now)
        sessionTargets[sessionId] = SessionTarget(target, now)
        sessionTargets.entries.removeIf { now - it.value.timestamp > XIAOZHI_MCP_SESSION_TTL_MS }
        scheduleIdleClose()
    }

    fun isClosed(): Boolean {
        return closed.get()
    }

    fun waitReady(timeoutMs: Long): Boolean {
        if (endpoint.isBlank()) return true
        return runCatching { readyLatch.await(timeoutMs, TimeUnit.MILLISECONDS) }.getOrDefault(false)
    }

    fun touch() {
        if (closed.get()) return
        lastActiveAt.set(System.currentTimeMillis())
        scheduleIdleClose()
    }

    fun connect() {
        if (closed.get()) return
        runCatching {
            if (endpoint.isBlank()) {
                socketRef.getAndSet(null)?.close(1000, "main websocket mcp only")
                reconnecting.set(false)
                return
            }
            val request = Request.Builder().url(endpoint).build()
            val socket = client.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    lastActiveAt.set(System.currentTimeMillis())
                    scheduleIdleClose()
                    reconnecting.set(false)
                    webSocket.send(mcpClientNotification("notifications/initialized").toString())
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handleMessage(webSocket, text)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    socketRef.compareAndSet(webSocket, null)
                    reconnecting.set(false)
                    scheduleReconnect()
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    socketRef.compareAndSet(webSocket, null)
                    reconnecting.set(false)
                    if (!closed.get()) scheduleReconnect()
                }
            })
            socketRef.set(socket)
        }.onFailure {
            reconnecting.set(false)
            HLog.e("$TAG 小智MCP桥接连接失败: ${it.message}", it)
        }
    }

    fun close(reason: String) {
        closed.set(true)
        sessionTargets.clear()
        socketRef.getAndSet(null)?.close(1000, reason)
    }

    private fun scheduleIdleClose() {
        if (closed.get()) return
        if (!idleClosing.compareAndSet(false, true)) return
        val bridge = this
        Thread({
            runCatching {
                while (!closed.get()) {
                    val idleMs = System.currentTimeMillis() - lastActiveAt.get()
                    val waitMs = idleCloseMs - idleMs
                    if (waitMs <= 0L) {
                        if (onIdleClose(bridge)) {
                            close("idle timeout")
                        } else {
                            close("idle replaced")
                        }
                        return@runCatching
                    }
                    Thread.sleep(waitMs.coerceAtLeast(1000L))
                }
            }.also {
                idleClosing.set(false)
            }.onFailure {
                idleClosing.set(false)
                HLog.e("$TAG 小智MCP空闲检查失败: ${it.message}", it)
            }
        }, "Hchat-Xiaozhi-MCP-Idle").apply { isDaemon = true }.start()
    }

    private fun scheduleReconnect() {
        if (closed.get()) return
        if (!reconnecting.compareAndSet(false, true)) return
        Thread({
            runCatching {
                Thread.sleep(XIAOZHI_MCP_RECONNECT_MS)
                if (!closed.get()) connect()
            }.onFailure {
                reconnecting.set(false)
                HLog.e("$TAG 小智MCP桥接重连失败: ${it.message}", it)
            }
        }, "Hchat-Xiaozhi-MCP-Reconnect").apply { isDaemon = true }.start()
    }

    private fun handleMessage(webSocket: WebSocket, text: String) {
        runCatching {
            val request = JSONObject(text)
            val method = request.optString("method")
            if (method != "ping" && method != "notifications/initialized") {
                lastActiveAt.set(System.currentTimeMillis())
            }
            scheduleIdleClose()
            val response = handleMcpPayload(request, "endpoint") ?: return
            webSocket.send(response.toString())
        }.onFailure {
            HLog.e("$TAG 小智MCP桥接消息处理失败: ${it.message}", it)
        }
    }

    fun handleMcpPayload(payload: JSONObject?, source: String): JSONObject? {
        if (payload == null) return null
        if (!payload.has("id")) return null
        val id = payload.opt("id")
        val method = payload.optString("method")
        val result = when (method) {
            "initialize" -> mcpInitializeResult()
            "tools/list" -> mcpToolsListResult().also {
                readyLatch.countDown()
            }
            "tools/call" -> mcpToolsCallResult(payload.optJSONObject("params"))
            "ping" -> JSONObject()
            else -> null
        }
        return if (result == null) {
            mcpError(id, -32601, "Method not found: $method")
        } else {
            mcpResult(id, result)
        }
    }

    private fun mcpInitializeResult(): JSONObject {
        return JSONObject().apply {
            put("protocolVersion", "2024-11-05")
            put("capabilities", JSONObject().apply {
                put("tools", JSONObject())
            })
            put("serverInfo", JSONObject().apply {
                put("name", "Hchat")
                put("version", "1.0")
            })
        }
    }

    private fun mcpToolsListResult(): JSONObject {
        return JSONObject().apply {
            put("tools", JSONArray().apply {
                put(mcpTool(
                    "hchat_send_text",
                    "当用户要求你通过微信发送、通知、回复文字时，使用此工具把文字发送到当前触发自动回复的微信会话。不能指定其他会话。",
                    JSONObject().apply {
                        put("text", JSONObject().apply {
                            put("type", "string")
                            put("description", "要发送到当前微信会话的文字内容，尽量少于1024字节")
                        })
                        put("session_id", JSONObject().apply {
                            put("type", "string")
                            put("description", "当前 Hchat 会话 session_id；如果你拿得到，请使用用户消息里的原值")
                        })
                    },
                    JSONArray().put("text")
                ))
                put(mcpTool(
                    "hchat_share_music",
                    "当你已经获得歌曲播放链接时，使用此工具发送微信音乐卡片到当前触发自动回复的微信会话。不能指定其他会话。",
                    JSONObject().apply {
                        put("title", JSONObject().apply {
                            put("type", "string")
                            put("description", "歌曲标题")
                        })
                        put("description", JSONObject().apply {
                            put("type", "string")
                            put("description", "歌手或描述")
                        })
                        put("musicUrl", JSONObject().apply {
                            put("type", "string")
                            put("description", "音乐详情页或分享页 URL")
                        })
                        put("musicDataUrl", JSONObject().apply {
                            put("type", "string")
                            put("description", "可播放的音频直链 URL")
                        })
                        put("appId", JSONObject().apply {
                            put("type", "string")
                            put("description", "微信 appid，可留空")
                        })
                        put("session_id", JSONObject().apply {
                            put("type", "string")
                            put("description", "当前 Hchat 会话 session_id；如果你拿得到，请使用用户消息里的原值")
                        })
                    },
                    JSONArray().put("title").put("musicUrl").put("musicDataUrl")
                ))
                if (kugouEnabled && kugouPluginId.isNotBlank()) {
                    put(mcpTool(
                        "hchat_kugou_order_music",
                        "当用户表达想听歌、放一首歌、播放音乐、来一首某歌手或某歌曲时，先从用户话里提取歌曲名、歌手名或组合关键词，然后使用此工具调用 Hchat 配置的点歌工具，在当前微信会话搜索并发送音乐卡片。",
                        JSONObject().apply {
                            put("keyword", JSONObject().apply {
                                put("type", "string")
                                put("description", "从用户请求中提取出的歌曲名、歌手名或组合关键词，例如 晴天、周杰伦 晴天、林俊杰 黑夜问白天")
                            })
                            put("session_id", JSONObject().apply {
                                put("type", "string")
                                put("description", "当前 Hchat 会话 session_id；如果你拿得到，请使用用户消息里的原值")
                            })
                        },
                        JSONArray().put("keyword")
                    ))
                }
            })
        }
    }

    private fun mcpTool(
        name: String,
        description: String,
        properties: JSONObject,
        required: JSONArray
    ): JSONObject {
        return JSONObject().apply {
            put("name", name)
            put("description", description)
            put("inputSchema", JSONObject().apply {
                put("type", "object")
                put("properties", properties)
                put("required", required)
            })
        }
    }

    private fun mcpToolsCallResult(params: JSONObject?): JSONObject {
        val name = params?.optString("name").orEmpty()
        val args = params?.optJSONObject("arguments") ?: JSONObject()
        val ok = when (name) {
            "hchat_send_text" -> {
                val text = args.optString("text").trim()
                val target = targetFor(args)
                text.isNotBlank() && sendText(target, text)
            }
            "hchat_share_music" -> {
                val title = args.optString("title").trim()
                val description = args.optString("description").trim()
                val musicUrl = args.optString("musicUrl").trim()
                val musicDataUrl = args.optString("musicDataUrl").trim()
                val appId = args.optString("appId").trim()
                val target = targetFor(args)
                title.isNotBlank() && musicUrl.isNotBlank() && musicDataUrl.isNotBlank() &&
                    WeChatApis.media()?.shareMusic(
                        target,
                        title,
                        description.ifBlank { "音乐" },
                        musicUrl,
                        musicDataUrl,
                        null,
                        appId
                    ) == true
            }
            "hchat_kugou_order_music" -> {
                val keyword = args.optString("keyword").trim()
                keyword.isNotBlank() && invokeKugouOrderMusic(args, keyword)
            }
            else -> false
        }
        return JSONObject().apply {
            put("content", JSONArray().put(JSONObject().apply {
                put("type", "text")
                put("text", if (ok) "ok" else "failed")
            }))
            put("isError", !ok)
        }
    }

    private fun targetFor(args: JSONObject): String {
        val sessionId = args.optString("session_id").trim()
        val resolved = sessionTargets[sessionId]?.target ?: target.get()
        toolCallTimes[resolved] = System.currentTimeMillis()
        return resolved
    }

    private fun invokeKugouOrderMusic(args: JSONObject, keyword: String): Boolean {
        if (kugouEnabled && kugouPluginId.isNotBlank()) {
            val result = ScriptPluginRuntime.callPluginFunction(
                kugouPluginId,
                kugouFunctionName,
                targetFor(args),
                keyword
            )
            if (result.isSuccess) return true
        }
        return false
    }

    private fun mcpClientNotification(method: String): JSONObject {
        return JSONObject().apply {
            put("jsonrpc", "2.0")
            put("method", method)
            put("params", JSONObject())
        }
    }

    private fun mcpResult(id: Any?, result: JSONObject): JSONObject {
        return JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", id ?: JSONObject.NULL)
            put("result", result)
        }
    }

    private fun mcpError(id: Any?, code: Int, message: String): JSONObject {
        return JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", id ?: JSONObject.NULL)
            put("error", JSONObject().apply {
                put("code", code)
                put("message", message)
            })
        }
    }
}
