package h.Hchat.hooks.items.conversationgroup

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import h.Hchat.utils.KavaReflector
import java.security.MessageDigest

/** 会话分组里与业务无关的小工具。 */
internal object ConversationGroupUtils {
    fun virtualTalkerFromItem(item: Any, isVirtual: (String?) -> Boolean): String? {
        val direct = conversationTalkerFromItem(item)?.takeIf(isVirtual)
        if (direct != null) return direct
        var current: Class<*>? = item.javaClass
        while (current != null && current != Any::class.java) {
            KavaReflector.declaredFields(current).forEach { field ->
                if (field.type == String::class.java) {
                    val value = KavaReflector.readField(field, item) as? String
                    if (isVirtual(value)) return value
                }
            }
            current = current.superclass
        }
        return null
    }

    fun conversationTalkerFromItem(item: Any): String? {
        return sequenceOf("field_username", "username", "userName")
            .mapNotNull { KavaReflector.readField(item, it)?.toString() }
            .firstOrNull { it.isNotBlank() }
    }

    fun findActivity(context: Context?): Activity? {
        var current = context
        repeat(8) {
            when (current) {
                is Activity -> return current
                is ContextWrapper -> current = current.baseContext
                else -> return null
            }
        }
        return null
    }

    fun groupSummary(count: Int, unread: Int): String {
        return if (unread > 0) "$count 个会话 · $unread 条未读" else "$count 个会话"
    }

    fun stableGroupKey(groupId: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(groupId.toByteArray(Charsets.UTF_8))
        val hex = CharArray(32)
        val digits = "0123456789abcdef"
        repeat(16) { index ->
            val value = bytes[index].toInt() and 0xff
            hex[index * 2] = digits[value ushr 4]
            hex[index * 2 + 1] = digits[value and 0x0f]
        }
        return String(hex)
    }

    fun value(row: Map<String, Any>, key: String): String = row[key]?.toString().orEmpty()

    fun intValue(row: Map<String, Any>, key: String): Int =
        (row[key] as? Number)?.toInt() ?: value(row, key).toIntOrNull() ?: 0

    fun longValue(row: Map<String, Any>, key: String): Long =
        (row[key] as? Number)?.toLong() ?: value(row, key).toLongOrNull() ?: 0L
}
