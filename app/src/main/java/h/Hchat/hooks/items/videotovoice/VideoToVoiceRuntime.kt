package h.Hchat.hooks.items.videotovoice

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.MediaMetadataRetriever
import android.os.Handler
import android.os.Looper
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.api.message.SingleMessageMenuLocator
import h.Hchat.hooks.api.model.WeChatMessageTypes
import h.Hchat.hooks.core.FeatureContext
import h.Hchat.hooks.core.HookCallback
import h.Hchat.hooks.core.HookParam
import h.Hchat.hooks.core.HookRegistry
import h.Hchat.hooks.items.selectedmessages.SelectedMessageSnapshot
import h.Hchat.utils.HLog
import h.Hchat.utils.KavaReflector
import java.io.File
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.Executors

/** 视频转语音：长按聊天里的视频消息，把视频声音转成语音消息发到当前聊天。 */
internal class VideoToVoiceRuntime(
    private val context: FeatureContext,
    private val logger: (String, Throwable?) -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "Hchat-VideoToVoice").apply { isDaemon = true }
    }
    private val hookedMethods = Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<Method, Boolean>())
    private val bindings = Collections.synchronizedMap(WeakHashMap<MenuItem, VideoBinding>())
    private val bindingsByGroup = Collections.synchronizedMap(WeakHashMap<Int, VideoBinding>())

    @Synchronized
    fun install(): Boolean {
        val createHooked = SingleMessageMenuLocator.menuCreateMethods(context, logger).count { method ->
            hook(method, object : HookCallback {
                override fun after(param: HookParam) {
                    addMenu(param)
                }
            })
        }
        val clickHooked = SingleMessageMenuLocator.menuClickMethods(context, logger).count { method ->
            hook(method, object : HookCallback {
                override fun before(param: HookParam) {
                    handleClick(param)
                }
            })
        }
        if (createHooked <= 0) logger("视频转语音菜单创建Hook未安装", null)
        if (clickHooked <= 0) logger("视频转语音菜单点击Hook未安装", null)
        return createHooked > 0 && clickHooked > 0
    }

    fun destroy() {
        bindings.clear()
        bindingsByGroup.clear()
        executor.shutdownNow()
    }

    private fun hook(method: Method, callback: HookCallback): Boolean {
        if (Modifier.isAbstract(method.modifiers) || method.declaringClass.isInterface) return false
        if (!hookedMethods.add(method)) return true
        return runCatching {
            HookRegistry.get().hook(KavaReflector.accessible(method) ?: method, callback)
            true
        }.getOrElse {
            hookedMethods.remove(method)
            logger("视频转语音Hook安装失败: " + method.toGenericString(), it)
            false
        }
    }

    private fun addMenu(param: HookParam) {
        bindings.clear()
        bindingsByGroup.clear()
        val args = param.args ?: return
        val menu = args.getOrNull(0) ?: return
        val view = args.getOrNull(1) as? View ?: return
        val nativeMessage = resolveNativeMessage(view.tag) ?: return
        if (nativeMessageType(nativeMessage) != WeChatMessageTypes.VIDEO) return
        val groupId = readMenuGroupId(menu)
        if (findMenuItem(menu, MENU_ITEM_ID) != null) return
        val item = addTextMenuItem(menu, groupId, MENU_ITEM_ID, MENU_TITLE) ?: return
        val binding = VideoBinding(nativeMessage, WeakReference(view))
        bindings[item] = binding
        bindingsByGroup[groupId] = binding
    }

    private fun handleClick(param: HookParam) {
        val item = param.args?.firstNotNullOfOrNull { it as? MenuItem } ?: return
        if (item.itemId != MENU_ITEM_ID) return
        val binding = bindings.remove(item) ?: bindingsByGroup.remove(item.groupId) ?: return
        bindings.clear()
        bindingsByGroup.clear()
        val activity = findActivity(binding.view.get()?.context)
            ?: (WeChatApis.currentActivity()?.currentActivity() as? Activity)
        val snapshot = runCatching { SelectedMessageSnapshot.fromNative(binding.nativeMessage) }.getOrNull()
        if (snapshot == null) {
            toast(activity, "无法读取该视频消息")
            return
        }
        val talker = snapshot.sourceTalker.ifBlank {
            WeChatApis.chatPage()?.currentTalker().orEmpty()
        }
        if (talker.isBlank()) {
            toast(activity, "请先打开一个聊天")
            return
        }
        executor.execute {
            val videoPath = resolveVideoPath(snapshot)
            if (videoPath.isBlank()) {
                toastMain(activity, "无法定位视频文件，请先播放一次该视频")
                return@execute
            }
            val durationMs = videoDurationMillis(videoPath, snapshot.videoDurationSeconds)
            if (durationMs <= 0) {
                toastMain(activity, "视频没有可用的音频")
                return@execute
            }
            if (durationMs > MAX_VOICE_MILLIS) {
                toastMain(activity, "视频超过 60 秒，微信语音最长支持 60 秒")
                return@execute
            }
            val ok = runCatching {
                WeChatApis.media()?.sendVoice(talker, videoPath, durationMs) == true
            }.getOrElse {
                logger("视频转语音发送异常", it)
                false
            }
            HLog.d("$TAG 视频转语音: talker=" + talker + " durationMs=" + durationMs + " ok=" + ok + " path=" + videoPath)
            toastMain(activity, if (ok) "已转为语音发送" else "视频转语音失败")
        }
    }

    private fun resolveVideoPath(snapshot: SelectedMessageSnapshot): String {
        val candidates = listOf(snapshot.retransmit?.fileName.orEmpty(), snapshot.imagePath)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
        candidates.firstOrNull { File(it).isFile }?.let { return File(it).absolutePath }
        val videos = WeChatApis.media()?.videos() ?: return ""
        return candidates.firstNotNullOfOrNull { token ->
            videos.resolvePathToken(token).takeIf { it.isNotBlank() }
        }.orEmpty()
    }

    private fun videoDurationMillis(path: String, fallbackSeconds: Int): Int {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            val raw = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val millis = raw?.toLongOrNull() ?: 0L
            when {
                millis > 0L -> millis.toInt()
                fallbackSeconds > 0 -> fallbackSeconds * 1000
                else -> 0
            }
        } catch (throwable: Throwable) {
            if (fallbackSeconds > 0) fallbackSeconds * 1000 else 0
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun toast(activity: Activity?, text: String) {
        toastMain(activity, text)
    }

    private fun toastMain(activity: Activity?, text: String) {
        main.post {
            val target = activity ?: (WeChatApis.currentActivity()?.currentActivity() as? Activity)
            if (target != null && !target.isFinishing && !target.isDestroyed) {
                Toast.makeText(target, text, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun findActivity(context: Context?): Activity? {
        var current = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return current as? Activity
    }

    private fun findMenuItem(menu: Any, itemId: Int): MenuItem? =
        KavaReflector.invokeMethod(menu, "findItem", itemId) as? MenuItem

    private fun readMenuGroupId(menu: Any): Int {
        val size = (KavaReflector.invokeMethod(menu, "size") as? Number)?.toInt() ?: 0
        for (index in 0 until size) {
            val item = KavaReflector.invokeMethod(menu, "getItem", index) as? MenuItem ?: continue
            return item.groupId
        }
        return 0
    }

    private fun addTextMenuItem(menu: Any, groupId: Int, itemId: Int, title: String): MenuItem? {
        val added = KavaReflector.invokeMethod(menu, "add", groupId, itemId, 0, title)
            ?: KavaReflector.invokeMethod(menu, "add", groupId, itemId, 0, title as CharSequence)
        if (added is MenuItem) return added
        if (added != null) return findMenuItem(menu, itemId)
        val fallback = KavaReflector.invokeMethod(menu, "f", itemId, title)
            ?: KavaReflector.invokeMethod(menu, "f", itemId, title as CharSequence)
        return (fallback as? MenuItem) ?: findMenuItem(menu, itemId)
    }

    private fun resolveNativeMessage(source: Any?): Any? {
        val tag = if (source is View) source.tag else source ?: return null
        if (isNativeMessageClass(tag.javaClass) && messageId(tag) > 0L) return tag
        var current: Class<*>? = tag.javaClass
        while (current != null && current != Any::class.java) {
            for (field in KavaReflector.declaredFields(current)) {
                if (KavaReflector.isStatic(field) || !isNativeMessageClass(field.type)) continue
                val value = KavaReflector.readField(field, tag) ?: continue
                if (messageId(value) > 0L) return value
            }
            current = current.superclass
        }
        current = tag.javaClass
        while (current != null && current != Any::class.java) {
            for (method in KavaReflector.declaredMethods(current)) {
                if (KavaReflector.isStatic(method) || method.parameterTypes.isNotEmpty()) continue
                if (!isNativeMessageClass(method.returnType)) continue
                val value = KavaReflector.invoke(method, tag) ?: continue
                if (messageId(value) > 0L) return value
            }
            current = current.superclass
        }
        return null
    }

    private fun isNativeMessageClass(clazz: Class<*>): Boolean =
        clazz.name.startsWith("com.tencent.mm.storage.")

    private fun nativeMessageType(message: Any): Int? {
        val type = (KavaReflector.invokeMethod(message, "getType") as? Number)?.toInt()
            ?: (KavaReflector.readField(message, "field_type") as? Number)?.toInt()
            ?: return null
        return WeChatMessageTypes.normalize(type)
    }

    private fun messageId(message: Any): Long {
        val method = KavaReflector.declaredMethods(message.javaClass).firstOrNull { candidate ->
            candidate.parameterTypes.isEmpty() &&
                candidate.name in setOf("getMsgId", "getMsgID", "getId") &&
                (candidate.returnType == java.lang.Long.TYPE || candidate.returnType == java.lang.Long::class.java)
        }
        if (method != null) {
            (KavaReflector.invoke(method, message) as? Number)?.toLong()?.let { return it }
        }
        for (name in arrayOf("field_msgId", "msgId", "msgID")) {
            (KavaReflector.readField(message, name) as? Number)?.toLong()?.let { return it }
        }
        return 0L
    }

    private data class VideoBinding(val nativeMessage: Any, val view: WeakReference<View>)

    companion object {
        const val TAG = "[Hchat:VideoToVoice]"
        private const val MENU_ITEM_ID = 0x7A2001
        private const val MENU_TITLE = "转语音发送"
        private const val MAX_VOICE_MILLIS = 60_000
    }
}
