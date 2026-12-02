package h.Hchat.hooks.items.hchatextra

import android.content.Context
import android.view.View
import java.lang.reflect.Method
import android.view.ViewGroup
import android.widget.TextView

/** 红包记录列表里把原生时间替换成“今天/月日 + 时分秒”的绑定逻辑。 */
internal object HchatExtraRedPacketTimeBinder {
    private const val RED_PACKET_RECORD_TIME_ID_NAME = "j6q"

    fun bind(
        holder: Any?,
        timestamp: Long,
        hostContext: Context,
        isEnabled: () -> Boolean,
        findRoot: (Any) -> View?,
        methodsOf: (Class<*>) -> List<java.lang.reflect.Method>
    ) {
        val text = HchatExtraTimeFormatter.formatRecordTime(timestamp)
        var applied = setByHolder(holder, text, hostContext, methodsOf)
        val textView = findTextView(holder, timestamp, hostContext, findRoot, methodsOf)
        if (textView != null) {
            textView.text = text
            textView.post {
                if (isEnabled()) {
                    textView.text = text
                }
            }
            applied = true
        }
        if (!applied) {
            val itemView = holder?.let(findRoot)
            itemView?.post {
                setByHolder(holder, text, hostContext, methodsOf)
                findTextView(holder, timestamp, hostContext, findRoot, methodsOf)?.text = text
            }
        }
    }

    private fun findTextView(
        holder: Any?,
        timestamp: Long,
        hostContext: Context,
        findRoot: (Any) -> View?,
        methodsOf: (Class<*>) -> List<java.lang.reflect.Method>
    ): TextView? {
        findByHolder(holder, hostContext, methodsOf)?.let { return it }
        val itemView = holder?.let(findRoot) as? ViewGroup ?: return null
        findById(itemView)?.let { return it }
        findByText(itemView, timestamp)?.let { return it }
        return findViewByChildIndexes(itemView, 0, 1, 1, 1, 1) as? TextView
    }

    private fun setByHolder(
        holder: Any?,
        text: String,
        hostContext: Context,
        methodsOf: (Class<*>) -> List<java.lang.reflect.Method>
    ): Boolean {
        if (holder == null) return false
        val resId = recordTimeResId(hostContext) ?: return false
        var ok = false
        methodsOf(holder.javaClass).forEach { method ->
            if (method.parameterTypes.size != 2 ||
                method.parameterTypes[0] != Integer.TYPE ||
                !method.parameterTypes[1].isAssignableFrom(String::class.java)
            ) {
                return@forEach
            }
            val result = runCatching {
                method.isAccessible = true
                method.invoke(holder, resId, text)
                true
            }.getOrDefault(false)
            if (result) ok = true
        }
        return ok
    }

    private fun findByHolder(
        holder: Any?,
        hostContext: Context,
        methodsOf: (Class<*>) -> List<java.lang.reflect.Method>
    ): TextView? {
        if (holder == null) return null
        val resId = recordTimeResId(hostContext) ?: return null
        return methodsOf(holder.javaClass).firstNotNullOfOrNull { method ->
            if (method.parameterTypes.size != 1 ||
                method.parameterTypes[0] != Integer.TYPE ||
                !View::class.java.isAssignableFrom(method.returnType)
            ) {
                return@firstNotNullOfOrNull null
            }
            runCatching {
                method.isAccessible = true
                method.invoke(holder, resId) as? TextView
            }.getOrNull()
        }
    }

    private fun recordTimeResId(hostContext: Context): Int? {
        return runCatching {
            hostContext.resources.getIdentifier(
                RED_PACKET_RECORD_TIME_ID_NAME,
                "id",
                hostContext.packageName
            ).takeIf { it != 0 }
        }.getOrNull()
    }

    private fun findById(root: ViewGroup): TextView? {
        return runCatching {
            val resId = root.resources.getIdentifier(
                RED_PACKET_RECORD_TIME_ID_NAME,
                "id",
                root.context.packageName
            )
            if (resId == 0) null else root.findViewById<TextView>(resId)
        }.getOrNull()
    }

    private fun findByText(root: View, timestamp: Long): TextView? {
        val candidates = HchatExtraTimeFormatter.recordTimeWithoutSecondsCandidates(timestamp)
            .map { HchatExtraTimeFormatter.normalizeTimeText(it) }
            .filter { it.isNotEmpty() }
            .toSet()
        if (candidates.isEmpty()) return null
        val shortTime = java.time.LocalDateTime.ofInstant(
            java.time.Instant.ofEpochMilli(timestamp),
            java.time.ZoneId.systemDefault()
        ).format(HchatExtraTimeFormatter.timeFormatter("HH:mm"))
        return findTextViewRecursive(root) { textView ->
            val text = HchatExtraTimeFormatter.normalizeTimeText(textView.text)
            text in candidates || (
                text.endsWith(shortTime) &&
                    text.length <= 20 &&
                    !text.contains("元") &&
                    !text.contains("/")
                )
        }
    }

    private fun findTextViewRecursive(root: View, predicate: (TextView) -> Boolean): TextView? {
        if (root is TextView && root.visibility == View.VISIBLE && predicate(root)) return root
        if (root !is ViewGroup) return null
        for (index in 0 until root.childCount) {
            findTextViewRecursive(root.getChildAt(index), predicate)?.let { return it }
        }
        return null
    }

    private fun findViewByChildIndexes(root: ViewGroup, vararg indexes: Int): View? {
        var current: View = root
        indexes.forEach { index ->
            val group = current as? ViewGroup ?: return null
            if (index < 0 || index >= group.childCount) return null
            current = group.getChildAt(index)
        }
        return current
    }

    fun isRedPacketTimeFormatterMethod(method: Method): Boolean {
        val types = method.parameterTypes
        return method.returnType == String::class.java &&
            types.size == 2 &&
            Context::class.java.isAssignableFrom(types[0]) &&
            types[1] == java.lang.Long.TYPE
    }


    fun timestampFromRecord(
        record: Any?,
        fieldsOf: (Class<*>?) -> List<java.lang.reflect.Field>
    ): Long? {
        return HchatExtraTimeFormatter.findTimestampInObject(
            record,
            0,
            HchatExtraTimeFormatter.newVisitedSet(),
            fieldsOf
        )
    }

    fun bindRecord(
        holder: Any?,
        record: Any?,
        hostContext: android.content.Context,
        isEnabled: () -> Boolean,
        findRoot: (Any) -> android.view.View?,
        methodsOf: (Class<*>?) -> List<java.lang.reflect.Method>,
        fieldsOf: (Class<*>?) -> List<java.lang.reflect.Field>
    ) {
        val timestamp = timestampFromRecord(record, fieldsOf) ?: return
        bind(
            holder = holder,
            timestamp = timestamp,
            hostContext = hostContext,
            isEnabled = isEnabled,
            findRoot = findRoot,
            methodsOf = methodsOf
        )
    }
}
