package h.Hchat.hooks.items.voicecountdown

import android.app.Activity
import android.graphics.drawable.AnimationDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import h.Hchat.dexkit.locators.VoiceCountdownLocators
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.core.FeatureContext
import h.Hchat.hooks.core.HookCallback
import h.Hchat.hooks.core.HookParam
import h.Hchat.hooks.core.HookRegistry
import h.Hchat.utils.HLog
import java.io.File
import java.lang.ref.WeakReference
import java.lang.reflect.Member
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * 语音播放倒计时运行时。
 *
 * 微信聊天语音并不走系统 MediaPlayer，而是 MicroMsg.SceneVoicePlayer。这里通过 DexKit 定位
 * 其播放/停止/暂停入口（定位逻辑在 dexkit/locators，运行时不直接调用 DexKit），播放时直接
 * 把语音气泡上的时长文本改成剩余秒数，停止/暂停/结束时恢复原始文本。
 */
class VoiceCountdownRuntime(private val context: FeatureContext) {
    @Volatile private var destroyed = false
    @Volatile private var installed = false
    @Volatile private var activeSource: String? = null

    private val main = Handler(Looper.getMainLooper())
    private val hooked = Collections.newSetFromMap(ConcurrentHashMap<Member, Boolean>())
    private var bubbleView: WeakReference<TextView>? = null
    private var bubbleOriginalText: String? = null
    private var bubbleAppliedText: String? = null
    @Volatile private var activeDurationMs: Int = 0
    private var ticker: Runnable? = null

    init {
        synchronized(liveRuntimes) { liveRuntimes[this] = true }
    }

    @Synchronized
    fun install(): Boolean {
        if (destroyed || installed) return true
        if (!VoiceCountdownSettings.enabled(context.hostContext())) {
            HLog.d(TAG + " 功能未开启，跳过安装")
            return true
        }
        val members = runCatching { VoiceCountdownLocators.findVoicePlayerMembers(context) }
            .getOrElse {
                HLog.e(TAG + " 定位语音播放器异常: " + (it.message ?: ""), it)
                null
            }
        if (members == null) {
            HLog.e(TAG + " 定位语音播放器失败（MicroMsg.SceneVoicePlayer 播放入口未找到）")
            return false
        }
        val start = hook(members.start) { param -> onPlayStart(param) }
        val stop = members.stop?.let { hook(it) { onPlayStop("stop") } } ?: false
        val pause = members.pause?.let { method ->
            hook(method) { param ->
                val result = param.result as? Boolean
                if (result != false) onPlayStop("pause")
            }
        } ?: false
        val resume = members.resume?.let { method ->
            hook(method) { param ->
                val result = param.result as? Boolean
                if (result != false) onPlayResume()
            }
        } ?: false
        installed = start
        HLog.d(
            TAG + " 安装: start=" + start + " stop=" + stop + " pause=" + pause +
                " resume=" + resume + " player=" + members.start.declaringClass.name
        )
        return installed
    }

    fun destroy() {
        destroyed = true
        installed = false
        synchronized(liveRuntimes) { liveRuntimes.remove(this) }
        restoreBubble()
    }

    private fun hook(member: Member, onAfter: (HookParam) -> Unit): Boolean {
        if (member is java.lang.reflect.Method &&
            (Modifier.isAbstract(member.modifiers) || member.declaringClass.isInterface)
        ) return false
        if (!hooked.add(member)) return true
        return runCatching {
            HookRegistry.get().hook(member, object : HookCallback {
                override fun after(param: HookParam) {
                    runCatching { onAfter(param) }.onFailure {
                        HLog.e(TAG + " 回调异常: " + (it.message ?: ""), it)
                    }
                }
            })
            true
        }.getOrElse {
            hooked.remove(member)
            HLog.e(TAG + " Hook 安装失败: " + member + " " + (it.message ?: ""), it)
            false
        }
    }

