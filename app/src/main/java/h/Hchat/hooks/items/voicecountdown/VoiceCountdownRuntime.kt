package h.Hchat.hooks.items.voicecountdown

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.core.FeatureContext
import h.Hchat.hooks.core.HookCallback
import h.Hchat.hooks.core.HookParam
import h.Hchat.hooks.core.HookRegistry
import h.Hchat.utils.HLog
import java.lang.ref.WeakReference
import java.lang.reflect.Member
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * 语音播放倒计时运行时。
 *
 * 通过 Hook 框架 MediaPlayer 的播放生命周期感知语音播放，并在当前 Activity 底部浮层显示
 * "剩余 N″"。只跟踪短音频且来源像语音文件（voice2/.amr/.silk），避免影响音乐/视频。
 *
 * 约束：只 Hook framework 方法、不改微信业务逻辑；所有异常只写日志；Overlay 用弱引用并在
 * 暂停/停止/释放/结束时移除。
 */
class VoiceCountdownRuntime(private val context: FeatureContext) {
    @Volatile private var destroyed = false

    private val main = Handler(Looper.getMainLooper())
    private val hooked = Collections.newSetFromMap(ConcurrentHashMap<Member, Boolean>())
    private val sources = Collections.synchronizedMap(WeakHashMap<MediaPlayer, String>())
    private val playbacks = WeakHashMap<MediaPlayer, Playback>()
    private var activePlayer: WeakReference<MediaPlayer>? = null
    private var overlay: TextView? = null
    private var overlayRoot: WeakReference<ViewGroup>? = null
    private var ticker: Runnable? = null
    @Volatile private var installed = false

    init {
        synchronized(liveRuntimes) { liveRuntimes[this] = true }
    }

    private data class Playback(
        val startedAt: Long,
        val durationMs: Int,
        val source: String?
    )

    @Synchronized
    fun install(): Boolean {
        if (destroyed) return true
        if (installed) return true
        if (!VoiceCountdownSettings.enabled(context.hostContext())) {
            HLog.d(TAG + " 功能未开启，跳过安装")
            return true
        }
        val start = hookMethod("start") { player -> onStarted(player) }
        val pause = hookMethod("pause") { player -> onStopped(player, "pause") }
        val stop = hookMethod("stop") { player -> onStopped(player, "stop") }
        val reset = hookMethod("reset") { player -> onStopped(player, "reset") }
        val release = hookMethod("release") { player -> onStopped(player, "release") }
        hookSetDataSource()
        installed = start
        HLog.d(
            TAG + " 安装: start=" + start + " pause=" + pause + " stop=" + stop +
                " reset=" + reset + " release=" + release
        )
        return installed
    }

    fun destroy() {
        destroyed = true
        installed = false
        synchronized(liveRuntimes) { liveRuntimes.remove(this) }
        hideOverlay()
        sources.clear()
        synchronized(playbacks) { playbacks.clear() }
        activePlayer = null
    }

    private fun hookMethod(name: String, onAfter: (MediaPlayer) -> Unit): Boolean {
        val method = runCatching {
            MediaPlayer::class.java.declaredMethods.firstOrNull {
                it.name == name && it.parameterTypes.isEmpty()
            }
        }.getOrNull() ?: run {
            HLog.e(TAG + " Hook 未找到 MediaPlayer." + name)
            return false
        }
        return hook(method) {
            val player = it.thisObject as? MediaPlayer ?: return@hook
            onAfter(player)
        }
    }

    private fun hookSetDataSource() {
        runCatching {
            MediaPlayer::class.java.declaredMethods
                .filter { it.name == "setDataSource" && it.parameterTypes.size == 1 &&
                    it.parameterTypes[0] == String::class.java }
                .forEach { method ->
                    hook(method) {
                        val player = it.thisObject as? MediaPlayer ?: return@hook
                        val path = it.args?.getOrNull(0) as? String ?: return@hook
                        sources[player] = path
                    }
                }
        }.onFailure { HLog.e(TAG + " 安装 setDataSource Hook 失败: " + (it.message ?: ""), it) }
    }

    private fun hook(method: Member, onAfter: (HookParam) -> Unit): Boolean {
        if (method is java.lang.reflect.Method &&
            (Modifier.isAbstract(method.modifiers) || method.declaringClass.isInterface)
        ) return false
        if (!hooked.add(method)) return true
        return runCatching {
            HookRegistry.get().hook(method, object : HookCallback {
                override fun after(param: HookParam) {
                    runCatching { onAfter(param) }.onFailure {
                        HLog.e(TAG + " 回调异常: " + (it.message ?: ""), it)
                    }
                }
            })
            true
        }.getOrElse {
            hooked.remove(method)
            HLog.e(TAG + " Hook 安装失败: " + method + " " + (it.message ?: ""), it)
            false
        }
    }

