package h.Hchat.hooks.items.script

import bsh.Interpreter
import java.io.File
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** 视频下载完成后的插件回调分发。 */
internal object ScriptPluginVideoDownloadCallbacks {
    private const val QUEUE_CAPACITY = 32
    private const val DROP_LOG_COOLDOWN_MS = 10_000L
    private const val TASK_DEDUP_WINDOW_MS = 10 * 60_000L
    private const val TAG = "[Hchat:Script]"

    internal data class Target(
        val id: String,
        val name: String,
        val dir: File,
        val interpreter: Interpreter
    )

    private val tasks = ConcurrentHashMap<String, Long>()
    private val droppedCount = AtomicLong(0L)
    private val dropLogAt = AtomicLong(0L)
    private val executor = ThreadPoolExecutor(
        2,
        2,
        0L,
        TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(QUEUE_CAPACITY),
        { runnable -> Thread(runnable, "Hchat-Script-VideoDownload").apply { isDaemon = true } },
        ThreadPoolExecutor.AbortPolicy()
    )

    fun dispatch(
        msgInfoBean: ScriptMessageBean,
        targets: List<Target>,
        bridge: ScriptPluginBridge?,
        isLoaded: (String) -> Boolean,
        lock: (Interpreter, () -> Unit) -> Unit
    ) {
        if (targets.isEmpty() || bridge == null || !msgInfoBean.isVideo()) return
        val taskKey = taskKey(msgInfoBean)
        if (!acquire(taskKey)) return
        try {
            executor.execute {
                try {
                    val path = downloadVideo(bridge, msgInfoBean)
                    if (path == null) {
                        tasks.remove(taskKey)
                        return@execute
                    }
                    try {
                        val talker = msgInfoBean.getTalker()
                        val senderWxid = msgInfoBean.getSendTalker()
                        targets.sortedBy { it.id.lowercase(Locale.US) }.forEach { target ->
                            if (!isLoaded(target.id)) return@forEach
                            try {
                                lock(target.interpreter) {
                                    if (!isLoaded(target.id)) return@lock
                                    target.interpreter.set("__hchat_video_msg_info", msgInfoBean)
                                    target.interpreter.set("__hchat_video_path", path)
                                    target.interpreter.set("__hchat_video_talker", talker)
                                    target.interpreter.set("__hchat_video_sender", senderWxid)
                                    target.interpreter.eval(
                                        "onVideoDownload(__hchat_video_msg_info, " +
                                            "__hchat_video_path, " +
                                            "__hchat_video_talker, " +
                                            "__hchat_video_sender);"
                                    )
                                }
                            } catch (t: Throwable) {
                                if (!ScriptPluginCallbackDetector.isMissingCallbackError(t, "onVideoDownload")) {
                                    h.Hchat.utils.HLog.e(
                                        "$TAG 视频下载回调失败: ${target.name} ${t.message}",
                                        t
                                    )
                                    bridge.log(target.name, target.dir, "视频下载回调失败: ${t.message}")
                                }
                            }
                        }
                    } finally {
                        runCatching { File(path).delete() }
                    }
                    tasks[taskKey] = System.currentTimeMillis()
                } catch (t: Throwable) {
                    tasks.remove(taskKey)
                    h.Hchat.utils.HLog.e("$TAG 视频下载监听任务失败: ${t.message}", t)
                }
            }
        } catch (_: RejectedExecutionException) {
            tasks.remove(taskKey)
            logDropped()
        }
    }

    private fun downloadVideo(currentBridge: ScriptPluginBridge, msgInfoBean: ScriptMessageBean): String? {
        val cacheDir = File(currentBridge.scriptDir.parentFile ?: currentBridge.scriptDir, "Cache")
            .apply { if (!isDirectory) mkdirs() }
        val messageId = msgInfoBean.getMsgId().takeIf { it > 0L }
            ?: msgInfoBean.getMsgSvrId().takeIf { it > 0L }
            ?: msgInfoBean.getCreateTime().takeIf { it > 0L }
            ?: System.currentTimeMillis()
        val sender = safeCallbackFilePart(
            msgInfoBean.getSendTalker().ifBlank { msgInfoBean.getSender() }
        )
        val file = File(
            cacheDir,
            "Hchat_VideoCallback_${sender}_${messageId}_${System.currentTimeMillis()}.mp4"
        )
        return ScriptWaBridge(currentBridge)
            .downloadVideoForListener(msgInfoBean, file.absolutePath)
            ?.absolutePath
    }

    private fun taskKey(msgInfoBean: ScriptMessageBean): String {
        val talker = msgInfoBean.getTalker()
        val stableId = msgInfoBean.getMsgId().takeIf { it > 0L }
            ?.let { "msg:$it" }
            ?: msgInfoBean.getMsgSvrId().takeIf { it > 0L }?.let { "svr:$it" }
            ?: "time:${msgInfoBean.getCreateTime()}:${msgInfoBean.getContent().hashCode()}"
        return "$talker|$stableId"
    }

    private fun acquire(taskKey: String): Boolean {
        val now = System.currentTimeMillis()
        tasks.entries.forEach { (key, timestamp) ->
            if (now - timestamp >= TASK_DEDUP_WINDOW_MS) {
                tasks.remove(key, timestamp)
            }
        }
        while (true) {
            val previous = tasks.putIfAbsent(taskKey, now) ?: return true
            if (now - previous < TASK_DEDUP_WINDOW_MS) return false
            if (tasks.replace(taskKey, previous, now)) return true
        }
    }

    private fun safeCallbackFilePart(name: String?): String {
        return name.orEmpty()
            .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
            .ifBlank { "unknown" }
    }

    private fun logDropped() {
        val dropped = droppedCount.incrementAndGet()
        val now = System.currentTimeMillis()
        val last = dropLogAt.get()
        if (last == 0L || now - last >= DROP_LOG_COOLDOWN_MS) {
            if (dropLogAt.compareAndSet(last, now)) {
                h.Hchat.utils.HLog.e("$TAG 视频下载回调队列已满，已丢弃 $dropped 个事件")
            }
        }
    }
}