    private fun onPlayStart(param: HookParam) {
        if (!VoiceCountdownSettings.enabled(context.hostContext())) return
        val result = param.result as? Boolean
        if (result == false) return
        val args = param.args ?: return
        val raw = args.getOrNull(0) as? String ?: return
        if (raw.isBlank()) return
        activeSource = raw
        // 时长解析可能要读 DB / 解码文件头，放到后台线程，避免卡聊天页。
        val token = raw
        Thread({
            val duration = resolveDuration(raw)
            main.post {
                if (destroyed || activeSource != token) return@post
                if (duration <= 0) {
                    HLog.d(TAG + " 忽略播放（无法确定语音时长）: file=" + raw)
                    return@post
                }
                HLog.d(TAG + " 开始倒计时: file=" + raw + " duration=" + duration)
                activeDurationMs = duration
                bindBubble(duration)
                startTicker(duration)
            }
        }, "Hchat-VoiceCountdown").apply { isDaemon = true }.start()
    }

    private fun onPlayStop(reason: String) {
        if (activeSource == null) return
        HLog.d(TAG + " 停止倒计时: reason=" + reason + " file=" + activeSource)
        activeSource = null
        restoreBubble()
    }

    private fun onPlayResume() {
        val source = activeSource ?: return
        Thread({
            val duration = resolveDuration(source)
            main.post {
                if (destroyed || activeSource != source || duration <= 0) return@post
                HLog.d(TAG + " 恢复倒计时: file=" + source + " duration=" + duration)
                activeDurationMs = duration
                bindBubble(duration)
                startTicker(duration)
            }
        }, "Hchat-VoiceCountdown").apply { isDaemon = true }.start()
    }

    private fun resolveDuration(fileName: String): Int {
        val baseName = runCatching { File(fileName).name }.getOrNull().orEmpty()
        val candidates = buildList {
            add(fileName)
            if (baseName.isNotBlank() && baseName != fileName) add(baseName)
            if (baseName.startsWith("msg_amr_")) add(baseName.removePrefix("msg_amr_"))
            if (baseName.startsWith("msg_")) add(baseName.removePrefix("msg_"))
            baseName.substringBeforeLast('.').takeIf { it.isNotBlank() }?.let(::add)
        }
        val fromStore = candidates.firstNotNullOfOrNull { name ->
            runCatching { WeChatApis.media()?.voices()?.storedDurationMillis(name) }
                .getOrNull()
                ?.takeIf { it in MIN_DURATION_MS..VoiceCountdownModel.MAX_VOICE_DURATION_MS }
        }
        if (fromStore != null) {
            HLog.d(TAG + " 时长来源=voiceStore duration=" + fromStore)
            return fromStore
        }
        HLog.d(TAG + " 时长库未命中: candidates=" + candidates.joinToString("|"))
        val file = File(fileName)
        HLog.d(TAG + " 文件检查: exists=" + file.isFile + " size=" + (if (file.isFile) file.length() else 0L))
        if (!file.isFile) return 0
        // 1) 直接解析 AMR 帧头，不依赖系统解码器。
        val amr = runCatching {
            val limit = minOf(file.length(), 2L * 1024L * 1024L).toInt()
            file.inputStream().use { input ->
                val buffer = ByteArray(limit)
                var read = 0
                while (read < limit) {
                    val count = input.read(buffer, read, limit - read)
                    if (count <= 0) break
                    read += count
                }
                VoiceCountdownModel.amrDurationMillis(buffer.copyOf(read))
            }
        }.getOrNull()
        if (amr != null) {
            HLog.d(TAG + " 时长来源=amrHeader duration=" + amr)
            return amr
        }
        // 2) 再试系统解码器（mp3 等非 AMR 语音）。
        val mediaDuration = runCatching {
            val player = android.media.MediaPlayer()
            try {
                player.setDataSource(file.absolutePath)
                player.prepare()
                player.duration
            } finally {
                runCatching { player.release() }
            }
        }.onFailure {
            HLog.d(TAG + " 系统解码器读取失败: " + (it.message ?: ""))
        }.getOrNull()
        if (mediaDuration != null && mediaDuration in MIN_DURATION_MS..VoiceCountdownModel.MAX_VOICE_DURATION_MS) {
            HLog.d(TAG + " 时长来源=fileDecoder duration=" + mediaDuration)
            return mediaDuration
        }
        val estimated = VoiceCountdownModel.estimatedAmrDurationMillis(file.length())
        if (estimated != null) {
            HLog.d(TAG + " 时长来源=estimate duration=" + estimated + " size=" + file.length())
            return estimated
        }
        return 0
    }