    private fun onStarted(player: MediaPlayer) {
        if (!VoiceCountdownSettings.enabled(context.hostContext())) return
        val duration = runCatching { player.duration }.getOrDefault(0)
        val source = sources[player]
        if (!VoiceCountdownModel.looksLikeVoice(duration, source)) {
            HLog.d(TAG + " 忽略非语音播放: duration=" + duration + " source=" + (source ?: "null"))
            return
        }
        val playback = Playback(SystemClock.elapsedRealtime(), duration, source)
        synchronized(playbacks) { playbacks[player] = playback }
        activePlayer = WeakReference(player)
        HLog.d(TAG + " 开始倒计时: duration=" + duration + " source=" + (source ?: "null"))
        showOverlay(duration)
        startTicker(player)
    }

    private fun onStopped(player: MediaPlayer, reason: String) {
        val playback = synchronized(playbacks) { playbacks.remove(player) }
        val active = activePlayer?.get()
        if (playback == null || (active != null && active !== player)) {
            hideOverlayIfPlayer(player, reason)
            return
        }
        HLog.d(TAG + " 停止倒计时: reason=" + reason + " source=" + (playback.source ?: "null"))
        activePlayer = null
        hideOverlay()
    }

    private fun hideOverlayIfPlayer(player: MediaPlayer, reason: String) {
        if (activePlayer?.get() === player) {
            HLog.d(TAG + " 停止倒计时: reason=" + reason)
            activePlayer = null
            hideOverlay()
        }
    }

    private fun startTicker(player: MediaPlayer) {
        stopTicker()
        val runnable = object : Runnable {
            override fun run() {
                val playback = synchronized(playbacks) { playbacks[player] } ?: return
                val elapsed = SystemClock.elapsedRealtime() - playback.startedAt
                val remaining = VoiceCountdownModel.remainingMillis(elapsed, playback.durationMs)
                val text = VoiceCountdownModel.formatRemaining(remaining)
                val view = overlay ?: return
                view.text = text
                if (remaining <= 0L) {
                    HLog.d(TAG + " 倒计时结束")
                    onStopped(player, "finished")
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

    private fun showOverlay(durationMs: Int) {
        main.post {
            val activity = runCatching { WeChatApis.currentActivity()?.currentActivity() }.getOrNull()
            if (activity == null || activity.isFinishing || activity.isDestroyed) {
                HLog.d(TAG + " 当前没有可用 Activity，跳过浮层")
                return@post
            }
            val root = activity.window?.decorView as? ViewGroup ?: return@post
            if (overlayRoot?.get() !== root) {
                hideOverlay()
                val pill = TextView(activity).apply {
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    gravity = Gravity.CENTER
                    setPadding(dp(activity, 14), dp(activity, 7), dp(activity, 14), dp(activity, 7))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(activity, 16).toFloat()
                        setColor(0xCC000000.toInt())
                    }
                    text = VoiceCountdownModel.formatRemaining(durationMs.toLong())
                    elevation = dp(activity, 4).toFloat()
                }
                val params = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    bottomMargin = dp(activity, 150)
                }
                root.addView(pill, params)
                overlay = pill
                overlayRoot = WeakReference(root)
            } else {
                overlay?.text = VoiceCountdownModel.formatRemaining(durationMs.toLong())
            }
        }
    }

    private fun hideOverlay() {
        stopTicker()
        main.post {
            val view = overlay ?: return@post
            overlay = null
            overlayRoot = null
            (view.parent as? ViewGroup)?.removeView(view)
        }
    }

    private fun dp(activity: Activity, value: Int): Int =
        (value * activity.resources.displayMetrics.density).toInt()

    @Synchronized
    private fun onSettingsChanged() {
        if (destroyed) return
        if (!VoiceCountdownSettings.enabled(context.hostContext())) {
            HLog.d(TAG + " 设置关闭，隐藏浮层")
            hideOverlay()
            return
        }
        if (!installed) {
            HLog.d(TAG + " 设置开启，补装 Hook")
            install()
        }
    }

    companion object {
        private const val TAG = "[Hchat:VoiceCountdown]"
        private const val TICK_MS = 200L
        private val liveRuntimes =
            Collections.synchronizedMap(WeakHashMap<VoiceCountdownRuntime, Boolean>())

        /** 设置页保存后通知运行时补装/停止。 */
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
