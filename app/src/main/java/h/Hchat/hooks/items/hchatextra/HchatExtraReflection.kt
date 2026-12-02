package h.Hchat.hooks.items.hchatextra

import android.content.Context
import h.Hchat.utils.KavaReflector
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/** HchatExtra 里可复用的反射/文本小工具。 */
internal object HchatExtraReflection {
    private val messageAccessorCache = ConcurrentHashMap<MessageAccessorKey, MessageAccessor>()

    fun readMessageString(source: Any, getter: String, fieldName: String, fallbackField: String): String {
        return readMessageValue(source, getter, fieldName, fallbackField) as? String ?: ""
    }

    fun readMessageValue(source: Any, getter: String, fieldName: String, fallbackField: String): Any? {
        val key = MessageAccessorKey(source.javaClass, getter, fieldName, fallbackField)
        val accessor = messageAccessorCache[key] ?: MessageAccessor(
            getter = KavaReflector.findMethod(source.javaClass, getter),
            primaryField = KavaReflector.findFieldRecursive(source.javaClass, fieldName),
            fallbackField = KavaReflector.findFieldRecursive(source.javaClass, fallbackField)
        ).also { messageAccessorCache.putIfAbsent(key, it) }
        KavaReflector.invoke(accessor.getter, source)?.let { return it }
        KavaReflector.readField(accessor.primaryField, source)?.let { return it }
        return KavaReflector.readField(accessor.fallbackField, source)
    }

    fun readLong(receiver: Any?, vararg names: String): Long {
        if (receiver == null) return 0L
        names.forEach { name ->
            val value = KavaReflector.readField(receiver, name)
            if (value is Number) return value.toLong()
        }
        return 0L
    }

    fun readInt(receiver: Any?, vararg names: String): Int {
        if (receiver == null) return 0
        names.forEach { name ->
            val value = KavaReflector.readField(receiver, name)
            if (value is Number) return value.toInt()
        }
        return 0
    }

    fun parseLong(value: Any?): Long? = when (value) {
        is Number -> value.toLong()
        is String -> value.trim().toLongOrNull()
        else -> null
    }

    fun parseInt(value: Any?): Int? = when (value) {
        is Number -> value.toInt()
        is String -> value.trim().toIntOrNull()
        else -> null
    }

    fun dp(context: Context, value: Float): Int {
        return (value * context.resources.displayMetrics.density + 0.5f).toInt()
    }

    fun formatXmlLikeContent(raw: String): String = raw.replace("><", ">\n<")

    fun unformatXmlLikeContent(text: String): String = text.replace(Regex(">\\s+<"), "><")

    fun senderOf(talker: String, content: String): String {
        if (talker.endsWith("@chatroom")) {
            val idx = content.indexOf(":\n")
            if (idx > 0) return content.substring(0, idx)
        }
        return talker
    }

    fun stripGroupSenderPrefix(content: String): String {
        val idx = content.indexOf(":\n")
        val prefix = if (idx > 0) content.substring(0, idx) else ""
        return if (prefix.isNotBlank() && !prefix.contains("<") && !prefix.contains("\n")) {
            content.substring(idx + 2)
        } else {
            content
        }
    }

    fun methodsRecursive(clazz: Class<*>?): List<Method> {
        val methods = ArrayList<Method>()
        var current = clazz
        while (current != null && current != Any::class.java) {
            methods += KavaReflector.declaredMethods(current)
            current = current.superclass
        }
        return methods
    }

    fun fieldsRecursive(clazz: Class<*>?): List<java.lang.reflect.Field> {
        val fields = ArrayList<java.lang.reflect.Field>()
        var current = clazz
        while (current != null && current != Any::class.java) {
            fields += KavaReflector.declaredFields(current)
            current = current.superclass
        }
        return fields
    }

}