    private fun startTicker(durationMs: Int) {
        stopTicker()
        val startedAt = SystemClock.elapsedRealtime()
        val runnable = object : Runnable {
            override fun run() {
                if (destroyed || activeSource == null) return
                val elapsed = SystemClock.elapsedRealtime() - startedAt
                val remaining = VoiceCountdownModel.remainingMillis(elapsed, durationMs)
                updateBubble(remaining)
                if (remaining <= 0L) {
                    HLog.d(TAG + " 倒计时结束")
                    onPlayStop("finished")
                    return
                }
                main.postDelayed(this, TICK_MS)
            }
        }
        ticker = runnable
        main.postDelayed(runnable, TICK_MS)
    }

    private fun stopTicker() {
        ticker?.let { main.removeCallbacks(it) }
        ticker = null
    }

    /** 找到正在播放的语音气泡里的时长 TextView，接管其文本。 */
    private fun bindBubble(durationMs: Int) {
        main.post {
            val activity = findCurrentActivity()
            if (activity == null || activity.isFinishing || activity.isDestroyed) {
                HLog.d(TAG + " 找不到 Activity，无法定位语音气泡")
                return@post
            }
            val target = findPlayingVoiceDurationView(activity)
            if (target == null) {
                HLog.d(TAG + " 未找到正在播放的语音气泡")
                return@post
            }
            bubbleOriginalText = target.text?.toString()
            bubbleView = WeakReference(target)
            bubbleAppliedText = VoiceCountdownModel.formatBubbleRemaining(durationMs.toLong())
            target.text = bubbleAppliedText
            HLog.d(
                TAG + " 已接管语音气泡时长: view=" + target.javaClass.name +
                    " original=" + bubbleOriginalText + " duration=" + durationMs
            )
        }
    }

    private fun updateBubble(remainingMs: Long) {
        val view = bubbleView?.get()
        if (view == null || !view.isAttachedToWindow) {
            bubbleView = null
            val duration = activeDurationMs
            if (activeSource != null && duration > 0) bindBubble(duration)
            return
        }
        val text = VoiceCountdownModel.formatBubbleRemaining(remainingMs)
        if (view.text?.toString() != text) view.text = text
        bubbleAppliedText = text
    }

    /** 停止/暂停时恢复气泡原始时长文本，避免复用行残留。 */
    private fun restoreBubble() {
        main.post {
            val view = bubbleView?.get()
            val original = bubbleOriginalText
            val applied = bubbleAppliedText
            bubbleView = null
            bubbleOriginalText = null
            bubbleAppliedText = null
            if (view == null || original == null) return@post
            if (view.isAttachedToWindow && (applied == null || view.text?.toString() == applied)) {
                view.text = original
            }
        }
    }

    /** 遍历聊天页，找到“正在播放”的那一行语音，返回其显示时长的 TextView。 */
    private fun findPlayingVoiceDurationView(activity: Activity): TextView? {
        val root = activity.window?.decorView as? ViewGroup ?: return null
        val rows = ArrayList<View>()
        collectChatRows(root, rows, 0)
        var durationViews = 0
        val fallback = ArrayList<TextView>()
        for (row in rows) {
            val texts = ArrayList<TextView>()
            collectDurationTextViews(row, texts, 0)
            if (texts.isEmpty()) continue
            durationViews += texts.size
            if (hasPlayingIndicator(row, 0)) return texts.first()
            fallback.addAll(texts)
        }
        HLog.d(TAG + " 语音气泡探测: rows=" + rows.size + " durationViews=" + durationViews + " playingRows=0")
        // 只有唯一候选时才接管，避免改到别的语音气泡。
        return fallback.singleOrNull()
    }

