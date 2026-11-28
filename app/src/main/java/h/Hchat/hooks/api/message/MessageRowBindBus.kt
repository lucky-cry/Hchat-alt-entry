package h.Hchat.hooks.api.message

import android.view.View
import android.view.ViewGroup
import h.Hchat.hooks.core.FeatureContext
import h.Hchat.hooks.core.HookCallback
import h.Hchat.hooks.core.HookParam
import h.Hchat.hooks.core.HookRegistry
import h.Hchat.utils.KavaReflector
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 聊天消息行绑定事件的共享总线。
 *
 * - HchatExtra 安装完整 Adapter 绑定 Hook 后通过这里广播；
 * - 如果 HchatExtra 的 Adapter 定位失败，防撤回可通过 [installFallbackHook]
 *   自行安装一个最小的消息 Item 绑定 Hook，保证已撤回标记仍能工作。
 */
object MessageRowBindBus {
    private val listeners = CopyOnWriteArrayList<(View, Any?) -> Unit>()

    @Volatile
    private var hookReady = false

    @Volatile
    private var fallbackInstalled = false

    @Volatile
    private var lastRoot: View? = null

    @Volatile
    private var lastDispatchAt = 0L

    fun addListener(listener: (View, Any?) -> Unit): AutoCloseable {
        listeners.add(listener)
        return AutoCloseable { listeners.remove(listener) }
    }

    fun dispatch(root: View, message: Any?) {
        if (listeners.isEmpty()) return
        val now = System.currentTimeMillis()
        synchronized(this) {
            if (lastRoot === root && now - lastDispatchAt < 150L) return
            lastRoot = root
            lastDispatchAt = now
        }
        listeners.forEach { listener ->
            runCatching { listener(root, message) }
        }
    }

    fun markHookReady(ready: Boolean) {
        hookReady = ready
    }

    fun isHookReady(): Boolean = hookReady

    /**
     * 最小兜底 Hook：只负责把“消息行根 View + 消息对象”广播出去。
     * 不依赖 HchatExtraFeature 实例，也不负责消息详情 UI。
     */
    fun installFallbackHook(context: FeatureContext): Boolean {
        if (hookReady || fallbackInstalled) return hookReady
        val loader = context.hostClassLoader()
        val method = runCatching {
            context.dexKitBridge().findMethod(
                FindMethod().matcher(
                    MethodMatcher().usingStrings(
                        listOf("MicroMsg.MvvmChattingItem", "[onBindView]")
                    )
                )
            ).asSequence()
                .mapNotNull { runCatching { it.getMethodInstance(loader) }.getOrNull() }
                .firstOrNull { candidate ->
                    candidate.parameterTypes.any { type ->
                        View::class.java.isAssignableFrom(type) ||
                            KavaReflector.declaredFields(type).any {
                                it.name == "itemView" || it.type == View::class.java
                            }
                    }
                }
        }.getOrNull() ?: return false
        val installed = runCatching {
            HookRegistry.get().hook(method, object : HookCallback {
                override fun after(param: HookParam) {
                    val args = param.args ?: return
                    val root = findRoot(args) ?: return
                    dispatch(root, findMessage(args))
                }
            })
            true
        }.getOrDefault(false)
        fallbackInstalled = installed
        return installed
    }

    private fun findRoot(args: Array<Any?>): View? {
        for (arg in args) {
            findRootDeep(arg, 2)?.let { return it }
        }
        return null
    }

    private fun findRootDeep(value: Any?, depth: Int): View? {
        if (value == null || depth < 0) return null
        if (value is View) {
            var current: View = value
            repeat(8) {
                val parent = current.parent as? ViewGroup ?: return current
                if (parent.javaClass.name.contains("RecyclerView") ||
                    parent.javaClass.name.contains("ListView")
                ) return current
                current = parent
            }
            return current
        }
        var clazz: Class<*>? = value.javaClass
        while (clazz != null && clazz != Any::class.java) {
            for (field in KavaReflector.declaredFields(clazz)) {
                if (java.lang.reflect.Modifier.isStatic(field.modifiers)) continue
                if (!View::class.java.isAssignableFrom(field.type)) continue
                (KavaReflector.readField(field, value) as? View)?.let { return it }
            }
            clazz = clazz.superclass
        }
        return null
    }

    private fun findMessage(args: Array<Any?>): Any? {
        for (arg in args) {
            if (arg == null || arg is Number || arg is CharSequence || arg is View) continue
            val talker = KavaReflector.readField(arg, "field_talker")
                ?: KavaReflector.readField(arg, "talker")
            val svrId = KavaReflector.readField(arg, "field_msgSvrId")
                ?: KavaReflector.readField(arg, "msgSvrId")
            if (talker is String && svrId is Number) return arg
        }
        return null
    }
}
