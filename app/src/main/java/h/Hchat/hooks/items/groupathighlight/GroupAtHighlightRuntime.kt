package h.Hchat.hooks.items.groupathighlight

import android.graphics.Color
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.view.View
import android.widget.TextView
import h.Hchat.dexkit.DexMethodCache
import h.Hchat.dexkit.locators.ChatLocators
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.core.FeatureContext
import h.Hchat.hooks.core.HookCallback
import h.Hchat.hooks.core.HookParam
import h.Hchat.hooks.core.HookRegistry
import h.Hchat.utils.HLog
import h.Hchat.utils.KavaReflector
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/** 群聊消息正文里的 @昵称 文字高亮。 */
internal class GroupAtHighlightRuntime(
    private val context: FeatureContext,
    private val logger: (String, Throwable?) -> Unit
) {
    private val hostContext = context.hostContext()
    private val methodPrefs = DexMethodCache.prefs(hostContext, "Hchat_group_at_highlight_method_cache")
    private val rootFieldCache = ConcurrentHashMap<Class<*>, Field>()
    private val applied = Collections.synchronizedMap(WeakHashMap<TextView, String>())
    private val bodyViewId by lazy {
        hostContext.resources.getIdentifier(MESSAGE_BODY_VIEW_RESOURCE, "id", HOST_PACKAGE)
    }
    @Volatile private var installed = false
    @Volatile private var loggedFirstApply = false

    fun install(): Boolean {
        if (installed) return true
        val method = locateAdapterBindMethod()
        if (method == null) {
            HLog.e(TAG + " 定位聊天消息绑定方法失败")
            return false
        }
        return runCatching {
            HookRegistry.get().hook(method, object : HookCallback {
                override fun after(param: HookParam) {
                    runCatching { applyHighlight(param) }.onFailure {
                        logger("群聊@高亮渲染异常", it)
                    }
                }
            })
            installed = true
            HLog.d(TAG + " installed: " + method.toGenericString())
            true
        }.getOrElse {
            logger("群聊@高亮 Hook 安装失败", it)
            false
        }
    }

    private fun applyHighlight(param: HookParam) {
        if (!GroupAtHighlightSettings.isEnabled(hostContext)) return
        val holder = param.args?.getOrNull(0) ?: return
        val root = findRootView(holder) ?: return
        val textView = findBodyTextView(root) ?: return
        val current = textView.text ?: return
        val raw = current.toString()
        if (raw.isEmpty()) return
        if (!raw.contains('@')) {
            clearSpans(textView, current)
            return
        }
        val talker = WeChatApis.chatPage()?.currentTalker().orEmpty()
        if (!isGroupTalker(talker)) {
            clearSpans(textView, current)
            return
        }
        val ranges = mentionRanges(raw)
        if (ranges.isEmpty()) return
        val builder = SpannableStringBuilder(current)
        builder.getSpans(0, builder.length, AtMentionSpan::class.java).forEach { builder.removeSpan(it) }
        val color = highlightColor()
        ranges.forEach { range ->
            builder.setSpan(
                AtMentionSpan(color),
                range.first,
                range.last + 1,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        applied[textView] = raw
        textView.setText(builder, TextView.BufferType.SPANNABLE)
        if (!loggedFirstApply) {
            loggedFirstApply = true
            HLog.d(TAG + " first apply: talker=" + talker + " mentions=" + ranges.size)
        }
    }

    private fun clearSpans(textView: TextView, text: CharSequence) {
        if (text !is Spanned) return
        if (text.getSpans(0, text.length, AtMentionSpan::class.java).isEmpty()) return
        val builder = SpannableStringBuilder(text)
        builder.getSpans(0, builder.length, AtMentionSpan::class.java).forEach { builder.removeSpan(it) }
        applied.remove(textView)
        textView.setText(builder, TextView.BufferType.SPANNABLE)
    }

    private fun highlightColor(): Int = if (isDarkMode()) {
        DARK_HIGHLIGHT_COLOR
    } else {
        LIGHT_HIGHLIGHT_COLOR
    }

    private fun isDarkMode(): Boolean {
        val mode = hostContext.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK
        return mode == android.content.res.Configuration.UI_MODE_NIGHT_YES
    }

    /** 群消息里 @昵称 的片段；先按微信分隔符 \\u2005 精确匹配，再退回普通空白分隔。 */
    private fun mentionRanges(raw: String): List<IntRange> {
        val strict = STRICT_MENTION_REGEX.findAll(raw).map { it.range }.toList()
        if (strict.isNotEmpty()) return strict
        return FALLBACK_MENTION_REGEX.findAll(raw).map { it.range }.toList()
    }

    private fun findBodyTextView(root: View): TextView? {
        if (bodyViewId == 0) return null
        return runCatching { root.findViewById<TextView>(bodyViewId) }.getOrNull()
    }

    private fun findRootView(holder: Any): View? {
        (KavaReflector.readField(holder, "itemView") as? View)?.let { return it }
        var current: Class<*>? = holder.javaClass
        while (current != null && current != Any::class.java) {
            val field = rootFieldCache[current] ?: KavaReflector.declaredFields(current).firstOrNull {
                it.name == "itemView" || it.type == View::class.java
            }
            if (field != null) {
                rootFieldCache[current] = field
                return KavaReflector.readField(field, holder) as? View
            }
            current = current.superclass
        }
        return null
    }

    private fun locateAdapterBindMethod(): Method? {
        val cacheKey = DexMethodCache.runtimeKey(hostContext, context.hostClassLoader())
            .takeIf { it.isNotBlank() }
            ?.let { it + "|" + CACHE_SCHEMA }
            .orEmpty()
        DexMethodCache.load(methodPrefs, cacheKey, context.hostClassLoader(), CACHE_ADAPTER_BIND)
            ?.takeIf { isAdapterBindCandidate(it) }
            ?.let { return it }
        val matches = findMethodsByStrings("MicroMsg.ChattingDataAdapterV3", "_onBindViewHolder[", "msgInfo")
            .ifEmpty { findMethodsByStrings("MicroMsg.ChattingDataAdapterV3", "holder", "itemView") }
        val method = matches.firstOrNull { isAdapterBindCandidate(it) }
        if (method != null) {
            DexMethodCache.save(methodPrefs, cacheKey, CACHE_ADAPTER_BIND, method)
        } else {
            DexMethodCache.clear(methodPrefs, cacheKey, CACHE_ADAPTER_BIND)
        }
        return method
    }

    private fun findMethodsByStrings(vararg strings: String): List<Method> {
        return runCatching {
            ChatLocators.findMethodsByStrings(context, *strings)
        }.getOrElse {
            HLog.e(TAG + " 定位聊天消息绑定方法异常: " + it.message)
            emptyList()
        }
    }

    private fun isAdapterBindCandidate(method: Method): Boolean {
        val types = method.parameterTypes
        return types.size == 2 && types[1] == Integer.TYPE &&
            isLikelyViewHolderClass(types[0])
    }

    private fun isLikelyViewHolderClass(clazz: Class<*>?): Boolean {
        if (clazz == null) return false
        return runCatching {
            val rvHolder = context.hostClassLoader()
                .loadClass("androidx.recyclerview.widget.RecyclerView" + "$" + "ViewHolder")
            rvHolder.isAssignableFrom(clazz)
        }.getOrDefault(false) || findRootField(clazz) != null || run {
            var current: Class<*>? = clazz
            while (current != null && current != Any::class.java) {
                if (KavaReflector.declaredFields(current).any { it.type == View::class.java }) return true
                current = current.superclass
            }
            false
        }
    }

    private fun findRootField(clazz: Class<*>): Field? {
        rootFieldCache[clazz]?.let { return it }
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            val field = KavaReflector.declaredFields(current).firstOrNull {
                it.name == "itemView" || it.type == View::class.java
            }
            if (field != null) {
                rootFieldCache[clazz] = field
                return field
            }
            current = current.superclass
        }
        return null
    }

    private fun isGroupTalker(talker: String): Boolean =
        talker.endsWith("@chatroom") || talker.endsWith("@im.chatroom")

    private class AtMentionSpan(color: Int) : ForegroundColorSpan(color)

    companion object {
        private const val TAG = "[Hchat:GroupAtHighlight]"
        private const val HOST_PACKAGE = "com.tencent.mm"
        private const val MESSAGE_BODY_VIEW_RESOURCE = "bkl"
        private const val CACHE_ADAPTER_BIND = "adapter_bind"
        private const val CACHE_SCHEMA = "v1"
        private val LIGHT_HIGHLIGHT_COLOR = Color.rgb(0xE6, 0x43, 0x40)
        private val DARK_HIGHLIGHT_COLOR = Color.rgb(0xFF, 0x7A, 0x6E)
        private val STRICT_MENTION_REGEX = Regex("@[^@\\u2005\\n]{1,40}(?=\\u2005)")
        private val FALLBACK_MENTION_REGEX = Regex("(?<![A-Za-z0-9._%+-])@[^@\\s\\u2005\\n]{1,40}")
    }
}