    private fun collectChatRows(view: View, rows: MutableList<View>, depth: Int) {
        if (depth > 40) return
        if (view is ViewGroup) {
            if (isRecyclerView(view)) {
                for (index in 0 until view.childCount) rows.add(view.getChildAt(index))
                return
            }
            for (index in 0 until view.childCount) {
                collectChatRows(view.getChildAt(index), rows, depth + 1)
            }
        }
    }

    private fun isRecyclerView(view: View): Boolean {
        var type: Class<*>? = view.javaClass
        while (type != null) {
            if (type.name.contains("RecyclerView")) return true
            type = type.superclass
        }
        return false
    }

    private fun collectDurationTextViews(view: View, result: MutableList<TextView>, depth: Int) {
        if (depth > 20) return
        if (view is TextView) {
            val text = view.text?.toString().orEmpty()
            if (DURATION_TEXT.matches(text)) result.add(view)
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                collectDurationTextViews(view.getChildAt(index), result, depth + 1)
            }
        }
    }

    private fun hasPlayingIndicator(view: View, depth: Int): Boolean {
        if (depth > 20) return false
        if (view.animation != null) return true
        val drawable = when (view) {
            is ImageView -> view.drawable
            else -> view.background
        }
        if (drawable is AnimationDrawable && drawable.isRunning) return true
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                if (hasPlayingIndicator(view.getChildAt(index), depth + 1)) return true
            }
        }
        return false
    }

    private fun findCurrentActivity(): Activity? {
        runCatching { WeChatApis.currentActivity()?.currentActivity() as? Activity }
            .getOrNull()
            ?.takeIf { !it.isFinishing && !it.isDestroyed }
            ?.let { return it }
        // WeChatApis 的当前 Activity 在部分入口未初始化，直接读 ActivityThread 的 mActivities。
        return runCatching {
            val threadClass = Class.forName("android.app.ActivityThread")
            val thread = threadClass.getMethod("currentActivityThread").invoke(null)
            val field = threadClass.getDeclaredField("mActivities").apply { isAccessible = true }
            val map = field.get(thread) as? Map<*, *> ?: return@runCatching null
            map.values.asSequence().mapNotNull { record ->
                record ?: return@mapNotNull null
                val recordClass = record.javaClass
                val pausedField = runCatching {
                    recordClass.getDeclaredField("paused").apply { isAccessible = true }
                }.getOrNull()
                val paused = (pausedField?.get(record) as? Boolean) ?: false
                val activityField = recordClass.getDeclaredField("activity").apply { isAccessible = true }
                val activity = activityField.get(record) as? Activity ?: return@mapNotNull null
                if (paused || activity.isFinishing || activity.isDestroyed) null else activity
            }.firstOrNull()
        }.getOrNull()
    }

    @Synchronized
    private fun onSettingsChanged() {
        if (destroyed) return
        if (!VoiceCountdownSettings.enabled(context.hostContext())) {
            HLog.d(TAG + " 设置关闭，隐藏浮层")
            activeSource = null
            restoreBubble()
            return
        }
        if (!installed) {
            HLog.d(TAG + " 设置开启，补装 Hook")
            install()
        }
    }

    companion object {
        private val DURATION_TEXT = Regex("^\\s*\\d{1,3}\\s*[\u2033\"]\\s*$")
        private const val TAG = "[Hchat:VoiceCountdown]"
        private const val TICK_MS = 200L
        private const val MIN_DURATION_MS = 500
        private val liveRuntimes =
            Collections.synchronizedMap(WeakHashMap<VoiceCountdownRuntime, Boolean>())

        fun notifySettingsChanged() {
            val snapshot = synchronized(liveRuntimes) { liveRuntimes.keys.toList() }
            Handler(Looper.getMainLooper()).post {
                snapshot.forEach { runtime ->
                    runCatching { runtime.onSettingsChanged() }.onFailure {
                        HLog.e(TAG + " 设置变更处理异常: " + (it.message ?: ""), it)
                    }
                }
            }
        }
    }
}
