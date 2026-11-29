package h.Hchat.hooks.items.hchatextra

import h.Hchat.hooks.core.FeatureContext
import h.Hchat.hooks.core.HookCallback
import h.Hchat.hooks.core.HookParam
import h.Hchat.hooks.core.HookRegistry
import java.lang.reflect.Method

/** 消息详情 Hook 的安装与分发，不持有 HchatExtra 的详情渲染逻辑。 */
internal class MessageDetailsHookInstaller(
    private val context: FeatureContext,
    private val logger: (String, Throwable?) -> Unit,
    private val locator: MessageBindLocator,
    private val listener: MessageDetailsHookListener
) {
    private val hookedMethods = HashSet<Method>()

    fun install(): Boolean {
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
            val installed = runCatching {
                HookRegistry.get().hook(bind, object : HookCallback {
                    override fun before(param: HookParam) {
                        if (isAdapterBind && adapterClass?.isInstance(param.thisObject) != true) return
                        listener.before(param, bind, isAdapterBind, adapterClass)
                    }

                    override fun after(param: HookParam) {
                        if (isAdapterBind && adapterClass?.isInstance(param.thisObject) != true) return
                        listener.after(param, bind, isAdapterBind, adapterClass)
                    }
                })
                true
            }.getOrElse {
                hookedMethods.remove(bind)
                logger("消息显示时间Hook安装失败: $bind", it)
                false
            }
            complete = installed && complete
        }
        h.Hchat.hooks.api.message.MessageRowBindBus.markHookReady(complete)
        return complete
    }
}

internal interface MessageDetailsHookListener {
    fun before(param: HookParam, bind: Method, isAdapterBind: Boolean, adapterClass: Class<*>?)
    fun after(param: HookParam, bind: Method, isAdapterBind: Boolean, adapterClass: Class<*>?)
}
