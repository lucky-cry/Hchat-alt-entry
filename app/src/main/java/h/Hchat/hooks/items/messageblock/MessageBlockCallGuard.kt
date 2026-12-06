package h.Hchat.hooks.items.messageblock

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import h.Hchat.hooks.core.FeatureContext
import h.Hchat.hooks.core.HookCallback
import h.Hchat.hooks.core.HookParam
import h.Hchat.hooks.core.HookRegistry
import h.Hchat.utils.HLog
import h.Hchat.utils.KavaReflector
import java.lang.reflect.Method

/** 被屏蔽联系人来电时：静音铃声并结束通话界面。 */
internal object MessageBlockCallGuard {
    private const val TAG = "[Hchat:MessageBlock]"
    private val main = Handler(Looper.getMainLooper())
    private val CALL_UI_CLASSES = listOf(
        "com.tencent.mm.plugin.voip.ui.VideoActivity",
        "com.tencent.mm.ui.chatting.variants.VoipChattingUI"
    )
    @Volatile private var installed = false

    fun install(context: FeatureContext): Boolean {
        if (installed) return true
        var count = 0
        for (className in CALL_UI_CLASSES) {
            val clazz = runCatching { KavaReflector.loadClass(className, context.hostClassLoader()) }.getOrNull() ?: continue
            var hooked = 0
            for (methodName in listOf("onCreate", "onResume", "onNewIntent")) {
                val method = findMethodInHierarchy(clazz, methodName) ?: continue
                val ok = runCatching {
                    HookRegistry.get().hook(KavaReflector.accessible(method) ?: method, object : HookCallback {
                        override fun after(param: HookParam) {
                            val activity = param.thisObject as? Activity ?: return
                            handleCallUi(context, activity)
                        }
                    })
                    true
                }.getOrDefault(false)
                if (ok) hooked++
            }
            if (hooked > 0) count++
        }
        installed = count > 0
        HLog.d("$TAG 通话拦截 Hook 安装: count=" + count)
        return installed
    }

