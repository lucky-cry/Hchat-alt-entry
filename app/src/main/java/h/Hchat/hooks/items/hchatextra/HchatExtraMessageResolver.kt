package h.Hchat.hooks.items.hchatextra

import android.view.View
import h.Hchat.utils.KavaReflector
import java.lang.reflect.Field
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap

/** 从 adapter/holder/绑定参数里解析微信原生消息。 */
internal object HchatExtraMessageResolver {
    private val itemListFieldCache = ConcurrentHashMap<Class<*>, Field>()
    private val nativeMessageClassCache = ConcurrentHashMap<Class<*>, Boolean>()
    private val nativeMessageFieldCache = ConcurrentHashMap<Class<*>, List<Field>>()

    private val NATIVE_MESSAGE_FIELDS = setOf("field_msgId", "field_talker", "field_content", "field_type")
    private val NATIVE_MESSAGE_FIELD_ALIASES = setOf("msgId", "talker", "content", "type")

    fun bindPosition(args: Array<Any?>?): Int? {
        args ?: return null
        return args.getOrNull(2) as? Int
            ?: args.firstOrNull { it is Int } as? Int
    }

    fun bindHolder(args: Array<Any?>?, findRoot: (Any) -> View?): Any? =
        bindHolderAndRoot(args, findRoot)?.first

    fun bindHolderAndRoot(args: Array<Any?>?, findRoot: (Any) -> View?): Pair<Any, View>? {
        args ?: return null
        args.getOrNull(0)?.let { first -> findRoot(first)?.let { return first to it } }
        for (arg in args) {
            if (arg == null) continue
            findRoot(arg)?.let { return arg to it }
        }
        return null
    }

    fun resolveFromBindArgs(args: Array<Any?>?): Any? {
        val item = args?.getOrNull(1) ?: return null
        if (item is Number || item is Collection<*>) return null
        return resolveNativeMessage(item)
    }

    fun resolveFromAdapter(
        bindObject: Any?,
        position: Int?,
        adapterClass: Class<*>?
    ): Any? {
        if (bindObject == null || position == null) return null
        val adapter = chattingAdapterFromBindObject(bindObject, adapterClass) ?: return null
        return resolveNativeMessage(adapterItem(adapter, position))
    }

    fun messageId(message: Any): Long {
        HchatExtraReflection.parseLong(
            HchatExtraReflection.readMessageValue(message, "getMsgId", "field_msgId", "msgId")
        )?.let { return it }
        HchatExtraReflection.parseLong(
            HchatExtraReflection.readMessageValue(message, "getMsgID", "msgID", "id")
        )?.let { return it }
        HchatExtraReflection.parseLong(
            HchatExtraReflection.readMessageValue(message, "getId", "id", "field_msgId")
        )?.let { return it }
        HchatExtraReflection.parseLong(
            HchatExtraReflection.readMessageValue(message, "", "field_msgId", "msgId")
        )?.let { return it }
        return HchatExtraReflection.parseLong(
            HchatExtraReflection.readMessageValue(message, "", "msgID", "id")
        ) ?: 0L
    }

    fun messageType(message: Any): Int {
        return HchatExtraReflection.parseInt(
            HchatExtraReflection.readMessageValue(message, "getType", "field_type", "type")
        ) ?: HchatExtraReflection.readInt(message, "field_type", "type")
    }

    fun resolveNativeMessage(source: Any?): Any? {
        if (source == null) return null
        if (isLikelyNativeMessage(source) && messageId(source) > 0L) return source
        return resolveNativeMessage(
            source,
            Collections.newSetFromMap(IdentityHashMap<Any, Boolean>()),
            0
        )
    }

    private fun resolveNativeMessage(source: Any?, visited: MutableSet<Any>, depth: Int): Any? {
        if (source == null || depth > 4 || !visited.add(source)) return null
        if (isLikelyNativeMessage(source) && messageId(source) > 0L) return source
        if (source is Iterable<*>) {
            for (item in source) resolveNativeMessage(item, visited, depth + 1)?.let { return it }
        }
        val clazz = source.javaClass
        if (clazz.isPrimitive || clazz.isArray || clazz.name.startsWith("android.") ||
            clazz.name.startsWith("java.") || clazz.name.startsWith("kotlin.")
        ) {
            return null
        }
        fieldsRecursive(clazz).forEach { field ->
            val value = KavaReflector.readField(field, source) ?: return@forEach
            resolveNativeMessage(value, visited, depth + 1)?.let { return it }
        }
        return null
    }

