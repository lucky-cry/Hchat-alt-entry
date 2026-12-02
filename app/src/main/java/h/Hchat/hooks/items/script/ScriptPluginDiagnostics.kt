package h.Hchat.hooks.items.script

import android.os.SystemClock
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** 脚本插件运行时的诊断日志。 */
internal object ScriptPluginDiagnostics {
    private const val SEND_BUTTON_DIAGNOSTIC_LOG_COOLDOWN_MS = 10_000L
    private const val PROTOBUF_DROP_LOG_COOLDOWN_MS = 10_000L
    private const val TAG = "[Hchat:Script]"

    private val sendButtonDiagnosticLogAt = ConcurrentHashMap<String, Long>()
    private val protobufDroppedPacketCount = AtomicLong(0L)
    private val protobufDropLogAt = AtomicLong(0L)

    fun logDroppedProtobufPacket() {
        protobufDroppedPacketCount.incrementAndGet()
        val now = SystemClock.elapsedRealtime()
        val previous = protobufDropLogAt.get()
        if (previous != 0L && now - previous < PROTOBUF_DROP_LOG_COOLDOWN_MS) return
        if (!protobufDropLogAt.compareAndSet(previous, now)) return
        val dropped = protobufDroppedPacketCount.getAndSet(0L)
        h.Hchat.utils.HLog.e("$TAG 数据包回调队列已满，已丢弃 $dropped 个事件")
    }

    fun logSendButtonDiagnostic(key: String, message: String) {
        val now = SystemClock.elapsedRealtime()
        var shouldLog = false
        sendButtonDiagnosticLogAt.compute(key) { _, previous ->
            if (previous == null || now - previous >= SEND_BUTTON_DIAGNOSTIC_LOG_COOLDOWN_MS) {
                shouldLog = true
                now
            } else {
                previous
            }
        }
        if (shouldLog) h.Hchat.utils.HLog.e("$TAG $message")
    }

    fun writePluginLoadError(plugin: ScriptPluginRuntime.ScriptPlugin, throwable: Throwable) {
        runCatching {
            if (!plugin.dir.isDirectory) plugin.dir.mkdirs()
            val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
            File(plugin.dir, "log.txt").appendText(
                buildString {
                    append('[').append(time).append("] ERROR 插件加载失败")
                    append('\n').append(throwable::class.java.name).append(": ").append(throwable.message.orEmpty())
                    append('\n')
                }
            )
        }.onFailure {
            h.Hchat.utils.HLog.e("$TAG 写入插件加载错误日志失败: ${plugin.name} ${it.message}", it)
        }
    }

    fun logBusySendButton(pluginId: String, pluginName: String, longClick: Boolean) {
        val diagnosticKey = if (longClick) "busy_long" else "busy"
        val label = if (longClick) "长按发送按钮" else "发送按钮"
        logSendButtonDiagnostic(
            "$diagnosticKey:$pluginId",
            "${label}跳过忙碌插件: $pluginName"
        )
    }
}
