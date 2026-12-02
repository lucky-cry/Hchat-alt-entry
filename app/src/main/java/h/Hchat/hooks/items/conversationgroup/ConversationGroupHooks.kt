package h.Hchat.hooks.items.conversationgroup

import android.view.View
import android.widget.AdapterView
import h.Hchat.hooks.core.HookCallback
import h.Hchat.hooks.core.HookRegistry
import h.Hchat.utils.HLog
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

/** 会话分组 Hook 安装与点击签名判断。 */
internal object ConversationGroupHooks {
    private const val TAG = "[Hchat:ConversationGroup]"
    private val hookedMethods = ConcurrentHashMap.newKeySet<Method>()

    fun isClickSignature(method: Method): Boolean {
        val types = method.parameterTypes
        return !Modifier.isStatic(method.modifiers) && !Modifier.isAbstract(method.modifiers) &&
            types.size == 4 && AdapterView::class.java.isAssignableFrom(types[0]) &&
            View::class.java.isAssignableFrom(types[1]) && types[2] == Integer.TYPE &&
            types[3] == java.lang.Long.TYPE
    }

    fun clear() {
        hookedMethods.clear()
    }

    fun hook(method: Method, callback: HookCallback): Boolean {
        if (!hookedMethods.add(method)) return true
        return runCatching {
            HookRegistry.get().hook(method, callback)
            true
        }.getOrElse {
            hookedMethods.remove(method)
            HLog.e("$TAG Hook 安装失败: ${method.toGenericString()} ${it.message}", it)
            false
        }
    }
}
