package h.Hchat.hooks.items.autoreply

import h.Hchat.utils.HLog
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

private const val TAG = "[Hchat:AutoReply]"

internal class XiaozhiSocketRequest(
    val onReady: (WebSocket, JSONObject?) -> Unit,
    val onText: (WebSocket, JSONObject) -> Unit,
    val onBytes: (ByteString) -> Unit,
    val onFailure: (Throwable, Response?) -> Unit,
    val onClosed: () -> Unit,
    val onCancel: () -> Unit
) {
    private val started = AtomicBoolean(false)

    fun start(webSocket: WebSocket, audioParams: JSONObject?) {
        if (started.compareAndSet(false, true)) {
            onReady(webSocket, audioParams)
        }
    }
}

internal class XiaozhiSocketSession(
    private val sessionKey: String,
    val signature: String,
    private val config: AutoReplyXiaozhiConfig,
    private val mcpEnabledForRequest: Boolean,
    private val client: OkHttpClient,
    private val scheduler: ScheduledExecutorService,
    private val idleTimeoutMs: Long,
    private val helloPayload: JSONObject,
    private val onClosed: (XiaozhiSocketSession) -> Unit
) {
    private val socketRef = AtomicReference<WebSocket?>()
    private val activeRequest = AtomicReference<XiaozhiSocketRequest?>()
    private val closed = AtomicBoolean(false)
    private val ready = AtomicBoolean(false)
    private val lastActiveAt = AtomicLong(System.currentTimeMillis())
    private val audioParamsRef = AtomicReference<JSONObject?>()
    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            touch()
            webSocket.send(helloPayload.toString())
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            touch()
            runCatching {
                val obj = JSONObject(text)
                if (obj.optString("type") == "hello") {
                    val audioParams = obj.optJSONObject("audio_params")
                    audioParamsRef.set(audioParams)
                    ready.set(true)
                    activeRequest.get()?.start(webSocket, audioParams)
                } else {
                    activeRequest.get()?.onText?.invoke(webSocket, obj)
                }
            }.onFailure {
                HLog.e("$TAG 小智AI 数据解析失败: ${it.message}", it)
            }
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            touch()
            activeRequest.get()?.onBytes?.invoke(bytes)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            markClosed(webSocket)
            activeRequest.getAndSet(null)?.onFailure?.invoke(t, response)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            markClosed(webSocket)
            activeRequest.getAndSet(null)?.onClosed?.invoke()
        }
    }

    fun connect(request: Request) {
        socketRef.set(client.newWebSocket(request, listener))
        scheduleIdleClose()
    }

    fun submit(request: XiaozhiSocketRequest) {
        activeRequest.getAndSet(request)?.onCancel?.invoke()
        touch()
        val socket = socketRef.get()
        if (socket != null && ready.get()) {
            request.start(socket, audioParamsRef.get())
        }
    }

    fun complete(request: XiaozhiSocketRequest) {
        activeRequest.compareAndSet(request, null)
        scheduleIdleClose()
    }

    fun touch() {
        lastActiveAt.set(System.currentTimeMillis())
    }

    fun isClosed(): Boolean {
        return closed.get() || socketRef.get() == null
    }

    fun isBusy(): Boolean {
        return activeRequest.get() != null
    }

    fun scheduleIdleClose() {
        touch()
        scheduler.schedule({
            if (closed.get()) return@schedule
            if (activeRequest.get() != null) return@schedule
            if (System.currentTimeMillis() - lastActiveAt.get() < idleTimeoutMs) return@schedule
            close("idle timeout")
        }, idleTimeoutMs, TimeUnit.MILLISECONDS)
    }

    fun markClosed(webSocket: WebSocket) {
        if (socketRef.compareAndSet(webSocket, null)) {
            closed.set(true)
            ready.set(false)
            onClosed(this)
        }
    }

    fun close(reason: String) {
        if (closed.compareAndSet(false, true)) {
            onClosed(this)
            socketRef.getAndSet(null)?.close(1000, reason)
        }
    }
}
