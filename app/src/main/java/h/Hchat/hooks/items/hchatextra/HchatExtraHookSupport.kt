package h.Hchat.hooks.items.hchatextra

import h.Hchat.hooks.core.HookCallback
import h.Hchat.hooks.core.HookParam
import h.Hchat.hooks.core.HookRegistry
import java.lang.reflect.Method
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/** HchatExtra Hook 去重安装。 */
internal object HchatExtraHookSupport {
    private val hookedMethods = Collections.newSetFromMap(ConcurrentHashMap<Method, Boolean>())

    fun hookOnce(method: Method, block: (HookParam) -> Unit): Boolean {
        if (!HchatExtraHookSupport.hookedMethods.add(method)) return true
        return runCatching {
            HookRegistry.get().hook(method, object : HookCallback {
                override fun before(param: HookParam) {
                    runCatching { block(param) }.onFailure { h.Hchat.utils.HLog.e("[Hchat:HchatExtra] Hook执行失败: ${method.name}", it) }
                }
            })
            true
        }.getOrElse {
            HchatExtraHookSupport.hookedMethods.remove(method)
            h.Hchat.utils.HLog.e("[Hchat:HchatExtra] Hook安装失败: ${method.name}", it)
            false
        }
    }

    fun hookAfterOnce(method: Method, block: (HookParam) -> Unit): Boolean {
        if (!HchatExtraHookSupport.hookedMethods.add(method)) return true
        return runCatching {
            HookRegistry.get().hook(method, object : HookCallback {
                override fun after(param: HookParam) {
                    runCatching { block(param) }.onFailure { h.Hchat.utils.HLog.e("[Hchat:HchatExtra] Hook执行失败: ${method.name}", it) }
                }
            })
            true
        }.getOrElse {
            HchatExtraHookSupport.hookedMethods.remove(method)
            h.Hchat.utils.HLog.e("[Hchat:HchatExtra] Hook安装失败: ${method.name}", it)
            false
        }
    }


}