    private fun chattingAdapterFromBindObject(source: Any, adapterClass: Class<*>?): Any? {
        if (adapterClass?.isInstance(source) == true) return source
        itemListFieldCache[source.javaClass]?.let { field ->
            KavaReflector.readField(field, source)?.let { return it }
        }
        var current: Class<*>? = source.javaClass
        while (current != null && current != Any::class.java) {
            for (field in KavaReflector.declaredFields(current)) {
                if (adapterClass != null && !adapterClass.isAssignableFrom(field.type)) continue
                val value = KavaReflector.readField(field, source) ?: continue
                if (hasGetItemMethod(value.javaClass)) {
                    itemListFieldCache[source.javaClass] = field
                    return value
                }
            }
            current = current.superclass
        }
        if (adapterClass != null) return null
        current = source.javaClass
        while (current != null && current != Any::class.java) {
            for (field in KavaReflector.declaredFields(current)) {
                val value = KavaReflector.readField(field, source) ?: continue
                if (hasGetItemMethod(value.javaClass)) {
                    itemListFieldCache[source.javaClass] = field
                    return value
                }
            }
            current = current.superclass
        }
        return null
    }

    private fun hasGetItemMethod(clazz: Class<*>): Boolean {
        return HchatExtraPreferences.methodsRecursive(clazz).any { method ->
            method.name == "getItem" &&
                method.parameterTypes.size == 1 &&
                (method.parameterTypes[0] == Integer.TYPE || method.parameterTypes[0] == java.lang.Integer::class.java)
        }
    }

    private fun adapterItem(adapter: Any, position: Int): Any? {
        HchatExtraPreferences.methodsRecursive(adapter.javaClass).forEach { method ->
            if (method.name == "getItem" &&
                method.parameterTypes.size == 1 &&
                (method.parameterTypes[0] == Integer.TYPE || method.parameterTypes[0] == java.lang.Integer::class.java)
            ) {
                KavaReflector.invoke(method, adapter, position)?.let { return it }
            }
        }
        return adapterListItem(adapter, position)
    }

    private fun adapterListItem(adapter: Any, position: Int): Any? {
        HchatExtraPreferences.methodsRecursive(adapter.javaClass).forEach { method ->
            if (method.name == "getItem" &&
                method.parameterTypes.size == 1 &&
                (method.parameterTypes[0] == Integer.TYPE || method.parameterTypes[0] == java.lang.Integer::class.java)
            ) {
                KavaReflector.invoke(method, adapter, position)?.let { return it }
            }
        }
        for (field in fieldsRecursive(adapter.javaClass)) {
            if (!List::class.java.isAssignableFrom(field.type)) continue
            listItem(KavaReflector.readField(field, adapter), position)?.let { return it }
        }
        for (field in fieldsRecursive(adapter.javaClass)) {
            if (field.type.isPrimitive || field.type == String::class.java) continue
            val value = KavaReflector.readField(field, adapter) ?: continue
            listItem(value, position)?.let { return it }
        }
        return findNestedListItem(
            adapter,
            position,
            Collections.newSetFromMap(IdentityHashMap<Any, Boolean>()),
            0
        )
    }

    private fun listItem(list: Any?, position: Int): Any? {
        if (list is List<*>) {
            val item = list.getOrNull(position)
            item?.takeIf { resolveNativeMessage(it) != null }?.let { return it }
        }
        return null
    }

    private fun findNestedListItem(
        source: Any?,
        position: Int,
        visited: MutableSet<Any>,
        depth: Int
    ): Any? {
        if (source == null || depth > 3 || !visited.add(source)) return null
        listItem(source, position)?.takeIf { resolveNativeMessage(it) != null }?.let { return it }
        if (source is Map<*, *>) {
            for (value in source.values) {
                findNestedListItem(value, position, visited, depth + 1)?.let { return it }
            }
        }
        if (source !is Iterable<*> && !source.javaClass.name.startsWith("android.") &&
            !source.javaClass.name.startsWith("java.")
        ) {
            for (field in fieldsRecursive(source.javaClass)) {
                val value = KavaReflector.readField(field, source) ?: continue
                findNestedListItem(value, position, visited, depth + 1)?.let { return it }
            }
        }
        return null
    }

    private fun isLikelyNativeMessage(value: Any): Boolean {
        val clazz = value.javaClass
        nativeMessageClassCache[clazz]?.let { return it }
        val result = if (clazz.name.startsWith("com.tencent.mm.storage.")) {
            true
        } else {
            fieldsRecursive(clazz).any { field ->
                field.name in NATIVE_MESSAGE_FIELDS || field.name in NATIVE_MESSAGE_FIELD_ALIASES
            }
        }
        nativeMessageClassCache[clazz] = result
        return result
    }

    private fun fieldsRecursive(clazz: Class<*>?): List<Field> {
        if (clazz == null) return emptyList()
        nativeMessageFieldCache[clazz]?.let { return it }
        val fields = ArrayList<Field>()
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            fields += KavaReflector.declaredFields(current)
            current = current.superclass
        }
        nativeMessageFieldCache[clazz] = fields
        return fields
    }
}
