package h.Hchat.hooks.items.conversationgroup

import h.Hchat.hooks.core.FeatureContext
import h.Hchat.hooks.core.HookCallback
import h.Hchat.hooks.core.HookParam
import h.Hchat.hooks.core.HookRegistry
import h.Hchat.utils.HLog
import h.Hchat.utils.KavaReflector
import java.lang.reflect.Method
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher

/** 定位微信 ConversationStorage；状态归属仍由调用方持有。 */
internal object ConversationGroupStorageLocator {
    private const val TAG = "[Hchat:ConversationGroup]"

    /** 通过服务定位 ConversationStorage，失败返回 null。 */
    fun resolve(context: FeatureContext): Any? = runCatching {
        val loader = context.hostClassLoader()
        val storageServiceClass = KavaReflector.loadClass(
            "com.tencent.mm.plugin.messenger.foundation.h2",
            loader
        ) ?: return@runCatching null
        val service = context.dexKitBridge().findMethod(
            FindMethod().apply {
                matcher(MethodMatcher().apply {
                    modifiers(java.lang.reflect.Modifier.STATIC)
                    paramTypes(Class::class.java)
                    usingEqStrings("calling getService(...)")
                })
            }
        ).firstOrNull()
            ?.getMethodInstance(loader)
            ?.invoke(null, storageServiceClass)
            ?: return@runCatching null
        val storage = storageServiceClass.getField("h").get(service)
        HLog.i("$TAG 服务定位 ConversationStorage: ${storage?.javaClass?.name}")
        storage
    }.getOrElse {
        HLog.e("$TAG 服务定位 ConversationStorage 失败: ${it.message}", it)
        null
    }

    fun captureByConstructor(context: FeatureContext, onCaptured: (Any) -> Unit) {
        val clazz = KavaReflector.loadClass(
            "com.tencent.mm.storage.m4",
            context.hostClassLoader()
        ) ?: return
        KavaReflector.declaredConstructors(clazz).forEach { constructor ->
            runCatching {
                HookRegistry.get().hook(constructor, object : HookCallback {
                    override fun after(param: HookParam) {
                        val storage = param.thisObject ?: return
                        onCaptured(storage)
                        HLog.i("$TAG 构造捕获 ConversationStorage: ${storage.javaClass.name}")
                    }
                })
            }
        }
    }

    /**
     * 查询返回值是否是 ConversationStorage 实例；是则交给 [accept] 决定是否接收。
     * 并发判定与赋值留在调用方，保证与生命周期锁一致。
     */
    fun capture(candidate: Any?, method: Method, accept: (Any) -> Boolean): Boolean {
        if (candidate == null || !method.declaringClass.isInstance(candidate)) return false
        return accept(candidate)
    }
}
