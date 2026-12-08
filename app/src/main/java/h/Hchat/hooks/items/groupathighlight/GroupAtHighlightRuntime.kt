package h.Hchat.hooks.items.groupathighlight

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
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
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.IdentityHashMap
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * 群聊 @ 高亮。
 *
 * 8.0.80 群聊正文由微信 X2C 自定义渲染，正文文本不在 TextView.getText() 里，
 * 无法通过 Span 着色；因此主效果是给含 @ 的整条消息加左侧高亮色条，
 * 同时对仍能拿到文本的引用预览做 @ 文字高亮。
 */
internal class GroupAtHighlightRuntime(
    private val context: FeatureContext,
    private val logger: (String, Throwable?) -> Unit
) {
    private val hostContext = context.hostContext()
    private val methodPrefs = DexMethodCache.prefs(hostContext, "Hchat_group_at_highlight_method_cache")
    private val rootFieldCache = ConcurrentHashMap<Class<*>, Field>()
    private val markerApplied = Collections.synchronizedMap(WeakHashMap<View, Drawable?>())
    private val nativeMessageCache = Collections.synchronizedMap(WeakHashMap<Any, WeakReference<Any>>())
    private val itemMethodCache = ConcurrentHashMap<Class<*>, Method>()
    private val itemListFieldCache = ConcurrentHashMap<Class<*>, Field>()
    @Volatile private var installed = false
    @Volatile private var loggedFirstMark = false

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
                    runCatching { handleBind(param) }.onFailure {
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

    private fun handleBind(param: HookParam) {
        if (!GroupAtHighlightSettings.isEnabled(hostContext)) return
        val holder = param.args?.getOrNull(0) ?: return
        val root = findRootView(holder) ?: return
        val talker = runCatching { WeChatApis.chatPage()?.currentTalker() }.getOrNull().orEmpty()
        if (!isGroupTalker(talker)) return
        applyRowMarker(param, root)
        applyQuoteSpans(root)
    }

    private fun applyRowMarker(param: HookParam, root: View) {
        val content = resolveMessageContent(param)
        if (content == null || !MENTION_REGEX.containsMatchIn(content)) {
            clearRowMarker(root)
            return
        }
        val existing = root.foreground as? LeftBarDrawable
        if (existing != null) {
            existing.color = highlightColor()
        } else {
            if (!markerApplied.containsKey(root)) {
                markerApplied[root] = root.foreground
            }
            root.foreground = LeftBarDrawable(highlightColor(), dp(4))
        }
        if (!loggedFirstMark) {
            loggedFirstMark = true
            HLog.d(TAG + " first mark: content=" + content.take(40))
        }
    }

    private fun clearRowMarker(root: View) {
        if (!markerApplied.containsKey(root)) return
        val original = markerApplied.remove(root)
        root.foreground = original
    }

    private fun applyQuoteSpans(root: View) {
        val textViews = ArrayList<TextView>()
        collectTextViews(root, textViews, 0)
        for (textView in textViews) {
            val current = textView.text ?: continue
            val raw = current.toString()
            if (!raw.contains('@')) continue
            val ranges = mentionRanges(raw)
            if (ranges.isEmpty()) continue
            applySpans(textView, current, ranges)
        }
    }

    private fun applySpans(textView: TextView, current: CharSequence, ranges: List<IntRange>) {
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
        textView.setText(builder, TextView.BufferType.SPANNABLE)
    }

    private fun resolveMessageContent(param: HookParam): String? {
        val adapter = param.thisObject ?: return null
        val position = (param.args?.getOrNull(1) as? Number)?.toInt() ?: return null
        if (position < 0) return null
        val item = adapterItem(adapter, position) ?: return null
        val native = resolveNativeMessage(item) ?: return null
        return nativeMessageContent(native).takeIf { it.isNotBlank() }
    }

    private fun adapterItem(adapter: Any, position: Int): Any? {
        itemMethodCache[adapter.javaClass]?.let { method ->
            KavaReflector.invoke(method, adapter, position)
                ?.takeIf { resolveNativeMessage(it) != null }
                ?.let { return it }
            itemMethodCache.remove(adapter.javaClass, method)
        }
        for (methodName in ITEM_METHOD_NAMES) {
            var current: Class<*>? = adapter.javaClass
            while (current != null && current != Any::class.java) {
                val methods = KavaReflector.declaredMethods(current).filter {
                    it.parameterTypes.size == 1 &&
                        (it.parameterTypes[0] == Integer.TYPE || it.parameterTypes[0] == Int::class.java) &&
                        it.returnType != Void.TYPE && it.name == methodName
                }
                for (method in methods) {
                    KavaReflector.invoke(method, adapter, position)
                        ?.takeIf { resolveNativeMessage(it) != null }
                        ?.let { item ->
                            itemMethodCache[adapter.javaClass] = method
                            return item
                        }
                }
                current = current.superclass
            }
        }
        return adapterListItem(adapter, position)
    }

    private fun adapterListItem(adapter: Any, position: Int): Any? {
        itemListFieldCache[adapter.javaClass]?.let { field ->
            listItem(KavaReflector.readField(field, adapter), position)?.let { return it }
            itemListFieldCache.remove(adapter.javaClass, field)
        }
        var current: Class<*>? = adapter.javaClass
        while (current != null && current != Any::class.java) {
            val field = KavaReflector.declaredFields(current).firstOrNull {
                it.name == "K" || it.name == "I" || it.name == "items" || it.name == "data" || it.name == "list"
            }
            if (field != null) {
                listItem(KavaReflector.readField(field, adapter), position)?.let {
                    itemListFieldCache[adapter.javaClass] = field
                    return it
                }
            }
            current = current.superclass
        }
        return findNestedListItem(adapter, position, Collections.newSetFromMap(IdentityHashMap<Any, Boolean>()), 0)
    }

    private fun listItem(list: Any?, position: Int): Any? {
        if (list == null || position < 0) return null
        if (list is List<*> && position < list.size) return list[position]
        var current: Class<*>? = list.javaClass
        while (current != null && current != Any::class.java) {
            val field = KavaReflector.declaredFields(current).firstOrNull {
                java.util.List::class.java.isAssignableFrom(it.type) &&
                    it.name in arrayOf("o", "items", "data", "list")
            }
            if (field != null) {
                listItem(KavaReflector.readField(field, list), position)?.let { return it }
            }
            current = current.superclass
        }
        return KavaReflector.invoke(KavaReflector.findMethod(list.javaClass, "get", Integer.TYPE), list, position)
            ?: KavaReflector.invoke(KavaReflector.findMethod(list.javaClass, "get", Int::class.java), list, position)
    }

    private fun findNestedListItem(source: Any?, position: Int, visited: MutableSet<Any>, depth: Int): Any? {
        if (source == null || position < 0 || depth > 3 || !visited.add(source)) return null
        listItem(source, position)?.takeIf { resolveNativeMessage(it) != null }?.let { return it }
        val className = source.javaClass.name
        if (className.startsWith("java.") || className.startsWith("android.")) return null
        if (source is View || source is android.view.ViewGroup) return null
        var current: Class<*>? = source.javaClass
        while (current != null && current != Any::class.java) {
            for (field in KavaReflector.declaredFields(current)) {
                val type = field.type
                if (type.isPrimitive || type.isArray) continue
                if (type == String::class.java || Number::class.java.isAssignableFrom(type)) continue
                val value = KavaReflector.readField(field, source) ?: continue
                findNestedListItem(value, position, visited, depth + 1)?.let { return it }
            }
            current = current.superclass
        }
        return null
    }

    private fun resolveNativeMessage(source: Any): Any? {
        synchronized(nativeMessageCache) {
            nativeMessageCache[source]?.get()?.let { return it }
        }
        val resolved = resolveNativeMessage(
            source,
            Collections.newSetFromMap(IdentityHashMap<Any, Boolean>()),
            0
        )
        if (resolved != null) {
            synchronized(nativeMessageCache) {
                nativeMessageCache[source] = WeakReference(resolved)
            }
        }
        return resolved
    }

    private fun resolveNativeMessage(source: Any?, visited: MutableSet<Any>, depth: Int): Any? {
        if (source == null || depth > 4 || !visited.add(source)) return null
        val className = source.javaClass.name
        if (isLikelyNativeMessage(source) && messageId(source) > 0L) return source
        if (className.startsWith("java.") || className.startsWith("android.")) return null
        if (source is View || source is android.view.ViewGroup) return null
        if (source is Collection<*>) {
            for (item in source) {
                resolveNativeMessage(item, visited, depth + 1)?.let { return it }
            }
            return null
        }
        var current: Class<*>? = source.javaClass
        while (current != null && current != Any::class.java) {
            for (field in KavaReflector.declaredFields(current)) {
                val type = field.type
                if (type.isPrimitive || type.isArray) continue
                if (type == String::class.java || Number::class.java.isAssignableFrom(type)) continue
                val value = KavaReflector.readField(field, source) ?: continue
                resolveNativeMessage(value, visited, depth + 1)?.let { return it }
            }
            current = current.superclass
        }
        return null
    }

    private fun isLikelyNativeMessage(value: Any): Boolean {
        val className = value.javaClass.name
        return className.startsWith("com.tencent.mm.storage.") ||
            KavaReflector.declaredMethods(value.javaClass).any { method ->
                method.parameterTypes.isEmpty() &&
                    (method.name == "getMsgId" || method.name == "getMsgID") &&
                    (method.returnType == java.lang.Long.TYPE || method.returnType == java.lang.Long::class.java)
            }
    }

    private fun nativeMessageContent(source: Any): String {
        (KavaReflector.readField(source, "field_content") as? String)
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }
        (KavaReflector.readField(source, "content") as? String)
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }
        return (KavaReflector.invoke(KavaReflector.findMethod(source.javaClass, "getContent"), source) as? String).orEmpty()
    }

    private fun messageId(msg: Any): Long {
        for (name in arrayOf("getMsgId", "getMsgID", "getId")) {
            val value = KavaReflector.invoke(KavaReflector.findMethod(msg.javaClass, name), msg)
            (value as? Number)?.toLong()?.takeIf { it > 0L }?.let { return it }
        }
        for (name in arrayOf("field_msgId", "msgId", "msgID", "id")) {
            val value = KavaReflector.readField(msg, name)
            (value as? Number)?.toLong()?.takeIf { it > 0L }?.let { return it }
        }
        return 0L
    }

    private fun collectTextViews(view: View, out: MutableList<TextView>, depth: Int) {
        if (depth > 12) return
        if (view is TextView) {
            val text = view.text?.toString().orEmpty()
            if (text.isNotEmpty() && text.length <= 4000) out += view
        }
        if (view is android.view.ViewGroup) {
            for (i in 0 until view.childCount) {
                collectTextViews(view.getChildAt(i), out, depth + 1)
            }
        }
    }

    private fun mentionRanges(raw: String): List<IntRange> {
        val strict = STRICT_MENTION_REGEX.findAll(raw).map { it.range }.toList()
        if (strict.isNotEmpty()) return strict
        return FALLBACK_MENTION_REGEX.findAll(raw).map { it.range }.toList()
    }

    private fun highlightColor(): Int = if (isDarkMode()) DARK_HIGHLIGHT_COLOR else LIGHT_HIGHLIGHT_COLOR

    private fun isDarkMode(): Boolean {
        val mode = hostContext.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK
        return mode == android.content.res.Configuration.UI_MODE_NIGHT_YES
    }

    private fun dp(value: Int): Int =
        (value * hostContext.resources.displayMetrics.density).toInt().coerceAtLeast(1)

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
        return types.size == 2 && types[1] == Integer.TYPE && isLikelyViewHolderClass(types[0])
    }

    private fun isLikelyViewHolderClass(clazz: Class<*>?): Boolean {
        if (clazz == null) return false
        if (findRootField(clazz) != null) return true
        return runCatching {
            val rvHolder = context.hostClassLoader()
                .loadClass("androidx.recyclerview.widget.RecyclerView" + "$" + "ViewHolder")
            rvHolder.isAssignableFrom(clazz)
        }.getOrDefault(false) || run {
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

    private class LeftBarDrawable(var color: Int, private val widthPx: Int) : Drawable() {
        private val paint = Paint().apply { isAntiAlias = true }

        override fun draw(canvas: Canvas) {
            paint.color = color
            val b = bounds
            val radius = widthPx.toFloat()
            canvas.drawRoundRect(
                b.left.toFloat(),
                b.top.toFloat() + widthPx.toFloat(),
                b.left.toFloat() + widthPx,
                b.bottom.toFloat() - widthPx.toFloat(),
                radius,
                radius,
                paint
            )
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
            paint.colorFilter = colorFilter
        }

        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    companion object {
        private const val TAG = "[Hchat:GroupAtHighlight]"
        private const val CACHE_ADAPTER_BIND = "adapter_bind"
        private const val CACHE_SCHEMA = "v1"
        private val ITEM_METHOD_NAMES = arrayOf("getItem", "getItemData", "a", "b", "c")
        private val MENTION_REGEX = Regex("@[^@\\s\\u2005\\n]{1,40}")
        private val LIGHT_HIGHLIGHT_COLOR = Color.rgb(0xE6, 0x43, 0x40)
        private val DARK_HIGHLIGHT_COLOR = Color.rgb(0xFF, 0x7A, 0x6E)
        private val STRICT_MENTION_REGEX = Regex("@[^@\\u2005\\n]{1,40}(?=\\u2005)")
        private val FALLBACK_MENTION_REGEX = Regex("(?<![A-Za-z0-9._%+-])@[^@\\s\\u2005\\n]{1,40}")
    }
}
