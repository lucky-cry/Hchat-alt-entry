package h.Hchat.hooks.items.hchatextra

import android.content.SharedPreferences
import android.view.View
import h.Hchat.dexkit.DexMethodCache
import h.Hchat.hooks.core.FeatureContext
import h.Hchat.utils.KavaReflector
import org.luckypray.dexkit.query.FindClass
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.ClassMatcher
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

/** 聊天消息 Adapter / ItemBind 定位，独立于 HchatExtraFeature。 */
internal class MessageBindLocator(
    private val context: FeatureContext,
    private val methodPrefs: SharedPreferences,
    private val logger: (String, Throwable?) -> Unit,
    private val runtimeKeyProvider: () -> String
) {
    private var chattingDataAdapterClass: Class<*>? = null
    private val holderRootFieldCache = ConcurrentHashMap<Class<*>, Field>()

    fun locateMessageViewBindMethod(): Method? {
        val runtimeKey = runtimeKeyProvider()
        DexMethodCache.load(methodPrefs, runtimeKey, context.hostClassLoader(), "chat_message_view_bind")
            ?.takeIf { isMessageViewBindCandidate(it) }
            ?.let { return it }
        val matches = runCatching {
            context.dexKitBridge().findMethod(
                FindMethod().apply {
                    matcher(MethodMatcher().apply {
                        usingStrings(listOf("MicroMsg.MvvmChattingItem", "[onBindView]"))
                    })
                }
            ).mapNotNull { it.toRuntimeMethodOrNull() }
        }.getOrElse {
            logger("消息显示时间定位失败", it)
            emptyList()
        }
        val method = matches.firstOrNull { isMessageViewBindCandidate(it) }
        if (method != null) DexMethodCache.save(methodPrefs, runtimeKey, "chat_message_view_bind", method)
        else DexMethodCache.clear(methodPrefs, runtimeKey, "chat_message_view_bind")
        return method
    }

    fun locateChattingAdapterBindMethods(): List<Method> {
        val adapterClass = locateChattingDataAdapterClass() ?: return emptyList()
        val runtimeKey = runtimeKeyProvider()
        val cacheName = "chat_adapter_message_binds_v3"
        fun isBind(method: Method): Boolean {
            val types = method.parameterTypes
            return !Modifier.isAbstract(method.modifiers) && !Modifier.isStatic(method.modifiers) &&
                method.returnType == Void.TYPE && method.declaringClass.isAssignableFrom(adapterClass) &&
                types.size in 2..3 && isLikelyViewHolderClass(types[0]) && types[1] == Integer.TYPE &&
                (types.size == 2 || types[2] == List::class.java)
        }
        val cached = DexMethodCache.loadList(methodPrefs, runtimeKey, context.hostClassLoader(), cacheName)
            .filter(::isBind)
        if (cached.any { it.parameterTypes.size == 2 } && cached.any { it.parameterTypes.size == 3 }) {
            return cached
        }
        val fullBinds = runCatching {
            context.dexKitBridge().findMethod(FindMethod().apply {
                matcher(MethodMatcher().apply {
                    declaredClass(adapterClass.name)
                    usingStrings(listOf("MicroMsg.ChattingDataAdapterV3", "_onBindViewHolder[", "msgInfo"))
                })
            }).mapNotNull { it.toRuntimeMethodOrNull() }
                .filter { isBind(it) && it.parameterTypes.size == 2 }
        }.getOrElse {
            logger("聊天适配器完整绑定定位失败", it)
            emptyList()
        }
        val payloadBinds = methodsRecursive(adapterClass).filter { method ->
            isBind(method) && method.parameterTypes.size == 3 &&
                fullBinds.any { it.parameterTypes[0] == method.parameterTypes[0] }
        }.distinctBy { it.name to it.parameterTypes.toList() }
        val binds = (fullBinds + payloadBinds).distinct()
        if (fullBinds.isNotEmpty() && payloadBinds.isNotEmpty()) {
            DexMethodCache.saveList(methodPrefs, runtimeKey, cacheName, binds)
        } else {
            DexMethodCache.clear(methodPrefs, runtimeKey, cacheName)
        }
        return binds
    }

    fun locateChattingDataAdapterClass(): Class<*>? {
        chattingDataAdapterClass?.let { return it }
        val runtimeKey = runtimeKeyProvider()
        val prefs = DexMethodCache.prefs(context.hostContext(), "Hchat_extra_class_cache")
        val key = HchatExtraCacheKey.forLookup(runtimeKey, "chatting_data_adapter")
        key?.let { prefs.getString(it, null) }?.let { name ->
            KavaReflector.loadClass(name, context.hostClassLoader())?.let {
                chattingDataAdapterClass = it
                return it
            }
        }
        val clazz = runCatching {
            context.dexKitBridge().findClass(
                FindClass().apply {
                    matcher(ClassMatcher().apply {
                        usingStrings(listOf("MicroMsg.ChattingDataAdapterV3", "[handleMsgChange] isLockNotify:"))
                    })
                }
            ).firstOrNull()?.let { KavaReflector.loadClass(it.name, context.hostClassLoader()) }
        }.getOrElse {
            logger("Hchat聊天消息Adapter定位失败", it)
            null
        }
        if (clazz != null) {
            chattingDataAdapterClass = clazz
            key?.let { prefs.edit().putString(it, clazz.name).apply() }
        } else if (key != null) {
            prefs.edit().remove(key).apply()
        }
        return clazz
    }

    private fun isMessageViewBindCandidate(method: Method): Boolean {
        val types = method.parameterTypes
        return types.size >= 3 && types.any { it == Integer.TYPE || it == java.lang.Integer::class.java } &&
            types.any { isLikelyViewHolderClass(it) }
    }

    private fun isLikelyViewHolderClass(clazz: Class<*>?): Boolean {
        if (clazz == null) return false
        if (findRootField(clazz) != null) return true
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            if (KavaReflector.declaredFields(current).any { it.type == View::class.java }) return true
            current = current.superclass
        }
        return false
    }

    private fun findRootField(clazz: Class<*>): Field? {
        holderRootFieldCache[clazz]?.let { return it }
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            val field = KavaReflector.declaredFields(current).firstOrNull {
                it.name == "itemView" || it.type == View::class.java
            }
            if (field != null) {
                holderRootFieldCache[clazz] = field
                return field
            }
            current = current.superclass
        }
        return null
    }

    private fun methodsRecursive(clazz: Class<*>?): List<Method> {
        val methods = ArrayList<Method>()
        var current = clazz
        while (current != null && current != Any::class.java) {
            methods += KavaReflector.declaredMethods(current)
            current = current.superclass
        }
        return methods
    }

    private fun MethodData.toRuntimeMethodOrNull(): Method? {
        return runCatching { getMethodInstance(context.hostClassLoader()) }.getOrNull()
    }
}
