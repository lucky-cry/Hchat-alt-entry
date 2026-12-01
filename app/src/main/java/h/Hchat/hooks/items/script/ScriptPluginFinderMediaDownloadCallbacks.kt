package h.Hchat.hooks.items.script

import bsh.Interpreter
import h.Hchat.hooks.items.shortvideo.FinderMediaDownloadSupport
import java.io.File
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** 视频号媒体下载完成后的插件回调分发。 */
internal object ScriptPluginFinderMediaDownloadCallbacks {
    private const val QUEUE_CAPACITY = 32
    private const val DROP_LOG_COOLDOWN_MS = 10_000L
    private const val TASK_DEDUP_WINDOW_MS = 10 * 60_000L
    private const val TASK_RUNNING = Long.MIN_VALUE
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
        { runnable -> Thread(runnable, "Hchat-Script-FinderDownload").apply { isDaemon = true } },
        ThreadPoolExecutor.AbortPolicy()
    )

    fun dispatch(
        msgInfoBean: ScriptMessageBean,
        targets: List<Target>,
        bridge: ScriptPluginBridge?,
        isLoaded: (String) -> Boolean,
        lock: (Interpreter, () -> Unit) -> Unit
    ) {
        if (targets.isEmpty() || bridge == null) return
        if (!msgInfoBean.isAppMsg() && !msgInfoBean.isVideoNumberVideo()) return
        val media = runCatching {
            FinderMediaDownloadSupport.extractMedia(msgInfoBean.getContent())
                ?: FinderMediaDownloadSupport.extractMedia(msgInfoBean)
        }.getOrNull() ?: return
        if (media.type != FinderMediaDownloadSupport.MEDIA_TYPE_IMAGE &&
            media.type != FinderMediaDownloadSupport.MEDIA_TYPE_VIDEO
        ) {
            return
        }
        val taskKey = taskKey(msgInfoBean)
        if (!acquire(taskKey)) return
        try {
            executor.execute {
                try {
                    if (targets.none { isLoaded(it.id) }) {
                        tasks.remove(taskKey)
                        return@execute
                    }
                    val paths = download(bridge, msgInfoBean, media)
                    if (paths.isEmpty()) {
                        tasks.remove(taskKey)
                        return@execute
                    }
                    val talker = msgInfoBean.getTalker()
                    val senderWxid = msgInfoBean.getSendTalker()
                    paths.forEach { path ->
                        try {
                            targets.sortedBy { it.id.lowercase(Locale.US) }.forEach { target ->
                                if (!isLoaded(target.id)) return@forEach
                                try {
                                    lock(target.interpreter) {
                                        if (!isLoaded(target.id)) return@lock
                                        target.interpreter.set("__hchat_finder_msg_info", msgInfoBean)
                                        target.interpreter.set("__hchat_finder_media_path", path)
                                        target.interpreter.set("__hchat_finder_talker", talker)
                                        target.interpreter.set("__hchat_finder_sender", senderWxid)
                                        target.interpreter.eval(
                                            "onFinderMediaDownload(__hchat_finder_msg_info, " +
                                                "__hchat_finder_media_path, " +
                                                "__hchat_finder_talker, " +
                                                "__hchat_finder_sender);"
                                        )
                                    }
                                } catch (t: Throwable) {
                                    if (!ScriptPluginCallbackDetector.isMissingCallbackError(t, "onFinderMediaDownload")) {
                                        h.Hchat.utils.HLog.e(
                                            "$TAG 视频号媒体下载回调失败: ${target.name} ${t.message}",
                                            t
                                        )
                                        bridge.log(
                                            target.name,
                                            target.dir,
                                            "视频号媒体下载回调失败: ${t.message}"
                                        )
                                    }
                                }
                            }
                        } finally {
                            runCatching { File(path).delete() }
                        }
                    }
                    tasks[taskKey] = System.currentTimeMillis()
                } catch (t: Throwable) {
                    tasks.remove(taskKey)
                    h.Hchat.utils.HLog.e("$TAG 视频号媒体下载监听任务失败: ${t.message}", t)
                }
            }
        } catch (_: RejectedExecutionException) {
            tasks.remove(taskKey)
            logDropped()
        }
    }

    private fun download(
        currentBridge: ScriptPluginBridge,
        msgInfoBean: ScriptMessageBean,
        media: FinderMediaDownloadSupport.FinderMedia
    ): List<String> {
        val cacheDir = File(currentBridge.scriptDir.parentFile ?: currentBridge.scriptDir, "Cache")
            .apply { if (!isDirectory) mkdirs() }
        val messageId = msgInfoBean.getMsgId().takeIf { it > 0L }
            ?: msgInfoBean.getMsgSvrId().takeIf { it > 0L }
            ?: msgInfoBean.getCreateTime().takeIf { it > 0L }
            ?: System.currentTimeMillis()
        val sender = safeCallbackFilePart(
            msgInfoBean.getSendTalker().ifBlank { msgInfoBean.getSender() }
        )
        val extension = if (media.type == FinderMediaDownloadSupport.MEDIA_TYPE_VIDEO) "mp4" else "jpg"
        return media.items.indices.mapNotNull { index ->
            val file = File(
                cacheDir,
                "Hchat_FinderCallback_${sender}_${messageId}_${index + 1}_" +
                    "${System.currentTimeMillis()}.$extension"
            )
            FinderMediaDownloadSupport.downloadItem(
                currentBridge.hostContext,
                media,
                index,
                file.absolutePath
            )?.takeIf { it.isFile && it.length() > 0L }?.absolutePath
        }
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
            if (timestamp != TASK_RUNNING && now - timestamp >= TASK_DEDUP_WINDOW_MS) {
                tasks.remove(key, timestamp)
            }
        }
        while (true) {
            val previous = tasks.putIfAbsent(taskKey, TASK_RUNNING) ?: return true
            if (previous == TASK_RUNNING) return false
            if (now - previous < TASK_DEDUP_WINDOW_MS) return false
            if (tasks.replace(taskKey, previous, TASK_RUNNING)) return true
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
                h.Hchat.utils.HLog.e("$TAG 视频号下载回调队列已满，已丢弃 $dropped 个事件")
            }
        }
    }
}
