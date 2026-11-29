package h.Hchat.hooks.items.hchatextra

import h.Hchat.hooks.core.FeatureContext
import h.Hchat.hooks.core.HookCallback
import h.Hchat.hooks.core.HookParam
import h.Hchat.hooks.core.HookRegistry
import java.lang.reflect.Method
import java.util.concurrent.CopyOnWriteArrayList

/** 消息行绑定 Hook 的共享安装器；HchatExtra 与防撤回都可以确保安装，但只安装一次。 */
internal object MessageBindHookInstaller {
    private val listeners = CopyOnWriteArrayList<MessageDetailsHookListener>()
    private val hookedMethods = HashSet<Method>()

    @Volatile
    private var installed = false

    @Volatile
    private var installing = false

    fun ensureInstalled(
        context: FeatureContext,
        logger: (String, Throwable?) -> Unit,
        locator: MessageBindLocator,
        listener: MessageDetailsHookListener
    ): Boolean {
        synchronized(this) {
            if (!listeners.contains(listener)) listeners.add(listener)
            if (installed) return true
            if (installing) return false
            installing = true
        }
        val result = try {
            install(context, logger, locator)
        } finally {
            synchronized(this) { installing = false }
        }
        synchronized(this) { if (result) installed = true }
        return result
    }

    private fun install(
        context: FeatureContext,
        logger: (String, Throwable?) -> Unit,
        locator: MessageBindLocator
    ): Boolean {
        val itemBind = locator.locateMessageViewBindMethod()
        val adapterBinds = locator.locateChattingAdapterBindMethods()
        val adapterClass = locator.locateChattingDataAdapterClass()
        val binds = (listOfNotNull(itemBind) + adapterBinds).distinct()
        var complete = itemBind != null && adapterClass != null &&
            adapterBinds.any { it.parameterTypes.size == 2 } &&
            adapterBinds.any { it.parameterTypes.size == 3 }
        for (bind in binds) {
            if (!hookedMethods.add(bind)) continue
            val isAdapterBind = bind in adapterBinds
            val callback = object : HookCallback {
                override fun before(param: HookParam) {
                    if (isAdapterBind && adapterClass?.isInstance(param.thisObject) != true) return
                    listeners.forEach { listener ->
                        runCatching { listener.before(param, bind, isAdapterBind, adapterClass) }
                            .onFailure { logger("消息绑定监听器 before 失败: $bind", it) }
                    }
                }

                override fun after(param: HookParam) {
                    if (isAdapterBind && adapterClass?.isInstance(param.thisObject) != true) return
                    listeners.forEach { listener ->
                        runCatching { listener.after(param, bind, isAdapterBind, adapterClass) }
                            .onFailure { logger("消息绑定监听器 after 失败: $bind", it) }
                    }
                }
            }
            val hooked = runCatching {
                HookRegistry.get().hook(bind, callback)
                true
            }.getOrElse {
                hookedMethods.remove(bind)
                logger("消息显示时间Hook安装失败: $bind", it)
                false
            }
            complete = hooked && complete
        }
        h.Hchat.hooks.api.message.MessageRowBindBus.markHookReady(complete)
        return complete
    }
}

internal interface MessageDetailsHookListener {
    fun before(param: HookParam, bind: Method, isAdapterBind: Boolean, adapterClass: Class<*>?)
    fun after(param: HookParam, bind: Method, isAdapterBind: Boolean, adapterClass: Class<*>?)
}