    private fun findMethodInHierarchy(clazz: Class<*>, name: String): Method? {
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            current.declaredMethods.firstOrNull {
                it.name == name && when (name) {
                    "onResume" -> it.parameterTypes.isEmpty()
                    "onNewIntent" -> it.parameterTypes.size == 1 && android.content.Intent::class.java.isAssignableFrom(it.parameterTypes[0])
                    else -> it.parameterTypes.size == 1 && android.os.Bundle::class.java.isAssignableFrom(it.parameterTypes[0])
                }
            }?.let { return it }
            current = current.superclass
        }
        return null
    }

    private fun handleCallUi(context: FeatureContext, activity: Activity) {
        runCatching {
            val settings = MessageBlockSettings(context.hostContext())
            if (!settings.isEnabled()) return
            val extras = activity.intent?.extras
            val candidates = ArrayList<Pair<String, String>>()
            if (extras != null) {
                for (key in extras.keySet()) {
                    val value = extras.get(key) as? String ?: continue
                    candidates.add(key to value)
                }
            }
            HLog.d(
                "$TAG 通话界面: class=" + activity.javaClass.simpleName +
                    " extras=" + candidates.joinToString("; ") { it.first + "=" + it.second }
            )
            val intentTalker = pickTalker(candidates)
            if (intentTalker != null) {
                val blocked = isTalkerBlocked(settings, intentTalker)
                HLog.d("$TAG 通话拦截: talker=" + intentTalker + " blocked=" + blocked + " source=intent")
                if (blocked) {
                    muteRingtone(context.hostContext())
                    activity.finish()
                    HLog.d("$TAG 通话拦截已执行: talker=" + intentTalker)
                }
                return
            }
            // Intent 里没有联系人信息：延迟扫描 Activity 字段/静态状态
            main.postDelayed({
                runCatching { scanActivityForBlocked(settings, activity) }
                    .onFailure { HLog.e("$TAG 通话字段扫描异常", it) }
            }, 600L)
        }.onFailure { HLog.e("$TAG 通话拦截异常", it) }
    }

    private fun scanActivityForBlocked(settings: MessageBlockSettings, activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        val found = LinkedHashMap<String, String>()
        collectStringFields(activity, "this", 0, HashSet(), found)
        val candidates = found.entries
            .map { it.key to it.value }
            .filter { looksLikeTalker(it.second) }
        HLog.d(
            "$TAG 通话字段扫描: strings=" + found.entries.take(20).joinToString("; ") { it.key + "=" + it.value } +
                " candidates=" + candidates.joinToString(",") { it.second }
        )
        val talker = candidates.firstOrNull()?.second ?: return
        val blocked = isTalkerBlocked(settings, talker)
        HLog.d("$TAG 通话拦截: talker=" + talker + " blocked=" + blocked + " source=fields")
        if (!blocked) return
        muteRingtone(activity)
        activity.finish()
        HLog.d("$TAG 通话拦截已执行: talker=" + talker)
    }

    private fun looksLikeTalker(value: String): Boolean {
        val text = value.trim()
        if (text.length < 4 || text.length > 64) return false
        if (text.all { it.isDigit() }) return false
        if (text.any { it.isWhitespace() } || text.contains("/")) return false
        return text.startsWith("wxid_") || text.endsWith("@chatroom") ||
            Regex("^[A-Za-z0-9_-]{6,32}$").matches(text) && !text.startsWith("http")
    }

    private fun collectStringFields(
        target: Any,
        path: String,
        depth: Int,
        visited: MutableSet<Int>,
        out: MutableMap<String, String>
    ) {
        if (depth > 3 || out.size >= 120) return
        if (!visited.add(System.identityHashCode(target))) return
        var current: Class<*>? = target.javaClass
        var level = 0
        while (current != null && current != Any::class.java && level < 6) {
            val fields = runCatching { KavaReflector.declaredFields(current) }.getOrNull() ?: emptyList()
            for (field in fields) {
                runCatching {
                    field.isAccessible = true
                    val value = if (java.lang.reflect.Modifier.isStatic(field.modifiers)) field.get(null) else field.get(target)
                    if (value is String && value.isNotBlank()) {
                        out[path + "." + field.name] = value
                    } else if (value != null && depth < 2 && !value.javaClass.isPrimitive &&
                        !value.javaClass.name.startsWith("java.") && !value.javaClass.isEnum
                    ) {
                        collectStringFields(value, path + "." + field.name, depth + 1, visited, out)
                    }
                }
            }
            current = current.superclass
            level++
        }
    }

    private fun pickTalker(candidates: List<Pair<String, String>>): String? {
        candidates.firstOrNull { it.first.contains("username", true) || it.first.contains("talker", true) || it.first.contains("userName", true) }
            ?.let { return it.second.trim().takeIf(String::isNotBlank) }
        return candidates.map { it.second.trim() }
            .firstOrNull { value ->
                value.startsWith("wxid_") || value.endsWith("@chatroom") ||
                    (value.length in 5..64 && value.none { it.isWhitespace() } &&
                        candidates.any { it.first.contains("user", true) || it.first.contains("talker", true) })
            }
    }

    private fun isTalkerBlocked(settings: MessageBlockSettings, talker: String): Boolean {
        if (talker in settings.quickBlockedTalkers()) return true
        val bindings = settings.bindings()
        val binding = bindings.firstOrNull {
            it.enabled && (it.quickBlockAll || it.typeAll) &&
                (it.targetId == talker || it.targetId == talker.removeSuffix("@chatroom"))
        }
        if (binding != null) return true
        val group = talker.endsWith("@chatroom")
        val rule = if (group) settings.defaultGroupRule() else settings.defaultPrivateRule()
        return rule.enabled && rule.typeAll
    }

    /** 通过系统里微信通话通知的「拒接」动作真正结束通话，并取消悬浮通知。 */
    private fun tryRejectActiveCall(activity: Activity): Boolean {
        return runCatching {
            val manager = activity.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager ?: return false
            val active = manager.activeNotifications ?: return false
            for (status in active) {
                val notification = status.notification ?: continue
                val actions = notification.actions
                val actionTitles = actions?.mapNotNull { it.title?.toString() }.orEmpty()
                val text = buildString {
                    notification.extras?.getCharSequence("android.title")?.let(::append)
                    notification.extras?.getCharSequence("android.text")?.let(::append)
                    notification.tickerText?.let(::append)
                }
                val looksCall = text.contains("语音通话") || text.contains("视频通话") ||
                    actionTitles.any { it.contains("接听") || it.contains("answer", true) }
                HLog.d("$TAG 活动通知: id=" + status.id + " titles=" + actionTitles.joinToString(",") + " text=" + text)
                if (!looksCall) continue
                val decline = actions?.firstOrNull { action ->
                    val title = action.title?.toString().orEmpty()
                    title.contains("挂断") || title.contains("拒接") || title.contains("拒绝") ||
                        title.contains("decline", true) || title.contains("hang", true) || title.contains("end", true)
                }
                if (decline != null) {
                    decline.actionIntent.send()
                    HLog.d("$TAG 已发送拒接动作: title=" + decline.title)
                }
                runCatching { manager.cancel(status.id) }
                HLog.d("$TAG 已取消通话通知: id=" + status.id)
                return true
            }
            false
        }.getOrElse {
            HLog.e("$TAG 拒接通话失败: " + it.message, it)
            false
        }
    }

    /** 结束界面后微信会补发悬浮通知，持续轮询几秒把它点掉。 */
    private fun scheduleRejectRetries(activity: Activity, attempts: Int) {
        if (attempts <= 0 || activity.isDestroyed) return
        main.postDelayed({
            runCatching {
                if (tryRejectActiveCall(activity)) {
                    scheduleRejectRetries(activity, attempts - 1)
                } else {
                    scheduleRejectRetries(activity, attempts - 1)
                }
            }
        }, 600L)
    }

    private fun muteRingtone(context: Context) {
        runCatching {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            val streams = intArrayOf(
                AudioManager.STREAM_RING,
                AudioManager.STREAM_MUSIC,
                AudioManager.STREAM_VOICE_CALL,
                AudioManager.STREAM_SYSTEM
            )
            val muted = ArrayList<Int>()
            for (stream in streams) {
                runCatching {
                    @Suppress("DEPRECATION")
                    audio.setStreamMute(stream, true)
                    muted.add(stream)
                }.onFailure { HLog.d("$TAG 静音流失败: stream=" + stream + " msg=" + it.message) }
            }
            HLog.d("$TAG 通话静音: muted=" + muted.joinToString(","))
            main.postDelayed({
                for (stream in muted) {
                    runCatching {
                        @Suppress("DEPRECATION")
                        audio.setStreamMute(stream, false)
                    }
                }
            }, 12000L)
        }.onFailure { HLog.e("$TAG 通话静音失败: " + it.message, it) }
    }
}
